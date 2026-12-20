import React, {useState, type ReactNode} from 'react';
import Layout from '@theme/Layout';
import Link from '@docusaurus/Link';
import {Card, Cards, DemoVideo} from '@site/src/components/Docs';
import styles from './index.module.css';

type Example = {tab: string; kotlin: ReactNode; swift: ReactNode; events: string};

const s = (text: string) => <span className={styles.str}>{text}</span>;
const f = (text: string) => <span className={styles.fn}>{text}</span>;
const k = (text: string) => <span className={styles.kw}>{text}</span>;
const c = (text: string) => <span className={styles.cm}>{text}</span>;

// The same feature in Kotlin and in Swift: one implementation behind both.
const EXAMPLES: Example[] = [
  {
    tab: 'Banner',
    kotlin: (
      <>
        {k('val')} banner = {f('BannerView')}(context,{'\n'}
        {'    '}{s('"prebid-demo-banner-320-50"')}, {f('AdSize')}(320, 50)){'\n'}
        banner.listener = listener{'\n'}
        banner.{f('loadAd')}()
      </>
    ),
    swift: (
      <>
        {k('let')} banner = {f('BannerView')}(frame: frame,{'\n'}
        {'    '}configID: {s('"prebid-demo-banner-320-50"')},{'\n'}
        {'    '}adSize: {f('CGSize')}(width: 320, height: 50)){'\n'}
        banner.delegate = {k('self')}{'\n'}
        banner.{f('loadAd')}()
      </>
    ),
    events: 'onAdLoaded → onAdDisplayed → onAdClicked',
  },
  {
    tab: 'Rewarded',
    kotlin: (
      <>
        {k('val')} rewarded = {f('RewardedAdUnit')}(context, {s('"config-id"')}){'\n'}
        rewarded.listener = listener {c('// onUserEarnedReward(reward)')}
        {'\n'}
        rewarded.{f('loadAd')}(){'\n'}
        rewarded.{f('show')}()
      </>
    ),
    swift: (
      <>
        {k('let')} rewarded = {f('RewardedAdUnit')}(configID: {s('"config-id"')}){'\n'}
        rewarded.delegate = {k('self')} {c('// rewardedAdUserDidEarnReward')}
        {'\n'}
        rewarded.{f('loadAd')}(){'\n'}
        rewarded.{f('show')}(from: {k('self')})
      </>
    ),
    events: 'onAdLoaded → onAdDisplayed → onUserEarnedReward → onAdClosed',
  },
  {
    tab: 'GAM',
    kotlin: (
      <>
        {c('// Prebid runs the auction, GAM decides, the SDK renders')}
        {'\n'}
        {k('val')} banner = {f('BannerView')}(activity, {s('"config-id"')},{'\n'}
        {'    '}{f('GamBannerEventHandler')}(activity, {s('"/1234/ad-unit"')},{'\n'}
        {'        '}{f('AdSize')}(320, 50)))
      </>
    ),
    swift: (
      <>
        {k('let')} banner = {f('BannerView')}(configID: {s('"config-id"')},{'\n'}
        {'    '}eventHandler: {f('GAMBannerEventHandler')}({'\n'}
        {'        '}adUnitID: {s('"/1234/ad-unit"')},{'\n'}
        {'        '}validGADAdSizes: [{f('nsValue')}(for: AdSizeBanner)]))
      </>
    ),
    events: 'PrebidAppEvent within 600 ms → Prebid renders, else GAM',
  },
  {
    tab: 'Original API',
    kotlin: (
      <>
        {k('val')} unit = {f('BannerAdUnit')}({s('"config-id"')}, 300, 250){'\n'}
        unit.{f('fetchDemand')}(builder) {'{'} adView.{f('loadAd')}(builder.{f('build')}()) {'}'}
      </>
    ),
    swift: (
      <>
        {k('let')} unit = {f('BannerAdUnit')}(configId: {s('"config-id"')},{'\n'}
        {'    '}size: {f('CGSize')}(width: 300, height: 250)){'\n'}
        unit.{f('fetchDemand')}(adObject: request) {'{'} _ {k('in')}{'\n'}
        {'    '}bannerView.{f('load')}(request){'\n'}
        {'}'}
      </>
    ),
    events: 'hb_pb, hb_bidder, hb_cache_id … → your ad request',
  },
];

