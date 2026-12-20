// Renders index.html to an MP4, frame by frame, with a headless Chromium browser and ffmpeg.
//
//   node render.mjs                         → out/prebid-mobile-kmp-demo.mp4 (1920×1080, 30 fps)
//   node render.mjs --stills 3,15,30        → out/still-3.png, … (to check single moments)
//   node render.mjs --fps 60 --out demo.mp4
//   node render.mjs --no-music              → no sound track
//   node render.mjs --site-only             → only the website copy, from an existing out/ video
//
// After the master video, it writes the website's copy: website/static/video/demo.mp4 (smaller, for streaming) and
// demo-poster.jpg (the banner scene), which the DemoVideo component shows.
//
// The browser: $CHROME, else Google Chrome, Chromium or Brave from /Applications. It runs with a throwaway profile.
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, all) => {
  if (a.startsWith('--')) acc.push([a.slice(2), all[i + 1] && !all[i + 1].startsWith('--') ? all[i + 1] : 'true']);
  return acc;
}, []));
const fps = Number(args.fps ?? 30);
const outDir = join(here, 'out');
mkdirSync(outDir, { recursive: true });

const browsers = [
  process.env.CHROME,
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  '/Applications/Chromium.app/Contents/MacOS/Chromium',
  '/Applications/Brave Browser.app/Contents/MacOS/Brave Browser',
  '/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser',
].filter(Boolean);
const browserPath = browsers.find(p => existsSync(p));
const master = resolve(here, args.out ?? join('out', 'prebid-mobile-kmp-demo.mp4'));
const site = join(here, '..', '..', 'website', 'static', 'video');

function run(cmd, cmdArgs) {
  return new Promise((ok, fail) => spawn(cmd, cmdArgs, { stdio: 'inherit' })
    .on('close', code => (code === 0 ? ok() : fail(new Error(`${cmd} exited ${code}`)))));
}

/** The website's copy: H.264 at a lower quality (the motion is simple), and a poster from the banner scene. */
async function writeSiteCopy() {
  mkdirSync(site, { recursive: true });
  await run('ffmpeg', ['-y', '-loglevel', 'error', '-i', master, '-c:v', 'libx264', '-preset', 'veryslow', '-crf', '26',
    '-tune', 'animation', '-pix_fmt', 'yuv420p', '-an', '-movflags', '+faststart', join(site, 'demo.mp4')]);
  await run('ffmpeg', ['-y', '-loglevel', 'error', '-ss', '19.5', '-i', master, '-frames:v', '1', '-vf', 'scale=1280:-1',
    '-q:v', '4', join(site, 'demo-poster.jpg')]);
  console.log(join(site, 'demo.mp4'));
}
if (args['site-only']) { await writeSiteCopy(); process.exit(0); }
if (!browserPath) throw new Error('No Chromium browser found: set CHROME to its executable.');

const profile = mkdtempSync(join(tmpdir(), 'prebid-demo-render-'));
const browser = spawn(browserPath, [
  '--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`, '--no-first-run',
  '--no-default-browser-check', '--disable-extensions', '--hide-scrollbars', '--force-color-profile=srgb',
  '--window-size=1920,1080', 'about:blank',
], { stdio: 'ignore' });

async function devtoolsPort() {
  const file = join(profile, 'DevToolsActivePort');
  for (let i = 0; i < 200; i++) {
    if (existsSync(file)) { const [port] = readFileSync(file, 'utf8').split('\n'); if (port) return port; }
    await new Promise(r => setTimeout(r, 50));
  }
  throw new Error('The browser did not start.');
}

let ws, nextId = 0;
const pending = new Map();
const listeners = [];
function send(method, params = {}, sessionId) {
  const id = ++nextId;
  ws.send(JSON.stringify({ id, method, params, sessionId }));
  return new Promise((ok, fail) => pending.set(id, { ok, fail }));
}
const once = (method) => new Promise(ok => listeners.push({ method, ok }));

function cleanup() {
  try { ws?.close(); } catch {}
  browser.kill();
  setTimeout(() => rmSync(profile, { recursive: true, force: true }), 300);
}

try {
  const port = await devtoolsPort();
  const version = await (await fetch(`http://127.0.0.1:${port}/json/version`)).json();
  ws = new WebSocket(version.webSocketDebuggerUrl);
  await new Promise((ok, fail) => { ws.onopen = ok; ws.onerror = fail; });
  ws.onmessage = ({ data }) => {
    const msg = JSON.parse(data);
    if (msg.id && pending.has(msg.id)) {
      const { ok, fail } = pending.get(msg.id); pending.delete(msg.id);
      msg.error ? fail(new Error(msg.error.message)) : ok(msg.result);
    } else if (msg.method) {
      for (let i = listeners.length - 1; i >= 0; i--) if (listeners[i].method === msg.method) { listeners[i].ok(msg.params); listeners.splice(i, 1); }
    }
  };

  const { targetId } = await send('Target.createTarget', { url: 'about:blank' });
  const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true });
  const call = (m, p) => send(m, p, sessionId);
  await call('Page.enable');
  await call('Emulation.setDeviceMetricsOverride', { width: 1920, height: 1080, deviceScaleFactor: 1, mobile: false });
  const loaded = once('Page.loadEventFired');
  await call('Page.navigate', { url: pathToFileURL(join(here, 'index.html')).href + '?render' });
  await loaded;
  await call('Runtime.evaluate', { expression: 'document.fonts.ready.then(() => document.fonts.size)', awaitPromise: true });
  const { result: { value: duration } } = await call('Runtime.evaluate', { expression: 'window.DURATION' });

  const shot = async (t, format) => {
    await call('Runtime.evaluate', { expression: `renderAt(${t})` });
    const { data } = await call('Page.captureScreenshot', { format, quality: format === 'jpeg' ? 95 : undefined, clip: { x: 0, y: 0, width: 1920, height: 1080, scale: 1 }, captureBeyondViewport: false });
    return Buffer.from(data, 'base64');
  };

  if (args.stills) {
    for (const t of String(args.stills).split(',').map(Number)) {
      const file = join(outDir, `still-${t}.png`);
      writeFileSync(file, await shot(t, 'png'));
      console.log(file);
    }
  } else {
    const out = master;
    const frames = Math.round(duration * fps);
    const ffmpeg = spawn('ffmpeg', [
      '-y', '-loglevel', 'error', '-f', 'image2pipe', '-framerate', String(fps), '-c:v', 'mjpeg', '-i', '-',
      '-c:v', 'libx264', '-preset', 'slow', '-crf', '18', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', out,
    ], { stdio: ['pipe', 'inherit', 'inherit'] });
    const done = new Promise((ok, fail) => ffmpeg.on('close', code => (code === 0 ? ok() : fail(new Error(`ffmpeg exited ${code}`)))));
    const started = Date.now();
    for (let i = 0; i < frames; i++) {
      const frame = await shot(i / fps, 'jpeg');
      if (!ffmpeg.stdin.write(frame)) await new Promise(r => ffmpeg.stdin.once('drain', r));
      if (i % (fps * 5) === 0) console.log(`frame ${i}/${frames} · ${((Date.now() - started) / 1000).toFixed(0)} s`);
    }
    ffmpeg.stdin.end();
    await done;
    console.log(out);
    // The music (music.py) goes on the master only: the website's copy is silent, so it can play without asking.
    if (!args['no-music']) await run('python3', [join(here, 'music.py')]);
    await writeSiteCopy();
  }
} finally {
  cleanup();
}
