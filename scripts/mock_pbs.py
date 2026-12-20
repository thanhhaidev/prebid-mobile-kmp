"""Minimal mock Prebid Server for the transport end-to-end tests and the rendering demo (localhost only).

Usage: mock_pbs.py PORT [VIDEO.mp4]. The video is served at /media/video.mp4 for the VAST configs; make one with
  ffmpeg -f lavfi -i testsrc=size=640x360:rate=30:duration=12 -f lavfi -i sine=frequency=440:duration=12 \
    -c:v libx264 -pix_fmt yuv420p -profile:v baseline -c:a aac -shortest -movflags +faststart video.mp4
"""
import json, os, re, struct, sys, time, threading, zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

RESPONSE = {
    "id": "mock", "cur": "USD",
    "seatbid": [{"seat": "appnexus", "bid": [{
        "id": "b1", "impid": "i", "price": 1.25, "adm": "<div>ad</div>", "crid": "c", "w": 320, "h": 50,
        "ext": {"prebid": {"type": "banner",
            "cache": {"bids": {"url": "https://cache/x", "cacheId": "cache-1"}},
            "targeting": {"hb_pb": "1.20", "hb_bidder": "appnexus", "hb_cache_id": "cache-1"}}}}]}],
}

PORT = int(sys.argv[1])
VIDEO = sys.argv[2] if len(sys.argv) > 2 else None
EVENTS = []  # GETs of tracking URLs, for /events
LOCK = threading.Lock()

# The page of the creative's two-part expand: what MRAID the SDK gave it, a link and its own close.
TWO_PART = """<html><head><meta name="viewport" content="width=device-width,initial-scale=1"><script src="mraid.js"></script></head>
<body style="font:18px -apple-system,sans-serif;background:#eef6ff;padding:24px">
<h2>Two-part expand</h2><p id="s">no mraid</p>
<p><a href="https://prebid.org/?click=twopart">Click-through</a></p>
<p><button onclick="mraid.close()" style="font-size:18px">mraid.close()</button></p>
<script>
 function show(){ document.getElementById('s').textContent = 'mraid ' + mraid.getVersion() + ' ' + mraid.getState() +
   ' ' + mraid.getPlacementType() + ' viewable=' + mraid.isViewable() + (window.MRAID_ENV ? ' env ' + MRAID_ENV.version : ''); }
 if (window.mraid) { mraid.addEventListener('ready', show); mraid.addEventListener('stateChange', show);
   mraid.addEventListener('viewableChange', show); if (mraid.getState() !== 'loading') show(); }
</script></body></html>"""

def png(width, height):
    """A small PNG for MRAID storePicture: the Prebid KMP green with a white diagonal."""
    rows = b"".join(b"\x00" + b"".join(b"\xff\xff\xff" if abs(x - y) < 4 else b"\x00\xaa\x77" for x in range(width))
                    for y in range(height))
    chunk = lambda kind, data: struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))

PICTURE = png(128, 128)

