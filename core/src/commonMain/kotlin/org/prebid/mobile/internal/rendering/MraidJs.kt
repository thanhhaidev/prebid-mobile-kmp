package org.prebid.mobile.internal.rendering

import kotlinx.serialization.json.JsonPrimitive
import org.prebid.mobile.PrebidMobile
import org.prebid.mobile.TargetingParams
import org.prebid.mobile.internal.platformIsIos
import kotlin.concurrent.Volatile

/**
 * MRAID 3.0 for the SDK's web views, the same script on both platforms. Calls to native go through one message
 * channel: `window.webkit.messageHandlers.prebidMraid` (WKWebView) or `window.PrebidMraidBridge` (Android
 * `addJavascriptInterface`), as JSON `{"command": …, "args": {…}}`. Native code drives it with
 * `window.__prebidMraid.*`. The `$` of the template is avoided on purpose.
 */
internal val MRAID_JS: String = """
(function () {
  if (window.mraid) { return; }
  var state = 'loading', placement = 'inline', viewable = false;
  var listeners = {};
  var screenSize = { width: 0, height: 0 }, maxSize = { width: 0, height: 0 };
  var defaultPosition = { x: 0, y: 0, width: 0, height: 0 }, currentPosition = { x: 0, y: 0, width: 0, height: 0 };
  var supportsMap = { sms: false, tel: false, calendar: false, storePicture: false, inlineVideo: true, location: false, vpaid: false };
  var expandProperties = { width: -1, height: -1, useCustomClose: false, isModal: true };
  var exposure = { exposedPercentage: 0, visibleRectangle: null, occlusionRectangles: null };
  var volume = null, appOrientation = { orientation: 'portrait', locked: false }, geo = null;
  var resizeProperties = null;
  var orientationProperties = { allowOrientationChange: true, forceOrientation: 'none' };
  var EVENTS = ['ready', 'error', 'stateChange', 'viewableChange', 'sizeChange', 'exposureChange', 'audioVolumeChange'];

  function copy(o) { return o ? JSON.parse(JSON.stringify(o)) : o; }
  function send(command, args) {
    var message = JSON.stringify({ command: command, args: args || {} });
    if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.prebidMraid) {
      window.webkit.messageHandlers.prebidMraid.postMessage(message);
    } else if (window.PrebidMraidBridge) {
      window.PrebidMraidBridge.postMessage(message);
    }
  }
  function fire(event) {
    var args = Array.prototype.slice.call(arguments, 1);
    (listeners[event] || []).slice().forEach(function (listener) {
      try { listener.apply(null, args); } catch (e) { }
    });
  }
  function isIos() { return !!(window.MRAID_ENV && window.MRAID_ENV.sdk === 'prebid-mobile-sdk'); }
  function error(message, action) { fire('error', message, action); }
  function fireExposure() {
    fire('exposureChange', exposure.exposedPercentage, copy(exposure.visibleRectangle), copy(exposure.occlusionRectangles));
  }

  window.mraid = {
    getVersion: function () { return '3.0'; },
    addEventListener: function (event, listener) {
      if (EVENTS.indexOf(event) < 0 || typeof listener !== 'function') { error('Unknown event or listener', 'addEventListener'); return; }
      var list = listeners[event] = listeners[event] || [];
      if (list.indexOf(listener) >= 0) { return; }
      list.push(listener);
      // MRAID 3: a new listener gets the current exposure / volume, asynchronously.
      if (event === 'exposureChange') { setTimeout(fireExposure, 0); }
      if (event === 'audioVolumeChange') { setTimeout(function () { fire('audioVolumeChange', volume); }, 0); }
    },
    removeEventListener: function (event, listener) {
      if (!listener) { delete listeners[event]; return; }
      var list = listeners[event] || [], i = list.indexOf(listener);
      if (i >= 0) { list.splice(i, 1); }
    },
    getState: function () { return state; },
    getPlacementType: function () { return placement; },
    isViewable: function () { return viewable; },
    supports: function (feature) { return !!supportsMap[feature]; },
    getScreenSize: function () { return copy(screenSize); },
    getMaxSize: function () { return copy(maxSize); },
    getDefaultPosition: function () { return copy(defaultPosition); },
    getCurrentPosition: function () { return copy(currentPosition); },
    getCurrentAppOrientation: function () { return copy(appOrientation); },
    getLocation: function () {
      if (!geo) { error('-1', 'getLocation'); return -1; }
      var l = copy(geo);
      // lastfix: seconds since the fix, counted from the time native code gave.
      l.lastfix = Math.max(0, Math.floor(Date.now() / 1000 - geo.lastfix));
      return l;
    },
    unload: function () { send('unload'); },
    open: function (url) { send('open', { url: String(url) }); },
    close: function () { send('close'); },
    expand: function (url) {
      if (placement === 'interstitial' || (state !== 'default' && state !== 'resized')) { error('Can not expand in state ' + state, 'expand'); return; }
      send('expand', { url: url ? String(url) : null });
    },
    getExpandProperties: function () {
      var p = copy(expandProperties);
      if (p.width < 0) { p.width = maxSize.width; }
      if (p.height < 0) { p.height = maxSize.height; }
      return p;
    },
    setExpandProperties: function (p) {
      if (!p) { return; }
      ['width', 'height'].forEach(function (k) { if (typeof p[k] === 'number') { expandProperties[k] = p[k]; } });
      if (typeof p.useCustomClose === 'boolean') { mraid.useCustomClose(p.useCustomClose); }
    },
    // Deprecated in MRAID 3: kept in the expand properties only; the SDK's close button always shows.
    useCustomClose: function (value) {
      if (value === true || value === false) { expandProperties.useCustomClose = value; }
    },
    getResizeProperties: function () { return copy(resizeProperties); },
    // As both native mraid.js: every value is required, a failed call drops the previous properties, and a size
    // past maxSize is refused (iOS always; Android unless allowOffscreen).
    setResizeProperties: function (p) {
      var action = 'setResizeProperties';
      resizeProperties = null;
      if (!p) { error('properties is null', action); return; }
      if (typeof p.allowOffscreen !== 'boolean') { error('allowOffscreen param of [' + p.allowOffscreen + '] is unusable.', action); return; }
      var unusable = function (v) { return v === null || v === undefined || typeof v === 'boolean' || isNaN(v); };
      var sizes = [['width', maxSize.width], ['height', maxSize.height]];
      for (var i = 0; i < sizes.length; i++) {
        var name = sizes[i][0], max = sizes[i][1], v = p[name];
        if (unusable(v)) { error(name + ' param of [' + v + '] is unusable.', action); return; }
        if (v < 50 || (v > max && (isIos() || !p.allowOffscreen))) {
          error(name + ' param of [' + v + '] outside of acceptable range of 50 to ' + max, action); return;
        }
      }
      if (unusable(p.offsetX)) { error('offsetX param of [' + p.offsetX + '] is unusable.', action); return; }
      if (unusable(p.offsetY)) { error('offsetY param of [' + p.offsetY + '] is unusable.', action); return; }
      resizeProperties = {
        width: Number(p.width), height: Number(p.height), offsetX: Number(p.offsetX), offsetY: Number(p.offsetY),
        customClosePosition: p.customClosePosition || 'top-right', allowOffscreen: p.allowOffscreen
      };
    },
    // As both native mraid.js: only the properties are checked here; the SDK checks the state, with the native SDKs'
    // messages.
    resize: function () {
      if (!resizeProperties) {
        error(isIos() ? 'Resize properties are not yet initialized. Set resize properties using mraid.setResizeProperties(properties) method.'
          : '[width] and [height] parameters must be at least 1px. Set them using setResizeProperties() MRAID method.', 'resize');
        return;
      }
      send('resize', resizeProperties);
    },
    getOrientationProperties: function () { return copy(orientationProperties); },
    setOrientationProperties: function (p) {
      if (!p) { return; }
      if (typeof p.allowOrientationChange === 'boolean') { orientationProperties.allowOrientationChange = p.allowOrientationChange; }
      if (['portrait', 'landscape', 'none'].indexOf(p.forceOrientation) >= 0) { orientationProperties.forceOrientation = p.forceOrientation; }
      send('setOrientationProperties', copy(orientationProperties));
    },
    playVideo: function (url) { send('playVideo', { url: String(url) }); },
    storePicture: function (uri) { send('storePicture', { url: String(uri) }); },
    createCalendarEvent: function (parameters) {
      if (!parameters || typeof parameters !== 'object') { error('No calendar event', 'createCalendarEvent'); return; }
      send('createCalendarEvent', { event: parameters });
    }
  };
  var mraid = window.mraid;

  window.__prebidMraid = {
    setPlacementType: function (p) { placement = p; },
    setSupports: function (s) { supportsMap = s; },
    setScreenSize: function (s) { screenSize = s; },
    setMaxSize: function (s) { maxSize = s; },
    setDefaultPosition: function (p) { defaultPosition = p; },
    setCurrentPosition: function (p, notify) {
      var changed = p.width !== currentPosition.width || p.height !== currentPosition.height;
      currentPosition = p;
      if (notify && changed) { fire('sizeChange', p.width, p.height); }
    },
    setViewable: function (v) { if (v !== viewable) { viewable = v; fire('viewableChange', v); } },
    // As both native mraid.js: every transition fires, a resize of a resized ad too (MRAID 3: the state stays "resized").
    setState: function (s) { state = s; fire('stateChange', s); },
    setExposure: function (e) { exposure = e; fireExposure(); },
    setVolume: function (v) { if (v !== volume) { volume = v; fire('audioVolumeChange', v); } },
    setAppOrientation: function (o) { appOrientation = o; },
    setLocation: function (l) { geo = l; },
    ready: function () { fire('ready'); },
    error: error
  };
})();
"""

