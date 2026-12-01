"""Proof-only verification: minified target contains exactly the tested JNI ABI set."""
import hashlib
import json
import sys
import zipfile

ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

def inventory(path):
    with zipfile.ZipFile(path) as apk:
        expected = {f"lib/{abi}/libpitwall_g0.so" for abi in ABIS}
        names = [name for name in apk.namelist() if name.endswith("/libpitwall_g0.so")]
        if set(names) != expected or len(names) != len(expected):
            raise ValueError(f"JNI ABI set mismatch in {path}: {names}")
        result = {}
        for name in sorted(expected):
            content = apk.read(name)
            if not content.startswith(b"\x7fELF"):
                raise ValueError(f"Not ELF: {name}")
            result[name.split("/")[1]] = {"sha256": hashlib.sha256(content).hexdigest(), "bytes": len(content)}
        return result

def compare(debug, benchmark):
    before, after = inventory(debug), inventory(benchmark)
    if before != after:
        raise ValueError("Debug/minified packaged JNI bytes differ")
    return {"debug": before, "minified": after, "runtimeJni": "NOT_TESTED"}

if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: verify_minified_native_packaging.py DEBUG_APK MINIFIED_APK")
    print(json.dumps(compare(*sys.argv[1:]), indent=2))
