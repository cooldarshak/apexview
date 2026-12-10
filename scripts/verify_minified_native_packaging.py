"""Proof-only verification: minified target contains exactly the tested JNI ABI set."""
import hashlib
import json
import sys
import struct
import zipfile
import pathlib
import re
from prepare_hud_swappy_attribution import BLOBS, PREFIX, verify_blob

ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
MACHINES = {"arm64-v8a": 183, "armeabi-v7a": 40, "x86": 3, "x86_64": 62}

def verify_elf(data, abi, name):
    elf_class = 2 if abi in ("arm64-v8a", "x86_64") else 1
    header_size = 64 if elf_class == 2 else 52
    if (len(data) < header_size or data[:4] != b"\x7fELF" or data[4] != elf_class or
            data[5] != 1 or data[6] != 1 or struct.unpack_from("<H", data, 16)[0] != 3 or
            struct.unpack_from("<H", data, 18)[0] != MACHINES[abi]):
        raise ValueError(f"Invalid shared ELF ABI: {name}")

def required_jni_symbols():
    root=pathlib.Path(__file__).resolve().parents[1]/"app/src/main/java/app/grandvisor"
    result=set()
    for package,name in (("tiled","NativeHotPath"),("tiled","NativeStitchingEngine"),("","NativeSessionShadow"),("","NativePlanRHttp")):
        source=(root/package/(name+".java")).read_text()
        methods=re.findall(r"\bnative\s+\w+(?:\[\])?\s+(\w+)\s*\(",source)
        if not methods or len(methods)!=len(set(methods)):
            raise ValueError("Missing or overloaded JNI declarations: "+name)
        prefix="Java_app_grandvisor_"+(package+"_" if package else "")
        result.update(f"{prefix}{name}_{method}" for method in methods)
    return result

def inventory(path, require_symbols=False):
    with zipfile.ZipFile(path) as apk:
        expected = {f"lib/{abi}/libpitwall_g0.so" for abi in ABIS}
        names = [name for name in apk.namelist() if name.endswith("/libpitwall_g0.so")]
        if set(names) != expected or len(names) != len(expected):
            raise ValueError(f"JNI ABI set mismatch in {path}: {names}")
        result = {}
        for name in sorted(expected):
            content = apk.read(name)
            verify_elf(content, name.split("/")[1], name)
            if require_symbols:
                missing=[symbol for symbol in required_jni_symbols() if symbol.encode()+b"\0" not in content]
                if missing: raise ValueError(f"Missing JNI symbols in {name}: {sorted(missing)}")
            result[name.split("/")[1]] = {"sha256": hashlib.sha256(content).hexdigest(), "bytes": len(content)}
        return result

def swappy_inventory(path):
    with zipfile.ZipFile(path) as apk:
        expected={f"lib/{abi}/libpitwall_hud_swappy.so" for abi in ABIS}
        names=[n for n in apk.namelist() if n.endswith("/libpitwall_hud_swappy.so")]
        if set(names)!=expected or len(names)!=len(expected):
            raise ValueError(f"Swappy ABI set mismatch: {path}")
        result={}
        for name in sorted(expected):
            data=apk.read(name); abi=name.split("/")[1]
            verify_elf(data, abi, name)
            for symbol in (b"Java_app_grandvisor_HudSwappy_nativeOpen",b"Java_app_grandvisor_HudSwappy_nativeSwap",b"Java_app_grandvisor_HudSwappy_nativeClose"):
                if symbol+b"\0" not in data:
                    raise ValueError(f"Missing Swappy JNI symbol: {name} {symbol!r}")
            result[abi]=dict(bytes=len(data),sha256=hashlib.sha256(data).hexdigest())
        return result

def shared_runtime_inventory(path):
    """The Prefab bridge must have one compatible packaged libc++ per ABI."""
    with zipfile.ZipFile(path) as apk:
        expected = {f"lib/{abi}/libc++_shared.so" for abi in ABIS}
        names = [n for n in apk.namelist() if n.endswith("/libc++_shared.so")]
        if set(names) != expected or len(names) != len(expected):
            raise ValueError(f"Shared C++ runtime ABI set mismatch: {path}")
        result = {}
        for name in sorted(expected):
            abi = name.split("/")[1]
            data = apk.read(name)
            verify_elf(data, abi, name)
            result[abi] = dict(bytes=len(data), sha256=hashlib.sha256(data).hexdigest())
        return result

def swappy_notices(path):
    with zipfile.ZipFile(path) as apk:
        result = {}
        for name, expected in BLOBS.items():
            asset = "assets/" + PREFIX + name + ".txt"
            if apk.namelist().count(asset) != 1:
                raise ValueError("Missing or duplicate upstream attribution: " + asset)
            data = apk.read(asset)
            verify_blob(name, data)
            result[name] = expected
        if "assets/" + PREFIX + "NOTICE.txt" not in apk.namelist():
            raise ValueError("Missing Pitwall dependency attribution")
        return result

def compare(debug, benchmark, require_swappy=False):
    before, after = inventory(debug,require_swappy), inventory(benchmark,require_swappy)
    if before != after:
        raise ValueError("Debug/minified packaged JNI bytes differ")
    result={"debug": before, "minified": after, "runtimeJni": "NOT_TESTED"}
    if require_swappy:
        swappy_debug,swappy_minified=swappy_inventory(debug),swappy_inventory(benchmark)
        if swappy_debug!=swappy_minified:
            raise ValueError(f"Debug/minified Swappy JNI bytes differ: debug={swappy_debug!r}; minified={swappy_minified!r}")
        runtime_debug, runtime_minified = shared_runtime_inventory(debug), shared_runtime_inventory(benchmark)
        if runtime_debug != runtime_minified:
            raise ValueError(f"Debug/minified shared C++ runtime bytes differ: debug={runtime_debug!r}; minified={runtime_minified!r}")
        notices=swappy_notices(debug)
        if notices!=swappy_notices(benchmark):
            raise ValueError("Debug/minified upstream attribution differs")
        result["swappy"]={"debug":swappy_debug,"minified":swappy_minified,"notices":notices,"sharedRuntime":runtime_debug,"runtime":"NOT_TESTED"}
    return result

if __name__ == "__main__":
    if len(sys.argv) not in (3,4) or (len(sys.argv)==4 and sys.argv[3]!="--require-swappy"):
        raise SystemExit("usage: verify_minified_native_packaging.py DEBUG_APK MINIFIED_APK")
    print(json.dumps(compare(*sys.argv[1:3],require_swappy=len(sys.argv)==4), indent=2))