/**
 * MRAID 3's `window.MRAID_ENV`, set ahead of the creative: what the last bid request told the server about the
 * app and device, so a creative learns no more than the bidders did (no IFA without consent). As each native SDK,
 * `sdk` is `prebid-mobile-sdk` on iOS and `prebid-mobile-sdk-rendering` on Android; `sdkVersion` is the Prebid
 * core version, as in `imp.displaymanagerver`.
 */
internal object MraidEnvironment {
    @Volatile private var appId: String? = null
    @Volatile private var ifa: String? = null
    @Volatile private var limitAdTracking = false

    fun update(appId: String?, ifa: String?, limitAdTracking: Boolean) {
        this.appId = appId
        this.ifa = ifa
        this.limitAdTracking = limitAdTracking
    }

    fun script(): String {
        val sdk = if (platformIsIos) "prebid-mobile-sdk" else "prebid-mobile-sdk-rendering"
        val entries = buildList {
            add("version:'3.0'")
            add("sdk:'$sdk'")
            add("sdkVersion:${JsonPrimitive(PrebidMobile.prebidMobileVersion)}")
            appId?.let { add("appId:${JsonPrimitive(it)}") }
            ifa?.let { add("ifa:${JsonPrimitive(it)}") }
            add("limitAdTracking:$limitAdTracking")
            add("coppa:${TargetingParams.subjectToCOPPA == true}")
        }
        return "window.MRAID_ENV={${entries.joinToString(",")}};"
    }
}
