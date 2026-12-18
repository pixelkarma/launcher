#!/usr/bin/env python3
"""Serve only the PkRocket APK to devices on the local network."""

from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

APK = Path(__file__).parent / "app/build/outputs/apk/debug/app-debug.apk"
PORT = 8765
APK_NAME = "PkRocket.apk"
APK_PATH = f"/{APK_NAME}"


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != APK_PATH or not APK.is_file():
            self.send_error(404)
            return

        size = APK.stat().st_size
        self.send_response(200)
        self.send_header("Content-Type", "application/vnd.android.package-archive")
        self.send_header("Content-Length", str(size))
        self.send_header("Content-Disposition", f'attachment; filename="{APK_NAME}"')
        self.end_headers()
        with APK.open("rb") as apk:
            while chunk := apk.read(64 * 1024):
                self.wfile.write(chunk)

    def log_message(self, format, *args):
        print("%s - %s" % (self.address_string(), format % args), flush=True)


if __name__ == "__main__":
    if not APK.is_file():
        raise SystemExit(f"APK not found: {APK}")
    print(f"Serving {APK.name} on port {PORT}; only {APK_PATH} is available.", flush=True)
    HTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
