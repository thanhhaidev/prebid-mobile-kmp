"""Keeps the bid requests of benchmarks/golden/native-ios, on 127.0.0.1 only.
Usage: record_requests.py PORT OUT_DIR. The app says which scenario comes next (GET /scenario/<name>); the next
POST to /openrtb2/auction is written to OUT_DIR/<name>.json and answered with no bids. GET /received says whether
it has come; GET /done stops the server.
"""
import json, pathlib, sys, threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT, OUT = int(sys.argv[1]), pathlib.Path(sys.argv[2])
OUT.mkdir(parents=True, exist_ok=True)
state = {"scenario": None, "received": False}
lock = threading.Lock()


class Handler(BaseHTTPRequestHandler):
    def reply(self, code, text=""):
        body = text.encode()
        self.send_response(code)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        with lock:
            if self.path.startswith("/scenario/"):
                state.update(scenario=self.path.split("/")[-1], received=False)
                self.reply(200, "ok")
            elif self.path == "/received":
                self.reply(200, "yes" if state["received"] else "no")
            elif self.path == "/done":
                self.reply(200, "bye")
                threading.Thread(target=server.shutdown).start()
            else:
                self.reply(200, "{}")

    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        with lock:
            name = state["scenario"]
            if name and not state["received"]:
                (OUT / f"{name}.json").write_text(json.dumps(json.loads(body), indent=2, sort_keys=True))
                state["received"] = True
                print(f"recorded {name}", flush=True)
            else:
                print(f"ignored a request outside a scenario: {self.path}", flush=True)
        self.reply(204)

    def log_message(self, *args):
        pass


server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
server.serve_forever()
