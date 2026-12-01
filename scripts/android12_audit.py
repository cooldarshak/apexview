"""Repeatable source inventory, not an automatic code-removal or performance claim."""
import argparse
import json
from pathlib import Path
import re
import subprocess

MIN_API = 31
CODES = {"M": 23, "N": 24, "N_MR1": 25, "O": 26, "O_MR1": 27,
         "P": 28, "Q": 29, "R": 30, "S": 31, "S_V2": 32,
         "TIRAMISU": 33, "UPSIDE_DOWN_CAKE": 34, "VANILLA_ICE_CREAM": 35, "BAKLAVA": 36}
API_CHECK = re.compile(r'\bSDK_INT\s*(>=|<=|==|!=|>|<)\s*(?:(?:Build\.)?VERSION_CODES\.)?(\d+|[A-Z][A-Z_0-9]*)')
API_CHECK_REVERSED = re.compile(r'\b(?:(?:Build\.)?VERSION_CODES\.)?(\d+|[A-Z][A-Z_0-9]*)\s*'
                                r'(>=|<=|==|!=|>|<)\s*(?:(?:android\.os\.)?(?:Build\.)?VERSION\.)?SDK_INT\b')
REVERSED_OPERATORS = {">=": "<=", "<=": ">=", ">": "<", "<": ">", "==": "==", "!=": "!="}
API_ANNOTATION = re.compile(r'@(?:\w+\.)?(RequiresApi|TargetApi)\b')
CATEGORIES = {
    "surface": re.compile(r'\b(SurfaceControl|SurfaceView|TextureView|SurfaceTexture|setVideoSurface\w*|eglSwapBuffers|eglCreate\w*Surface|MediaCodec)\b'),
    "jni_reflection_r8": re.compile(r'\b(System\.loadLibrary|RegisterNatives|JNI_OnLoad|Class\.forName|GetMethodID|GetFieldID|external\s+fun|native\s+\w+|proguardFiles|isMinifyEnabled|consumerProguardFiles)\b|^-keep'),
    "performance": re.compile(r'\b(PerformanceHintManager|FrameMetrics|FrameTimeline|setFrameRate|Choreographer|RenderNode|Trace\.beginSection|allocateDirect)\b'),
    "dependency": re.compile(r'\b(implementation|api|compileOnly|runtimeOnly|testImplementation|androidTestImplementation|compileSdk|minSdk|targetSdk)\s*[(=]'),
}

def classify(op, api):
    if api is None:
        return "manual-review"
    if op == ">=" and api <= MIN_API or op == ">" and api < MIN_API or op == "!=" and api < MIN_API:
        return "always-true-on-supported-os"
    if op == "<" and api <= MIN_API or op == "<=" and api < MIN_API or op == "==" and api < MIN_API:
        return "always-false-on-supported-os"
    return "supported-version-dependent"

def scan_text(path, source):
    hits = []
    for index, line in enumerate(source.splitlines(), 1):
        stripped = line.strip()
        if not stripped or stripped.startswith(("//", "#", "*", "/*")):
            continue
        for match in API_CHECK.finditer(line):
            op, value = match.groups()
            api = int(value) if value.isdigit() else CODES.get(value)
            hits.append({"path": path, "line": index, "category": "api_guard", "api": api,
                         "operator": op, "classification": classify(op, api), "source": stripped[:300]})
        for match in API_CHECK_REVERSED.finditer(line):
            value, reversed_op = match.groups()
            api = int(value) if value.isdigit() else CODES.get(value)
            op = REVERSED_OPERATORS[reversed_op]
            hits.append({"path": path, "line": index, "category": "api_guard", "api": api,
                         "operator": op, "classification": classify(op, api), "source": stripped[:300]})
        if API_ANNOTATION.search(line):
            hits.append({"path": path, "line": index, "category": "api_annotation",
                         "classification": "manual-review", "source": stripped[:300]})
        for category, pattern in CATEGORIES.items():
            if pattern.search(stripped):
                hits.append({"path": path, "line": index, "category": category,
                             "classification": "inventory-only", "source": stripped[:300]})
    return hits

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    tracked = subprocess.check_output(["git", "ls-files", "-z"], cwd=root).decode().split("\0")
    records, count = [], 0
    for name in sorted(tracked):
        file = root / name
        if file.suffix not in {".kt", ".java", ".rs", ".cpp", ".h", ".kts", ".pro", ".toml", ".xml", ".sh", ".py", ".yml"}:
            continue
        if not name.startswith(("app/", "native/", "macrobenchmark/", "gradle/", "scripts/", ".github/workflows/")):
            continue
        if name == "scripts/android12_audit.py" or name.startswith("scripts/test_"):
            continue
        records.extend(scan_text(name, file.read_text(encoding="utf-8", errors="replace")))
        count += 1
    summary = {}
    for record in records:
        category = record["category"] + ":" + record["classification"]
        summary[category] = summary.get(category, 0) + 1
    output = {"min_api": MIN_API, "files_scanned": count, "summary": summary,
              "limitations": "Line-level inventory; condition nesting, dependencies and vendor capability need human review. Not a performance or DRM proof.",
              "findings": records}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"files_scanned": count, "summary": summary}, sort_keys=True))

if __name__ == "__main__":
    main()