# A creative that shows its MRAID state, so the demo app shows what the SDK told it.
CREATIVE = """<div id="ad" style="width:%(w)dpx;height:%(h)dpx;box-sizing:border-box;border:3px solid #0a7;
 background:#e8fff4;font:12px -apple-system,sans-serif;display:flex;flex-direction:%(dir)s;flex-wrap:wrap;gap:2px 8px;align-items:center;justify-content:center">
 <b id="m3">Prebid KMP %(name)s</b><span id="s">no mraid</span>
 <a href="https://prebid.org/?click=%(name)s" style="color:#06c">Click-through</a>
 <button onclick="mraid.setOrientationProperties({allowOrientationChange:false,forceOrientation:'landscape'});mraid.expand()">land</button><button onclick="mraid.storePicture('http://127.0.0.1:%(port)d/media/picture.png')">picture</button><button onclick="calendar()">calendar</button><button onclick="mraid.expand('http://127.0.0.1:%(port)d/twopart')">2-part</button><button onclick="mraid.setOrientationProperties({forceOrientation:'portrait'})">port</button><button onclick="mraid.setOrientationProperties({allowOrientationChange:true,forceOrientation:'none'})">free</button><button onclick="mraid.playVideo('http://127.0.0.1:%(port)d/media/video.mp4')">video</button> <button onclick="mraid.close()">close</button><button onclick="mraid.expand()">expand</button>
 <button onclick="mraid.setResizeProperties({width:320,height:150,offsetX:0,offsetY:0,allowOffscreen:false});mraid.resize()">resize</button>
 <button onclick="mraid.unload()">unload</button></div>
<script>
 function show(){ var s=document.getElementById('s'); document.getElementById('ad').style.height=mraid.getState()==='expanded'?'auto':'';
   s.textContent='mraid '+mraid.getVersion()+' '+mraid.getState()+
   ' viewable='+mraid.isViewable()+' '+mraid.getPlacementType()+' cal='+mraid.supports('calendar')+' pic='+mraid.supports('storePicture'); }
 // Tomorrow at the next full hour, for an hour, with a reminder 15 minutes before.
 function calendar(){ var s=new Date(Date.now()+864e5); s.setMinutes(0,0,0); mraid.createCalendarEvent({summary:'Prebid KMP demo',
   description:'An MRAID calendar event',location:'Online',start:s.toISOString(),end:new Date(s.getTime()+36e5).toISOString(),reminder:'-900000'}); }
 if (window.mraid) { mraid.addEventListener('ready', show); mraid.addEventListener('viewableChange', show);
   mraid.addEventListener('stateChange', show); mraid.addEventListener('error', function(m,a){ document.getElementById('s').textContent='error '+a+': '+m; });
   if (mraid.getState() !== 'loading') show();
   // MRAID 3, in place of the title: exposure, volume and the environment the SDK set.
   var m3 = { exp: '-', vol: '-' };
   function show3(){ var env = window.MRAID_ENV || {}; document.getElementById('m3').textContent =
     'exp ' + m3.exp + '%% vol ' + m3.vol + (env.version ? ' env ' + env.version : ' no env') + ' ' + mraid.getCurrentAppOrientation().orientation; }
   mraid.addEventListener('exposureChange', function(p){ m3.exp = Math.round(p); show3(); });
   mraid.addEventListener('audioVolumeChange', function(v){ m3.vol = v === null ? 'null' : Math.round(v); show3(); }); }
</script>
<script>
 // Which OM SDK globals the SDK put in the page: at load and once the OM session has started.
 function omKeys(when){ var k=Object.keys(window).filter(function(x){return /omid/i.test(x)}).join('+')||'none';
   (new Image()).src='http://127.0.0.1:%(port)d/event/%(name)s-om-'+when+'-'+k; }
 omKeys('load'); setTimeout(function(){ omKeys('later') }, 3000);
</script>"""

# The OM verification script of the VAST ads, which the OM SDK runs itself: in a web view on Android, in a JavaScript
# context with no DOM on iOS, so it pings through the OM service's `sendUrl` there. It reports what the OM SDK tells
# verification scripts, through the OM service's own messages (OMID 1.0.3+), so that a run shows each session (by the
# first characters of its id), its impression and its media events (an end card's click among them).
VERIFY_JS = """(function(g){ var base='http://127.0.0.1:%(port)d/event/om-', p=g.omidVerificationProperties;
 var comm=g.omid&&g.omid.v1_VerificationServiceCommunication;
 function call(method,args,cb){ var guid='v'+Math.random().toString(36).slice(2);
  comm.handleExportedMessage({omid_message_guid:guid,omid_message_method:'VerificationService.'+method,omid_message_version:'1.4.1',omid_message_args:args},
   {handleExportedMessage:function(m){ if(m.omid_message_guid!==guid) return;
     if(m.omid_message_method==='error'){ send('error-'+method); return; }
     var a=m.omid_message_args; cb.apply(null,typeof a==='string'?JSON.parse(a):a); }}); }
 function send(x){ if(typeof Image!=='undefined') (new Image()).src=base+x; else if(comm) call('sendUrl',[base+x],function(){}); }
 function id(e){ return (e.adSessionId||'').slice(0,4)+'-'; }
 send('verify-loaded-'+(typeof Image!=='undefined'?'dom':'no-dom'));
 if(!comm){ send('no-verification-service'); return; }
 call('addSessionListener',['prebid-kmp-demo'],function(e){ var c=e.data&&e.data.context; send(id(e)+'session-'+e.type+(c&&c.adSessionType?'-'+c.adSessionType:'')); });
 call('addEventListener',['impression'],function(e){ send(id(e)+'event-'+e.type); });
 call('addEventListener',['media'],function(e){ send(id(e)+'media-'+e.type+(e.data&&e.data.interactionType?'-'+e.data.interactionType:'')); });
})(this);"""

def render_response(name, w, h):
    base = "http://127.0.0.1:%d/event/%s" % (PORT, name)
    return {"id": "render", "cur": "USD", "seatbid": [{"seat": "appnexus", "bid": [{
        "id": "r1", "impid": "i", "price": 2.5, "adm": CREATIVE % {"w": w, "h": h, "name": name, "dir": "row" if h < 100 else "column", "port": PORT}, "crid": "c", "w": w, "h": h,
        "nurl": base + "-nurl", "burl": base + "-burl",
        "ext": {"prebid": {"type": "banner", "targeting": {"hb_pb": "2.50", "hb_bidder": "appnexus"},
            "events": {"win": base + "-win", "imp": base + "-imp"}}}}]}]}

