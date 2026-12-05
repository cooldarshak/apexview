#!/usr/bin/env python3
"""Run the offline receiver proof in real Chromium. No Cast device or F1 login."""
import argparse
import functools
import http.server
import pathlib
import re
import shutil
import subprocess
import tempfile
import threading

# Never serve the repository, Gradle files, credentials, or user media.
FIXTURE_FILES = (
    "tools/cast_browser_pixel_proof.html",
    "web/cast/cast-scene-controller.mjs",
    "web/cast/receiver-model.mjs",
    "web/cast/timing-receiver.mjs",
    "web/cast/overtake-receiver.mjs",
)
PASS = "PITWALL_BROWSER_CANVAS_PASS"


class OfflineFixtureHandler(http.server.SimpleHTTPRequestHandler):
    def end_headers(self):
        self.send_header("Content-Security-Policy",
                         "default-src 'none'; script-src 'self' 'unsafe-inline'; "
                         "connect-src 'none'; img-src 'self' data:; style-src 'unsafe-inline'; "
                         "base-uri 'none'; form-action 'none'")
        super().end_headers()


def run_proof(browser, root, *, ci_offline_no_sandbox=False):
    with tempfile.TemporaryDirectory(prefix="pitwall-offline-fixture-") as directory, \
         tempfile.TemporaryDirectory(prefix="pitwall-browser-profile-") as profile:
        served = pathlib.Path(directory)
        for path in FIXTURE_FILES:
            target = served / path
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / path, target)
        handler = functools.partial(OfflineFixtureHandler, directory=str(served))
        with http.server.ThreadingHTTPServer(("127.0.0.1", 0), handler) as server:
            worker = threading.Thread(target=server.serve_forever, daemon=True)
            worker.start()
            try:
                cmd = [browser, "--headless", "--disable-dev-shm-usage", "--no-first-run",
                       "--disable-background-networking", "--disable-component-update",
                       "--disable-sync", "--no-default-browser-check",
                       "--user-data-dir=" + profile, "--virtual-time-budget=10000", "--dump-dom"]
                if ci_offline_no_sandbox:
                    # Explicit CI-only opt-in for the hosted Ubuntu runner's
                    # restricted user namespaces. Only the allowlisted local
                    # fixture is served, with no media, secrets or credentials.
                    cmd.append("--no-sandbox")
                cmd.append(f"http://127.0.0.1:{server.server_port}/tools/cast_browser_pixel_proof.html")
                try:
                    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=60)
                except subprocess.TimeoutExpired as error:
                    raise SystemExit("Browser proof timed out (60 seconds)") from error
                # Require exactly one actual result element AND a successful
                # exit. The marker in the module text never counts as proof.
                matches = re.findall(r'<pre id="result">(.*?)</pre>', proc.stdout, re.S)
                if proc.returncode != 0 or matches != [PASS]:
                    result = matches[0] if len(matches) == 1 else "missing/ambiguous result element"
                    raise SystemExit(f"Browser proof failed: exit={proc.returncode} result={result}\n"
                                     + proc.stderr[:4000] + "\n" + proc.stderr[-2000:])
                print(PASS)
            finally:
                server.shutdown()
                worker.join(timeout=5)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--browser", help="Path to an existing Chromium or Chrome executable")
    parser.add_argument("--ci-offline-no-sandbox", action="store_true",
                        help="Opt in only on isolated CI runners for the trusted offline fixture")
    args = parser.parse_args()
    browser = args.browser or next((p for name in ("google-chrome", "chromium", "chromium-browser")
                                    if (p := shutil.which(name))), None)
    if not browser:
        raise SystemExit("Chromium/Chrome is required; proof not run")
    root = pathlib.Path(__file__).resolve().parents[1]
    run_proof(browser, root, ci_offline_no_sandbox=args.ci_offline_no_sandbox)


if __name__ == "__main__":
    main()
