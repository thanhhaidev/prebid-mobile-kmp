"""Answers the golden apps with benchmarks/golden/responses.json and records what each native SDK does with them,
on 127.0.0.1 only.
Usage: response_server.py PORT RESPONSES OUT_DIR MEDIA_DIR CERT KEY

The app says which scenario comes next (GET /scenario/<name>). The auction is answered with that scenario's response:
{{BASE}} becomes this server's address as the app reached it, {{CACHE_HOST}} the address of its https twin on PORT+1
(the stand-in Prebid Cache, with CERT and KEY), {{IMPID}} the request's first impression id. Every other request is a
hit, answered 200 and empty, and kept as "<METHOD> <path>", or "<METHOD> cache:<path>" on the https twin, which
answers with the scenario's "cache" entry for the uuid when it has one. /media/<file> (MEDIA_DIR, with byte ranges
for the video players), /om/<script> (an empty measurement script, loaded by the OM SDK) and the twin's /landing and
/favicon.ico (the page an ad's click opens in the SDK's browser, and its icon), /twopart (the page of an MRAID
two-part expand, which closes itself 2 seconds after it got MRAID) and /mraid.js are not hits: they are the
players', the OM SDK's, the browsers' and the web views' own requests. The app sends what its SDK reported with POST /result/<name>.
OUT_DIR/<name>.json gets {"result": ..., "hits": [...]} once the next scenario starts, so hits that come late are
kept too. GET /done writes the last one and stops the servers.
"""
import json, pathlib, re, ssl, sys, threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

# The page of an MRAID two-part expand: it waits for the SDK's mraid.js, then closes the expanded ad.
TWO_PART_PAGE = """<html><head><meta name="viewport" content="width=device-width"><script src="mraid.js"></script></head>
<body><div id="golden">golden two-part page</div><script>
function start(){ if (!window.mraid) return setTimeout(start, 100);
  function go(){ setTimeout(function(){ mraid.close(); }, 2000); }
  if (mraid.getState() === 'loading') mraid.addEventListener('ready', go); else go(); }
start();</script></body></html>"""

PORT, RESPONSES, OUT = int(sys.argv[1]), json.loads(pathlib.Path(sys.argv[2]).read_text()), pathlib.Path(sys.argv[3])
MEDIA, CERT, KEY = pathlib.Path(sys.argv[4]), sys.argv[5], sys.argv[6]
CACHE_HOST = f"127.0.0.1:{PORT + 1}"
OUT.mkdir(parents=True, exist_ok=True)
state = {"scenario": None, "result": None, "hits": []}
lock = threading.Lock()


def finish():
    if state["scenario"]:
        record = {"result": state["result"], "hits": sorted(state["hits"])}
        (OUT / f"{state['scenario']}.json").write_text(json.dumps(record, indent=2, sort_keys=True))
        print(f"recorded {state['scenario']}: {len(state['hits'])} hits", flush=True)


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    cache = False

    def reply(self, code, data=b"", content_type="text/plain", headers=None):
        body = data.encode() if isinstance(data, str) else data
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        for name, value in (headers or {}).items():
            self.send_header(name, value)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def body(self):
        return self.rfile.read(int(self.headers.get("Content-Length", 0)))

    def hit(self):
        state["hits"].append(f"{self.command} {'cache:' if self.cache else ''}{self.path}")

    def media(self):
        file = MEDIA / pathlib.Path(urlparse(self.path).path).name
        if not file.is_file():
            return self.reply(404)
        data = file.read_bytes()
        match = re.match(r"bytes=(\d*)-(\d*)", self.headers.get("Range", ""))
        if not match:
            return self.reply(200, data, "video/mp4", {"Accept-Ranges": "bytes"})
        start = int(match[1]) if match[1] else len(data) - int(match[2])
        end = int(match[2]) if match[1] and match[2] else len(data) - 1
        end = min(end, len(data) - 1)
        self.reply(206, data[start:end + 1], "video/mp4",
                   {"Accept-Ranges": "bytes", "Content-Range": f"bytes {start}-{end}/{len(data)}"})

    def do_HEAD(self):
        if self.path.startswith("/media/"):
            return self.media()
        self.reply(200)

    def do_GET(self):
        if self.path.startswith("/media/"):
            return self.media()
        if self.path.startswith("/om/"):
            return self.reply(200, "", "application/javascript")
        if self.cache and self.path.startswith(("/landing", "/favicon.ico")):
            return self.reply(200, "<html><body>golden landing page</body></html>", "text/html")
        if self.cache and self.path.startswith("/twopart"):
            return self.reply(200, TWO_PART_PAGE, "text/html")
        if self.cache and self.path.startswith("/mraid.js"):
            return self.reply(404)
        with lock:
            if self.cache:
                self.hit()
                uuid = parse_qs(urlparse(self.path).query).get("uuid", [""])[0]
                entry = RESPONSES.get(state["scenario"] or "", {}).get("cache", {}).get(uuid)
                if entry is None:
                    return self.reply(200)
                return self.reply(200, entry if isinstance(entry, str) else json.dumps(entry), "application/json")
            if self.path.startswith("/scenario/"):
                finish()
                state.update(scenario=self.path.split("/")[-1], result=None, hits=[])
                return self.reply(200, "ok")
            if self.path == "/done":
                finish()
                state["scenario"] = None
                self.reply(200, "bye")
                for each in servers:
                    threading.Thread(target=each.shutdown).start()
                return
            if self.path == "/status":
                return self.reply(200, "{}", "application/json")
            self.hit()
        self.reply(200)

    def do_POST(self):
        body = self.body()
        with lock:
            if self.path.startswith("/result/"):
                state["result"] = json.loads(body)
                return self.reply(200, "ok")
            self.hit()
            if self.path.startswith("/openrtb2/auction") and state["scenario"] and not self.cache:
                scenario = RESPONSES[state["scenario"]]
                text = scenario["body"] if isinstance(scenario["body"], str) else json.dumps(scenario["body"])
                imp_id = json.loads(body)["imp"][0]["id"]
                text = (text.replace("{{BASE}}", f"http://{self.headers['Host']}")
                        .replace("{{CACHE_HOST}}", CACHE_HOST).replace("{{IMPID}}", imp_id))
                return self.reply(scenario["status"], text, "application/json")
        self.reply(200)

    def log_message(self, *args):
        pass


class CacheHandler(Handler):
    cache = True


plain = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
secure = ThreadingHTTPServer(("127.0.0.1", PORT + 1), CacheHandler)
context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context.load_cert_chain(CERT, KEY)
secure.socket = context.wrap_socket(secure.socket, server_side=True)
servers = [plain, secure]
threading.Thread(target=secure.serve_forever, daemon=True).start()
plain.serve_forever()