END_CARD = """<div style="width:320px;height:480px;box-sizing:border-box;border:3px solid #a50;background:#fff4e8;
 font:16px -apple-system,sans-serif;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:12px">
 <b>Prebid KMP end card</b><a href="https://prebid.org/?click=endcard" style="color:#06c">Learn more</a></div>"""

def vast(name, skip=None, end_card=False):
    base = "http://127.0.0.1:%d/event/%s" % (PORT, name)
    events = "".join('<Tracking event="%s">%s-%s</Tracking>' % (e, base, e) for e in
        ["start", "firstQuartile", "midpoint", "thirdQuartile", "complete", "mute", "unmute", "pause", "resume", "skip", "closeLinear"])
    companion = ('<Creative><CompanionAds><Companion width="320" height="480"><HTMLResource><![CDATA[%s]]></HTMLResource>'
        '<CompanionClickTracking>%s-endcard-click</CompanionClickTracking>'
        '<TrackingEvents><Tracking event="creativeView">%s-endcard-view</Tracking></TrackingEvents></Companion></CompanionAds></Creative>'
        % (END_CARD, base, base)) if end_card else ""
    return ('<VAST version="4.0"><Ad id="%s"><InLine><AdSystem>mock</AdSystem><AdTitle>%s</AdTitle>'
        '<Impression>%s-vast-imp</Impression><Error>%s-error-[ERRORCODE]</Error>'
        '<AdVerifications><Verification vendor="prebid-kmp-demo"><JavaScriptResource apiFramework="omid" browserOptional="true">'
        '<![CDATA[http://127.0.0.1:%d/om/verify.js]]></JavaScriptResource><VerificationParameters>demo</VerificationParameters>'
        '</Verification></AdVerifications><Creatives><Creative><Linear%s>'
        '<Duration>00:00:12</Duration><TrackingEvents>%s</TrackingEvents>'
        '<VideoClicks><ClickThrough>https://prebid.org/?click=%s</ClickThrough><ClickTracking>%s-click</ClickTracking></VideoClicks>'
        '<MediaFiles><MediaFile delivery="progressive" type="video/mp4" width="640" height="360">http://127.0.0.1:%d/media/video.mp4</MediaFile></MediaFiles>'
        '</Linear></Creative>%s</Creatives></InLine></Ad></VAST>'
        % (name, name, base, base, PORT, ' skipoffset="%s"' % skip if skip else "", events, name, base, PORT, companion))

def wrapper(name, next_url):
    base = "http://127.0.0.1:%d/event/%s" % (PORT, name)
    return ('<VAST version="4.0"><Ad><Wrapper><AdSystem>mock</AdSystem><VASTAdTagURI><![CDATA[%s]]></VASTAdTagURI>'
        '<Impression>%s-wrapper-imp</Impression><Creatives><Creative><Linear><TrackingEvents>'
        '<Tracking event="start">%s-wrapper-start</Tracking></TrackingEvents></Linear></Creative></Creatives></Wrapper></Ad></VAST>'
        % (next_url, base, base))

def video_response(name, adm, w=640, h=360, rwdd=None):
    base = "http://127.0.0.1:%d/event/%s" % (PORT, name)
    prebid = {"type": "video", "targeting": {"hb_pb": "3.00", "hb_bidder": "appnexus"},
        "events": {"win": base + "-win", "imp": base + "-imp"}}
    if rwdd: prebid["passthrough"] = [{"type": "prebidmobilesdk", "rwdd": rwdd}]
    return {"id": "video", "cur": "USD", "seatbid": [{"seat": "appnexus", "bid": [{
        "id": "v1", "impid": "i", "price": 3.0, "adm": adm, "crid": "c", "w": w, "h": h,
        "nurl": base + "-nurl", "burl": base + "-burl", "ext": {"prebid": prebid}}]}]}

REWARD = {"reward": {"type": "coins", "count": 10}}

