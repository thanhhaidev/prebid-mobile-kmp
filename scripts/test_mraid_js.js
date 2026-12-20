// Runs the SDK's mraid.js (MRAID_JS in MraidJs.kt) under Node with a stand-in WKWebView bridge and checks the
// MRAID 3 calls a creative makes. The Kotlin tests drive the native side only; this covers the script itself.
//   node scripts/test_mraid_js.js
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const source = fs.readFileSync(
  path.join(__dirname, '../core/src/commonMain/kotlin/org/prebid/mobile/internal/rendering/MraidJs.kt'), 'utf8');
const script = source.match(/MRAID_JS: String = """([\s\S]*?)"""/)[1];

function load() {
  const sent = [];
  const window = { webkit: { messageHandlers: { prebidMraid: { postMessage: m => sent.push(JSON.parse(m)) } } } };
  const context = vm.createContext({ window, document: { readyState: 'complete', addEventListener() {} }, setTimeout, Date, Math, JSON });
  vm.runInContext(script, context);
  return { mraid: window.mraid, native: window.__prebidMraid, sent };
}

const tick = () => new Promise(resolve => setTimeout(resolve, 5));
let checks = 0;
async function check(name, body) {
  await body();
  checks++;
  console.log(`ok - ${name}`);
}

(async () => {
  await check('version and environment', () => {
    const { mraid, native } = load();
    assert.equal(mraid.getVersion(), '3.0');
    native.setSupports({ sms: false, tel: false, calendar: false, storePicture: false, inlineVideo: true, location: true, vpaid: false });
    native.setAppOrientation({ orientation: 'landscape', locked: true });
    assert.equal(mraid.supports('location'), true);
    assert.equal(mraid.supports('vpaid'), false);
    assert.deepEqual({ ...mraid.getCurrentAppOrientation() }, { orientation: 'landscape', locked: true });
  });

  await check('getLocation', () => {
    const { mraid, native } = load();
    const errors = [];
    mraid.addEventListener('error', (message, action) => errors.push(`${action}:${message}`));
    assert.equal(mraid.getLocation(), -1);
    assert.deepEqual(errors, ['getLocation:-1']);
    native.setLocation({ lat: 1.5, lon: 2.5, type: 1, accuracy: 10, lastfix: Math.floor(Date.now() / 1000) - 30, ipservice: '' });
    const location = mraid.getLocation();
    assert.equal(location.lat, 1.5);
    assert.ok(location.lastfix >= 30 && location.lastfix <= 31, 'lastfix: seconds since the fix');
  });

  await check('exposureChange: current value to a new listener, asynchronously, then on change', async () => {
    const { mraid, native } = load();
    native.setExposure({ exposedPercentage: 50, visibleRectangle: { x: 0, y: 0, width: 320, height: 25 }, occlusionRectangles: null });
    const events = [];
    const listener = (percentage, visible, occlusions) => events.push([percentage, visible && visible.height, occlusions]);
    mraid.addEventListener('exposureChange', listener);
    mraid.addEventListener('exposureChange', listener);
    assert.equal(events.length, 0, 'not during addEventListener');
    await tick();
    assert.deepEqual(events, [[50, 25, null]]);
    native.setExposure({ exposedPercentage: 0, visibleRectangle: null, occlusionRectangles: null });
    assert.deepEqual(events[1], [0, null, null]);
  });

  await check('audioVolumeChange', async () => {
    const { mraid, native } = load();
    const volumes = [];
    mraid.addEventListener('audioVolumeChange', volume => volumes.push(volume));
    await tick();
    native.setVolume(55);
    native.setVolume(55);
    assert.deepEqual(volumes, [null, 55]);
  });

  await check('unload and the deprecated useCustomClose', () => {
    const { mraid, native, sent } = load();
    native.setState('default');
    mraid.useCustomClose(true);
    assert.equal(mraid.getExpandProperties().useCustomClose, true, 'kept in the expand properties');
    mraid.expand();
    mraid.unload();
    assert.deepEqual(sent, [{ command: 'expand', args: { url: null } }, { command: 'unload', args: {} }]);
  });

  await check('two-part expand: the URL goes to native; the expanded page can only close', () => {
    const { mraid, native, sent } = load();
    native.setState('default');
    mraid.expand('https://example.com/two-part');
    assert.deepEqual(sent, [{ command: 'expand', args: { url: 'https://example.com/two-part' } }]);

    const page = load();
    const errors = [];
    page.mraid.addEventListener('error', (message, action) => errors.push(action));
    page.native.setState('expanded');
    page.mraid.expand('https://example.com/again');
    page.mraid.close();
    assert.deepEqual(errors, ['expand']);
    assert.deepEqual(page.sent, [{ command: 'close', args: {} }]);
  });

  await check('playVideo: the URL goes to native', () => {
    const { mraid, native, sent } = load();
    native.setState('default');
    mraid.playVideo('https://example.com/video.mp4');
    assert.deepEqual(sent, [{ command: 'playVideo', args: { url: 'https://example.com/video.mp4' } }]);
  });

  await check('storePicture and createCalendarEvent go to native; an event must be an object', () => {
    const { mraid, native, sent } = load();
    const errors = [];
    mraid.addEventListener('error', (message, action) => errors.push(action));
    native.setState('default');
    mraid.storePicture('https://example.com/a.png');
    mraid.createCalendarEvent({ description: 'Launch', start: '2026-12-24T19:00+01:00' });
    mraid.createCalendarEvent('not an event');
    assert.deepEqual(sent, [
      { command: 'storePicture', args: { url: 'https://example.com/a.png' } },
      { command: 'createCalendarEvent', args: { event: { description: 'Launch', start: '2026-12-24T19:00+01:00' } } },
    ]);
    assert.deepEqual(errors, ['createCalendarEvent']);
  });

  await check('orientation properties keep what is valid and go to native whole', () => {
    const { mraid, sent } = load();
    mraid.setOrientationProperties({ forceOrientation: 'landscape' });
    mraid.setOrientationProperties({ allowOrientationChange: false, forceOrientation: 'sideways' });
    assert.deepEqual({ ...mraid.getOrientationProperties() }, { allowOrientationChange: false, forceOrientation: 'landscape' });
    assert.deepEqual(sent.map(m => m.args), [
      { allowOrientationChange: true, forceOrientation: 'landscape' },
      { allowOrientationChange: false, forceOrientation: 'landscape' },
    ]);
  });

  console.log(`${checks} checks passed`);
})().catch(error => {
  console.error(error);
  process.exit(1);
});
