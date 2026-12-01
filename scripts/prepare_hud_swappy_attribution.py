"""Proof build only: verify the pinned Prefab AAR and preserve its source notices."""
import base64
import hashlib
import json
import pathlib
import sys
import urllib.request
import zipfile

VERSION = "2.1.3"
REV = "f81f888fe11e9540dd580edf5993232172ed3cbe"
SOURCE = "https://android.googlesource.com/platform/frameworks/opt/gamesdk/+/" + REV + "/"
BLOBS = {
    "LICENSE": "77959c7d33222abca7d4956d0f11c1f443613ffa",
    "THIRD_PARTY_NOTICES": "ad35b54cd27b7edcda41a33ba8c6d37cc88d87a7",
}
ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
PREFIX = "licenses/ANDROIDX_GAMES_FRAME_PACING_"

def blob_id(data):
    return hashlib.sha1(b"blob " + str(len(data)).encode("ascii") + b"\0" + data).hexdigest()

def verify_blob(name, data):
    if blob_id(data) != BLOBS[name]:
        raise ValueError("Upstream notice digest mismatch: " + name)

def verify_aar(path):
    with zipfile.ZipFile(path) as aar:
        names = set(aar.namelist())
        root = "prefab/modules/swappy_static/"
        package = json.loads(aar.read("prefab/prefab.json"))
        if package.get("name") != "games-frame-pacing":
            raise ValueError("Unexpected Prefab package: " + repr(package))
        for header in ("swappyGL.h", "swappyGL_extra.h"):
            if root + "include/swappy/" + header not in names:
                raise ValueError("Missing pinned Swappy API header: " + header)
        json.loads(aar.read(root + "module.json"))
        for abi in ABIS:
            directory = root + "libs/android." + abi + "/"
            archives = [n for n in names if n.startswith(directory) and n.endswith(".a")]
            if len(archives) != 1:
                raise ValueError("Missing or ambiguous Swappy static ABI: " + abi)
            metadata = json.loads(aar.read(directory + "abi.json"))
            if metadata.get("abi") != abi:
                raise ValueError("Prefab ABI metadata mismatch: " + abi)
            if aar.read(archives[0])[:8] != b"!<arch>\n":
                raise ValueError("Invalid static archive: " + abi)

def prepare(aar, output):
    verify_aar(aar)
    output = pathlib.Path(output)
    for name in BLOBS:
        with urllib.request.urlopen(SOURCE + name + "?format=TEXT", timeout=45) as response:
            encoded = response.read(512 * 1024 + 1)
        if len(encoded) > 512 * 1024:
            raise ValueError("Oversized upstream notice")
        data = base64.b64decode(b"".join(encoded.split()), validate=True)
        verify_blob(name, data)
        target = output / (PREFIX + name + ".txt")
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)

if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: prepare_hud_swappy_attribution.py PINNED_AAR ASSETS_DIRECTORY")
    prepare(*sys.argv[1:])
