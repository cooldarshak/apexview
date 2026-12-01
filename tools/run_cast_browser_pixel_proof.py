#!/usr/bin/env python3
"""Run the offline receiver proof in real Chromium. No Cast device or F1 login."""
import argparse
import functools
import http.server
import pathlib
import shutil
import subprocess
import tempfile
import threading

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--browser", help="Path to an existing Chromium or Chrome executable")
    args = parser.parse_args()
    browser = args.browser or next((p for name in ("chromium", "chromium-browser", "google-chrome") if (p := shutil.which(name))), None)
    if not browser:
        raise SystemExit("Chromium/Chrome is required; proof not run")
    root = pathlib.Path(__file__).resolve().parents[1]
    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=str(root))
    with http.server.ThreadingHTTPServer(("127.0.0.1", 0), handler) as server, tempfile.TemporaryDirectory() as profile:
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            cmd = [browser, "--headless", "--disable-dev-shm-usage", "--no-first-run",
                   "--user-data-dir=" + profile, "--virtual-time-budget=10000", "--dump-dom",
                   f"http://127.0.0.1:{server.server_port}/tools/cast_browser_pixel_proof.html"]
            proc = subprocess.run(cmd, capture_output=True, text=True, timeout=45)
            # The module source also contains the marker. Inspect only result element.
            import re
            match = re.search(r'<pre id="result">(.*?)</pre>', proc.stdout, re.S)
            if proc.returncode or not match or match.group(1) != "PITWALL_BROWSER_CANVAS_PASS":
                raise SystemExit((match.group(1) if match else proc.stderr[-2000:]) or "Browser proof did not complete")
            print(match.group(1))
        finally:
            server.shutdown()
            worker.join(timeout=5)

if __name__ == "__main__":
    main()
