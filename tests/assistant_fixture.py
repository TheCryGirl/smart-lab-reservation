"""Optional loopback-only fixture for A12. No external access and no real API key."""
import argparse
from http.server import BaseHTTPRequestHandler, HTTPServer
import json


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        # Never record client headers or supplied text.
        pass

    def send_json(self, status, obj):
        raw = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_POST(self):
        if (self.path != "/v1/chat/completions" or
                self.headers.get("Authorization") != "Bearer local-fixture-only"):
            return self.send_json(403, {})
        try:
            length = int(self.headers.get("Content-Length", "-1"))
            if not 1 <= length <= 8192:
                return self.send_json(400, {})
            body = json.loads(self.rfile.read(length))
            messages = body["messages"]
            labels = json.loads(messages[1]["content"])
            matches = (body["model"] == "fixture" and len(messages) == 2 and
                       labels == {"words": ["找", "设备", "观察", "波形"],
                                  "options": ["RESOURCE"], "equipment": ["数字示波器", "函数发生器"]})
        except (ValueError, KeyError, TypeError, IndexError, RecursionError):
            matches = False
        if not matches:
            print("Not the expected fixture. Use the exact example from the guide.", flush=True)
            return self.send_json(400, {})
        print("Matched the fixed label sample. Mode:", self.server.mode, flush=True)
        if self.server.mode == "unavailable":
            return self.send_json(503, {})
        choice = dict(intent="RESOURCE", equipment="数字示波器")
        if self.server.mode == "extra":
            # This intentionally invalid contract must be rejected as a whole.
            choice["additional"] = "not part of the schema"
        self.send_json(200, {"choices": [{"message": {"content": json.dumps(choice, ensure_ascii=False)}}]})


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=["valid", "extra", "unavailable"])
    option = parser.parse_args()
    with HTTPServer(("127.0.0.1", 18129), Handler) as server:
        server.mode = option.mode
        print("A12 local fixture, 127.0.0.1:18129. Ctrl+C to stop.", flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