function CodePanel() {
  const [index, setIndex] = useState(0);
  const example = EXAMPLES[index];
  return (
    <div className={styles.panel}>
      <div className={styles.tabs}>
        {EXAMPLES.map((e, i) => (
          <button key={e.tab} type="button" className={i === index ? styles.tabActive : styles.tab} onClick={() => setIndex(i)}>
            {e.tab}
          </button>
        ))}
        <span className={styles.file}>commonMain</span>
      </div>
      <pre className={styles.code}>
        {c('// Android · Kotlin')}
        {'\n'}
        {example.kotlin}
        {'\n\n'}
        {c('// iOS · Swift')}
        {'\n'}
        {example.swift}
      </pre>
      <div className={styles.result}>
        <span>→</span>
        <span className={styles.resultValue}>{example.events}</span>
        <span className={styles.platforms}>
          <span>Android</span>
          <span>iOS</span>
        </span>
      </div>
    </div>
  );
}

function Hero() {
  return (
    <header className={styles.hero}>
      <div className={styles.stripe} />
      <div className={styles.stripe2} />
      <div className={`container ${styles.heroInner}`}>
        <div>
          <Link className={styles.badge} to="/docs/why-kmp">
            Kotlin Multiplatform <span>v1.0.0 · Prebid Mobile 3.5.0 →</span>
          </Link>
          <h1 className={styles.title}>
            One codebase for Prebid Mobile, <em>on Android and iOS</em>
          </h1>
          <p className={styles.subtitle}>
            The Prebid Mobile SDK rebuilt in Kotlin Multiplatform: the auction, rendering, MRAID, VAST, viewability and
            the GAM, AdMob and MAX integrations are written and tested once, instead of in two separate SDKs.
            An independent project, not affiliated with Prebid.org.
          </p>
          <div className={styles.actions}>
            <Link className={styles.primary} to="/docs/">
              Get started ↗
            </Link>
            <Link className={styles.secondary} to="/docs/why-kmp">
              Why one codebase
            </Link>
          </div>
          <div className={styles.install}>
            $ <code>./gradlew :prebid-mobile-kmp:assembleRelease</code>
          </div>
        </div>
        <CodePanel />
      </div>
    </header>
  );
}

const MODULES: {name: string; text: string; meta: string}[] = [
  {name: 'prebid-mobile-kmp', text: 'The SDK: Original API, rendering, MRAID, VAST, native, OM, SKAdNetwork, targeting and privacy.', meta: 'AAR · XCFramework'},
  {name: 'prebid-mobile-kmp-gam-event-handlers', text: 'Google Ad Manager decides between its ad and Prebid’s; the SDK renders Prebid’s. On the GMA Next-Gen SDK: prebid-mobile-kmp-next-gen-event-handlers.', meta: 'Kotlin · Swift module'},
  {name: 'prebid-mobile-kmp-admob-adapters', text: 'Prebid demand inside AdMob mediation, with Prebid’s adapter class names.', meta: 'Kotlin · Swift module'},
  {name: 'prebid-mobile-kmp-max-adapters', text: 'Prebid demand inside AppLovin MAX mediation.', meta: 'Kotlin · Swift module'},
];

const FEATURES: [string, string, string][] = [
  ['~70%', 'Shared code', 'Of the SDK lives in commonMain. Android and iOS only add HTTP, storage, views and the video player.'],
  ['100+', 'Tests, run twice', 'The same suite runs on the JVM and on the iOS simulator, so a change can’t break one platform quietly.'],
  ['41', 'Demo examples', 'Prebid’s own demo examples (GAM, In-App, AdMob, MAX) running on this SDK on both platforms.'],
  ['1', 'Behavior', 'One rule for refresh, impressions, rewards and no-bid results, where the native SDKs disagreed.'],
];

