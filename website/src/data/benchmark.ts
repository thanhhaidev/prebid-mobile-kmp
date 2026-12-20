/**
 * Measured on 2026-12-22. Raw results and the code that produced them: /benchmarks in the repository.
 * Native = Prebid Mobile 3.5.0 (prebid-mobile-android, prebid-mobile-ios), KMP = Prebid Mobile KMP 1.0.0.
 */

export type Pair = {label: string; kmp: number; native: number};

export const measuredOn = '2026-12-22';

/**
 * Median of 10 cold launches, 300 fetchDemand calls each after 30 warm-up calls. `rows`: the
 * calls start two seconds after initialization. `startup`: right after it, unless the label says otherwise.
 */
export const latency = {
  android: {
    device: 'Android 16 emulator (arm64) on an Apple M1',
    rows: [
      {label: 'fetchDemand p50', kmp: 3.01, native: 4.25},
      {label: 'fetchDemand p90', kmp: 3.47, native: 4.73},
      {label: 'fetchDemand p99', kmp: 4.66, native: 6.06},
      {label: 'CPU per call', kmp: 1.82, native: 1.6},
    ] as Pair[],
    startup: [
      {label: 'initializeSdk', kmp: 69.0, native: 302.4},
      {label: 'First fetchDemand, right after', kmp: 91.9, native: 78.8},
      {label: 'First fetchDemand, 2 s later', kmp: 20.1, native: 22.8},
      {label: 'Launch to first bid', kmp: 166.8, native: 356.1},
      {label: 'Same, first launch after install', kmp: 249.1, native: 390.8},
    ] as Pair[],
  },
  ios: {
    device: 'iOS 26.4 simulator (iPhone 17 Pro) on an Apple M1',
    rows: [
      {label: 'fetchDemand p50', kmp: 2.16, native: 3.28},
      {label: 'fetchDemand p90', kmp: 2.66, native: 3.63},
      {label: 'fetchDemand p99', kmp: 3.2, native: 4.2},
      {label: 'CPU per call', kmp: 2.06, native: 3.18},
    ] as Pair[],
    startup: [
      {label: 'initializeSdk', kmp: 93.9, native: 93.8},
      {label: 'First fetchDemand, right after', kmp: 7.5, native: 18.3},
      {label: 'First fetchDemand, 2 s later', kmp: 18.9, native: 42.2},
      {label: 'Launch to first bid', kmp: 101.4, native: 112.4},
    ] as Pair[],
  },
};

/** Kilobytes. */
export const size = {
  android: [
    {label: 'APK growth (R8 + shrinkResources)', kmp: 211, native: 427},
    {label: 'DEX after R8, SDK + dependencies', kmp: 963, native: 1559},
    {label: 'AAR (KMP: OM SDK included)', kmp: 1139, native: 912},
  ] as Pair[],
  androidDeps: {kmp: 7, native: 58, kmpKb: 3975, nativeKb: 21256},
  ios: [
    {label: 'arm64 binary, stripped', kmp: 5105, native: 2682},
    {label: 'Same, gzip (≈ download)', kmp: 1446, native: 918},
  ] as Pair[],
};

/** Public API found under the same name in KMP, measured from compiled code. */
/** With the native-name layer: Android names in prebid-mobile-kmp, iOS names in the `PrebidMobile` Swift module. */
export const apiCoverage = {
  android: {types: [89, 96], members: [754, 801]},
  ios: {types: [78, 87], members: [665, 715]},
  /** iOS with `import PrebidMobileKMP` only (Kotlin names). */
  iosKotlinNames: {types: [44, 87], members: [267, 715]},
  /** iOS from Objective-C: the native SDK's Objective-C header against KMP's, same class names and selectors. */
  iosObjC: {types: [71, 72], members: [617, 725]},
  /** The same for the GAM, AdMob and MAX adapters together. */
  iosObjCAdapters: {types: [22, 24], members: [68, 195]},
};

/** Non-blank, non-comment lines, without the recorded native requests and responses in KMP's tests. */
export const code = [
  {label: 'SDK code', kmp: 16919, native: 66024},
  {label: 'Test code', kmp: 6685, native: 76294},
] as Pair[];

export const tests = {kmp: 249, kmpRuns: 498, android: 2058, ios: 1720};

export type FeatureStatus = 'yes' | 'partial' | 'no';
export const features: {area: string; items: [string, FeatureStatus][]}[] = [
  {
    area: 'Original API',
    items: [
      ['Banner, interstitial, video, rewarded, in-stream', 'yes'],
      ['Native (original API)', 'yes'],
      ['Multiformat PrebidAdUnit', 'yes'],
      ['fetchDemand with BidInfo', 'yes'],
      ['Auto refresh', 'yes'],
    ],
  },
  {
    area: 'Rendering API',
    items: [
      ['BannerView: display and outstream video', 'yes'],
      ['Interstitial and rewarded units', 'yes'],
      ['MRAID 2.0 / 3.0', 'yes'],
      ['VAST with end cards, reward rules', 'yes'],
      ['Close / skip buttons, max video duration', 'yes'],
      ['Server ad settings (prebidmobilesdk passthrough)', 'yes'],
      ['BannerVideoListener', 'yes'],
    ],
  },
  {
    area: 'Ad servers',
    items: [
      ['GAM event handlers', 'yes'],
      ['AdMob banner, interstitial, rewarded', 'yes'],
      ['AppLovin MAX banner, interstitial, rewarded', 'yes'],
      ['Native ads through AdMob / MAX', 'yes'],
      ['GMA Next-Gen SDK event handlers', 'yes'],
      ['GMA version compatibility check', 'yes'],
    ],
  },
  {
    area: 'Measurement & privacy',
    items: [
      ['Open Measurement', 'yes'],
      ['SKAdNetwork, SKOverlay', 'yes'],
      ['TCF 2, GPP, US Privacy, COPPA', 'yes'],
      ['External user IDs, ORTB config', 'yes'],
      ['Location (iOS updates in background)', 'partial'],
    ],
  },
  {
    area: 'Extensibility & tools',
    items: [
      ['Plugin renderers', 'yes'],
      ['PluginEventListener', 'yes'],
      ['Custom logger', 'yes'],
      ['iOS log file', 'yes'],
    ],
  },
];
