"""Own the G.0 emulator process instead of an unbounded action shutdown.
The original worker command, profile, and evidence verification remain mandatory.
Linux CI only; no emulator or ADB process outside this invocation is killed.
"""
import os
import signal
import subprocess
import sys
import time
from pathlib import Path

from emulator_shards import PROFILES


def run(args, env, timeout, **kwargs):
    return subprocess.run(args, env=env, timeout=timeout, check=True, **kwargs)


def install_sdk(packages, env, runner=run, pause=time.sleep):
    """Retry SDK transport/archive installation only, never test assertions."""
    for attempt in range(1, 4):
        try:
            runner(["sdkmanager", "--install", *packages], env, 240)
            return
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            if attempt == 3:
                raise
            print(f"G0_SDK_INSTALL_RETRY attempt={attempt + 1}", flush=True)
            pause(5 * attempt)


def group_alive(pid):
    try:
        os.killpg(pid, 0)
        return True
    except ProcessLookupError:
        return False


def wait_group(proc, seconds):
    deadline = time.monotonic() + seconds
    while True:
        proc.poll()  # reap the direct child even if a helper remains
        if not group_alive(proc.pid):
            return True
        if time.monotonic() >= deadline:
            return False
        time.sleep(0.1)


def retire(proc, adb, env, grace=10):
    # The ADB acknowledgement is not proof the emulator exited (Build 1114).
    try:
        run([adb, "emu", "kill"], env, grace, stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL)
    except (subprocess.SubprocessError, OSError):
        pass
    if wait_group(proc, grace):
        return
    for sig in (signal.SIGTERM, signal.SIGKILL):
        try:
            os.killpg(proc.pid, sig)
        except ProcessLookupError:
            pass
        if wait_group(proc, grace):
            return
    raise RuntimeError("owned emulator process group did not retire")


def main(output, command):
    output = Path(output)
    output.mkdir(parents=True, exist_ok=True)
    env = os.environ.copy()
    api, target, arch, device, ram = PROFILES[env["PITWALL_TEST_PROFILE"]]
    sdk = Path(env["ANDROID_HOME"])
    adb = str(sdk / "platform-tools/adb")
    image = f"system-images;android-{api};{target};{arch}"
    env["ANDROID_AVD_HOME"] = str(Path(env["RUNNER_TEMP"]) / "g0-avd")
    env["ANDROID_SERIAL"] = "emulator-5554"
    env["EMULATOR_PORT"] = "5554"
    Path(env["ANDROID_AVD_HOME"]).mkdir(parents=True, exist_ok=True)
    install_sdk(["platform-tools", f"platforms;android-{api}", "emulator", image], env)
    run(["avdmanager", "create", "avd", "--force", "--name", "test",
         "--package", image, "--device", device], env, 120, input="no\n", text=True)
    config = Path(env["ANDROID_AVD_HOME"]) / "test.avd/config.ini"
    overrides = {"hw.cpu.ncore": "2", "hw.ramSize": ram, "hw.heapSize": "256M"}
    lines = [s for s in config.read_text().splitlines()
             if s.split("=", 1)[0].strip() not in overrides]
    config.write_text("\n".join(lines + [f"{k}={v}" for k, v in overrides.items()]) + "\n")
    options = [str(sdk / "emulator/emulator"), "-port", "5554", "-avd", "test",
               "-no-window", "-no-snapshot", "-noaudio", "-no-boot-anim",
               "-gpu", "swiftshader_indirect", "-no-metrics"]
    if env.get("RENDERNODE_EMULATOR_ACCEL") == "TCG":
        options += ["-accel", "off"]
    # Start the server explicitly before the guest. Retry only a failed boot,
    # on the same ABI/RAM profile with a fresh data partition, not a test failure.
    run([adb, "start-server"], env, 30)
    for attempt in (1, 2):
        booted = False
        log_path = output / ("emulator-lifecycle.log" if attempt == 1 else "emulator-lifecycle-retry.log")
        with log_path.open("w") as log:
            proc = subprocess.Popen(options + ["-wipe-data"], env=env, start_new_session=True,
                                    stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT)
            try:
                deadline = time.monotonic() + (240 if attempt == 1 else 360)
                while time.monotonic() < deadline:
                    if proc.poll() is not None:
                        break
                    try:
                        boot = run([adb, "shell", "getprop", "sys.boot_completed"], env, 10,
                                   capture_output=True, text=True)
                        if boot.stdout.strip() == "1":
                            booted = True
                            break
                    except subprocess.SubprocessError:
                        pass
                    time.sleep(2)
                if booted:
                    run([adb, "shell", "input", "keyevent", "82"], env, 15)
                    for key in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
                        run([adb, "shell", "settings", "put", "global", key, "0.0"], env, 15)
                    # No retry or success reinterpretation once tests begin.
                    subprocess.run(command, env=env, check=True)
                    return
            finally:
                print("G0_EMULATOR_RETIRE_BEGIN", flush=True)
                retire(proc, adb, env)
                print("G0_EMULATOR_RETIRE_COMPLETE", flush=True)
        if not booted and attempt == 1:
            print("G0_EMULATOR_BOOT_RETRY attempt=2", flush=True)
            time.sleep(3)
    raise RuntimeError("emulator boot failed after two bounded attempts")


def interrupted(signum, _frame):
    raise SystemExit(128 + signum)


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, interrupted)
    signal.signal(signal.SIGINT, interrupted)
    if len(sys.argv) < 4 or sys.argv[2] != "--":
        raise SystemExit("usage: run_g0_emulator_worker.py OUTPUT -- COMMAND ...")
    main(sys.argv[1], sys.argv[3:])
