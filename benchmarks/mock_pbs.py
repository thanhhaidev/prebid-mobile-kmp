#!/usr/bin/env python3
"""Minimal Prebid Server stand-in for the SDK benchmark: /status and /openrtb2/auction."""
import json, sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

def bid(seat, price, winner):
    keys = {f"hb_pb_{seat}": f"{price:.2f}", f"hb_bidder_{seat}": seat, f"hb_size_{seat}": "320x50",
            f"hb_cache_id_{seat}": f"cache-{seat}", f"hb_cache_host_{seat}": "prebid.example.com",
            f"hb_cache_path_{seat}": "/cache"}
    if winner:
        keys.update({"hb_pb": f"{price:.2f}", "hb_bidder": seat, "hb_size": "320x50", "hb_cache_id": f"cache-{seat}",
                     "hb_cache_host": "prebid.example.com", "hb_cache_path": "/cache", "hb_env": "mobile-app"})
    return {"id": f"bid-{seat}", "impid": "IMPID", "price": price, "adm": "<div style='width:320px;height:50px'>ad</div>" * 4,
            "adid": f"ad-{seat}", "crid": f"crid-{seat}", "w": 320, "h": 50, "adomain": ["advertiser.example"],
            "nurl": f"https://example.com/nurl/{seat}", "burl": f"https://example.com/burl/{seat}",
            "ext": {"prebid": {"type": "banner", "targeting": keys,
                               "cache": {"key": "", "url": "", "bids": {"url": f"https://prebid.example.com/cache?uuid=cache-{seat}", "cacheId": f"cache-{seat}"}},
                               "events": {"win": f"https://example.com/event?t=win&b={seat}", "imp": f"https://example.com/event?t=imp&b={seat}"},
                               "meta": {"adaptercode": seat}}, "bidder": {"key": "value"}}}

SEATS = [("appnexus", 1.25, True), ("rubicon", 0.90, False), ("openx", 0.60, False)]

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send_json(self, obj):
        body = json.dumps(obj).encode()
        self.send_response(200); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
    def do_GET(self):
        self.send_json({"application": {"status": "ok"}})
    def do_POST(self):
        req = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
        imp = (req.get("imp") or [{}])[0].get("id", "imp")
        bids = []
        for seat, price, win in SEATS:
            b = bid(seat, price, win); b["impid"] = imp
            bids.append({"seat": seat, "bid": [b]})
        self.send_json({"id": req.get("id", "x"), "cur": "USD", "seatbid": bids,
                        "ext": {"responsetimemillis": {s: 5 for s, _, _ in SEATS}, "tmaxrequest": 2000}})

ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1]) if len(sys.argv) > 1 else 8765), H).serve_forever()