# SKAdNetwork data of a bid (the signatures are fake: StoreKit rejects them, the SDK still makes its calls).
SKADN = {"version": "4.0", "network": "cstr6suwn9.skadnetwork", "campaign": "45", "itunesitem": "1460926958",
    "sourceapp": "880047117", "sourceidentifier": "3",
    "skoverlay": {"delay": 2, "endcarddelay": 1, "dismissible": 1, "pos": 1},
    "fidelities": [
        {"fidelity": 0, "nonce": "e650de8c-4aed-4f5b-bd9b-0ea3c4b1c2d0", "timestamp": str(int(time.time() * 1000)), "signature": "MEUCIQ-fake-0"},
        {"fidelity": 1, "nonce": "473b1a16-b4ef-43ad-9591-fcf3aefa82a7", "timestamp": str(int(time.time() * 1000)), "signature": "MEUCIQ-fake-1"}]}

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def _send(self, code, body=b"", ctype="application/json"):
        self.send_response(code); self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
    def _send_file(self, path, ctype):
        # AVPlayer needs byte ranges.
        data = open(path, "rb").read()
        m = re.match(r"bytes=(\d*)-(\d*)", self.headers.get("Range", ""))
        if not m:
            self.send_response(200); self.send_header("Content-Type", ctype); self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data); return
        start = int(m[1]) if m[1] else max(0, len(data) - int(m[2]))
        end = min(int(m[2]), len(data) - 1) if m[1] and m[2] else len(data) - 1
        part = data[start:end + 1]
        self.send_response(206); self.send_header("Content-Type", ctype); self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, len(data)))
        self.send_header("Content-Length", str(len(part))); self.end_headers(); self.wfile.write(part)
    def do_GET(self):
        if self.path.startswith("/event/"):
            with LOCK: EVENTS.append(self.path[len("/event/"):])
            return self._send(200, b"")
        if self.path == "/events":
            with LOCK: return self._send(200, json.dumps(EVENTS).encode())
        if self.path == "/om/verify.js":
            with LOCK: EVENTS.append("om-verify-js-fetched")
            return self._send(200, (VERIFY_JS % {"port": PORT}).encode(), "application/javascript")
        if self.path == "/twopart":
            return self._send(200, TWO_PART.encode(), "text/html")
        if self.path == "/vast/wrapped.xml":
            return self._send(200, vast("wrapped", skip="00:00:03").encode(), "application/xml")
        if self.path == "/media/picture.png":
            return self._send(200, PICTURE, "image/png")
        if self.path == "/media/video.mp4" and VIDEO:
            return self._send_file(VIDEO, "video/mp4")
        self._send(200 if self.path == "/status" else 404, b'{"application":{"status":"ok"}}')
    def do_POST(self):
        req = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
        cfg = req["imp"][0]["ext"]["prebid"]["storedrequest"]["id"]
        if cfg == "slow":
            time.sleep(3); return self._send(200, json.dumps(RESPONSE).encode())
        if cfg == "nobid": return self._send(204)
        if cfg == "render-banner": return self._send(200, json.dumps(render_response("banner", 320, 50)).encode())
        if cfg == "render-interstitial": return self._send(200, json.dumps(render_response("interstitial", 320, 480)).encode())
        if cfg == "render-video-banner": return self._send(200, json.dumps(video_response("video-banner", vast("video-banner"), 300, 250)).encode())
        if cfg == "render-video-interstitial":
            return self._send(200, json.dumps(video_response("video-interstitial", vast("video-interstitial", end_card=True))).encode())
        if cfg == "render-video-wrapper":
            adm = wrapper("video-wrapper", "http://127.0.0.1:%d/vast/wrapped.xml" % PORT)
            return self._send(200, json.dumps(video_response("video-wrapper", adm)).encode())
        if cfg == "render-rewarded":
            rwdd = dict(REWARD, completion={"video": {"playbackevent": "midpoint"}}, close={"postrewardtime": 2, "action": "closebutton"})
            return self._send(200, json.dumps(video_response("rewarded", vast("rewarded"), rwdd=rwdd)).encode())
        if cfg == "render-rewarded-html":
            r = render_response("rewarded-html", 320, 480)
            r["seatbid"][0]["bid"][0]["ext"]["prebid"]["passthrough"] = [{"type": "prebidmobilesdk",
                "rwdd": dict(REWARD, completion={"banner": {"time": 5}}, close={"postrewardtime": 3})}]
            return self._send(200, json.dumps(r).encode())
        if cfg == "render-skadn":
            r = render_response("skadn", 320, 480)
            r["seatbid"][0]["bid"][0]["ext"]["skadn"] = SKADN
            return self._send(200, json.dumps(r).encode())
        if cfg == "render-plugin":
            # A bid for the demo app's plugin renderer, when the request lists it.
            r = render_response("plugin", 320, 50)
            renderers = req.get("ext", {}).get("prebid", {}).get("sdk", {}).get("renderers", [])
            with LOCK: EVENTS.append("plugin-request-renderers-" + "+".join(x["name"] + "@" + x["version"] for x in renderers))
            if any(x["name"] == "DemoRenderer" for x in renderers):
                r["seatbid"][0]["bid"][0]["ext"]["prebid"]["meta"] = {"rendererName": "DemoRenderer", "rendererVersion": "1.0"}
            return self._send(200, json.dumps(r).encode())
        if cfg == "bad": return self._send(400, b'Invalid request: Stored Imp with ID="bad" not found.', "text/plain")
        echo = dict(RESPONSE); echo["ext"] = {"echo": {"ua": self.headers.get("User-Agent"), "x": self.headers.get("X-Test"), "acct": req["app"]["publisher"]["id"]}}
        self._send(200, json.dumps(echo).encode())

ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
