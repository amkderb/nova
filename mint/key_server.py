import json, os, re, subprocess
from http.server import BaseHTTPRequestHandler, HTTPServer

TOKEN = os.environ.get("KEY_TOKEN", "")
ALLOWED = re.compile(r"^[A-Za-z0-9_+\- ]{1,48}$")

class Handler(BaseHTTPRequestHandler):
    def _send(self, code, obj):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path.startswith("/ping"):
            self._send(200, {"ok": True})
        else:
            self._send(404, {"ok": False})

    def do_POST(self):
        if not self.path.startswith("/key"):
            self._send(404, {"ok": False, "error": "not found"})
            return
        if TOKEN and self.headers.get("X-Mint-Token", "") != TOKEN:
            self._send(403, {"ok": False, "error": "bad token"})
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            data = json.loads(self.rfile.read(length) or b"{}")
            key = str(data.get("key", "")).strip()
        except Exception:
            self._send(400, {"ok": False, "error": "bad json"})
            return
        if not ALLOWED.match(key):
            self._send(400, {"ok": False, "error": "bad key"})
            return
        env = dict(os.environ)
        env["DISPLAY"] = ":99"
        try:
            subprocess.run(["xdotool", "key", "--clearmodifiers", key], env=env, timeout=5, check=True)
            self._send(200, {"ok": True, "key": key})
        except Exception as e:
            self._send(500, {"ok": False, "error": str(e)[:120]})

    def log_message(self, fmt, *args):
        pass

if __name__ == "__main__":
    HTTPServer(("127.0.0.1", 8090), Handler).serve_forever()