export default function Home(): ReactNode {
  return (
    <Layout
      title="One codebase for Prebid Mobile"
      description="Prebid Mobile KMP: the Prebid Mobile header bidding SDK rebuilt with Kotlin Multiplatform, one codebase for Android and iOS."
    >
      <Hero />
      <main>
        <section className={styles.section}>
          <div className="container">
            <h2 className={styles.sectionTitle}>See it in 65 seconds</h2>
            <p className={styles.sectionText}>
              Initialize, then load and show a banner, an interstitial and a rewarded video: Kotlin on Android and Swift on
              iOS, with the native names you already use. Then one composable for both.
            </p>
            <div className={styles.video}>
              <DemoVideo caption={false} />
            </div>
          </div>
        </section>
        <section className={styles.sectionAlt}>
          <div className="container">
            <h2 className={styles.sectionTitle}>Explore the docs</h2>
            <p className={styles.sectionText}>From the first banner to the architecture and what comes next.</p>
            <Cards>
              <Card to="/docs/" icon="▶" title="Getting started" tags={['init', 'first ad']}>
                Initialize the SDK and show a first banner on both platforms.
              </Card>
              <Card to="/docs/why-kmp" icon="◎" title="Why KMP" tags={['one codebase']}>
                What two native SDKs cost, and what one Kotlin core changes.
              </Card>
              <Card to="/docs/original-api" icon="⇢" title="Original API" tags={['GAM', 'keywords']}>
                Header bidding for any primary ad server.
              </Card>
              <Card to="/docs/banner" icon="▭" title="Prebid rendering" tags={['MRAID', 'VAST']}>
                Banners, interstitials, rewarded and native ads rendered by the SDK.
              </Card>
              <Card to="/docs/integrations" icon="⇄" title="Ad servers" tags={['GAM', 'AdMob', 'MAX']}>
                Event handlers and mediation adapters.
              </Card>
              <Card to="/docs/demo-apps" icon="◧" title="Demo apps" tags={['Android', 'iOS']}>
                41 examples with an event log on each platform.
              </Card>
              <Card to="/docs/architecture" icon="⌗" title="Architecture" tags={['commonMain']}>
                The shared core and the platform contract.
              </Card>
              <Card to="/docs/vision" icon="✦" title="Vision" tags={['bidding', 'analytics']}>
                Bidding, remote config and ad analytics, built once.
              </Card>
            </Cards>
          </div>
        </section>
        <section className={styles.section}>
          <div className="container">
            <h2 className={styles.sectionTitle}>One core, thin adapters</h2>
            <p className={styles.sectionText}>
              The adapters only call the ad SDK; their decisions are in the shared core. Same class names and Swift modules as
              Prebid’s; the Maven artifacts are Prebid’s with <code>kmp</code> for <code>sdk</code>.
            </p>
            <div className={styles.packages}>
              {MODULES.map(({name, text, meta}) => (
                <div key={name} className={styles.package}>
                  <Link to={name === 'prebid-mobile-kmp' ? '/docs/architecture' : name === 'prebid-mobile-kmp-gam-event-handlers' ? '/docs/gam' : '/docs/mediation'}>
                    <code>{name}</code>
                  </Link>
                  <p>{text}</p>
                  <div className={styles.packageVersions}>{meta}</div>
                </div>
              ))}
            </div>
          </div>
        </section>
        <section className={styles.sectionAlt}>
          <div className="container">
            <div className={styles.features}>
              {FEATURES.map(([stat, title, text]) => (
                <div key={title} className={styles.feature}>
                  <div className={styles.stat}>{stat}</div>
                  <h3>{title}</h3>
                  <p>{text}</p>
                </div>
              ))}
            </div>
          </div>
        </section>
      </main>
    </Layout>
  );
}
