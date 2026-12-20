import React, {type ReactNode} from 'react';
import Link from '@docusaurus/Link';
import useBaseUrl from '@docusaurus/useBaseUrl';
import styles from './styles.module.css';

export function Steps({children}: {children: ReactNode}) {
  return <div className={styles.steps}>{children}</div>;
}

export function Step({title, children}: {title: string; children: ReactNode}) {
  return (
    <div className={styles.step}>
      <div className={styles.stepTitle}>{title}</div>
      {children}
    </div>
  );
}

/** A grid of link cards. */
export function Cards({children}: {children: ReactNode}) {
  return <div className={styles.cards}>{children}</div>;
}

export function Card({to, icon, title, tags = [], children}: {to: string; icon: string; title: string; tags?: string[]; children: ReactNode}) {
  return (
    <Link to={to} className={styles.card}>
      <span className={styles.cardIcon}>{icon}</span>
      <span className={styles.cardTitle}>{title}</span>
      <span className={styles.cardText}>{children}</span>
      <span className={styles.cardFooter}>
        {tags.map((tag) => (
          <span key={tag} className={styles.tag}>
            {tag}
          </span>
        ))}
        <span className={styles.arrow}>↗</span>
      </span>
    </Link>
  );
}

/** "Android only" / "iOS only" marker for platform-specific APIs. */
export function Only({platform}: {platform: 'android' | 'ios'}) {
  return (
    <span className={styles.platform} data-platform={platform}>
      {platform === 'ios' ? 'iOS only' : 'Android only'}
    </span>
  );
}

/** "Planned" marker for work on the roadmap that the SDK doesn't do yet. */
export function Planned({children = 'Planned'}: {children?: ReactNode}) {
  return <span className={styles.planned}>{children}</span>;
}

/** Shared-code bar: how much of a part of the SDK lives in commonMain. */
export function ShareBar({rows}: {rows: {label: string; shared: number; android: number; ios: number}[]}) {
  return (
    <div className={styles.shareBars}>
      {rows.map(({label, shared, android, ios}) => {
        const total = shared + android + ios;
        const pct = (n: number) => `${((n / total) * 100).toFixed(1)}%`;
        return (
          <div key={label} className={styles.shareRow}>
            <div className={styles.shareLabel}>
              {label} <span>{Math.round((shared / total) * 100)}% shared</span>
            </div>
            <div className={styles.shareTrack} role="img" aria-label={`${label}: ${shared} shared lines, ${android} Android, ${ios} iOS`}>
              <span className={styles.shareCommon} style={{width: pct(shared)}} />
              <span className={styles.shareAndroid} style={{width: pct(android)}} />
              <span className={styles.shareIos} style={{width: pct(ios)}} />
            </div>
          </div>
        );
      })}
      <div className={styles.shareLegend}>
        <span><i className={styles.shareCommon} /> commonMain (Kotlin)</span>
        <span><i className={styles.shareAndroid} /> androidMain</span>
        <span><i className={styles.shareIos} /> iosMain</span>
      </div>
    </div>
  );
}

type Cell = {title: string; items?: string[]; tone?: 'core' | 'android' | 'ios' | 'plain' | 'accent'};
type Layer = {cells: Cell[]; note?: string};

/** A stack of layers (each a row of boxes), with an optional note under each: architecture and flow diagrams that reflow on small screens. */
export function Layers({layers, caption}: {layers: Layer[]; caption?: ReactNode}) {
  return (
    <figure className={styles.layers}>
      {layers.map((layer, i) => (
        <React.Fragment key={i}>
          <div className={styles.layerRow} style={{gridTemplateColumns: `repeat(${layer.cells.length}, minmax(0, 1fr))`}}>
            {layer.cells.map((cell) => (
              <div key={cell.title} className={styles.layerCell} data-tone={cell.tone ?? 'plain'}>
                <div className={styles.layerTitle}>{cell.title}</div>
                {cell.items && (
                  <ul>
                    {cell.items.map((item) => (
                      <li key={item}>{item}</li>
                    ))}
                  </ul>
                )}
              </div>
            ))}
          </div>
          {layer.note && <div className={styles.layerNote}>{layer.note}</div>}
        </React.Fragment>
      ))}
      {caption && <figcaption>{caption}</figcaption>}
    </figure>
  );
}

/**
 * The 65-second demo: load and show for each ad format, Kotlin and Swift side by side. Rendered from
 * promo/demo-video (node promo/demo-video/render.mjs writes static/video/). Silent, so it can play without sound.
 */
export function DemoVideo({caption = true}: {caption?: boolean}) {
  const src = useBaseUrl('/video/demo.mp4');
  const poster = useBaseUrl('/video/demo-poster.jpg');
  return (
    <figure className={styles.video}>
      <video controls muted playsInline preload="none" poster={poster} width={1920} height={1080}>
        <source src={src} type="video/mp4" />
        <a href={src}>Download the demo video (MP4)</a>
      </video>
      {caption && (
        <figcaption>
          Initialize, a banner, an interstitial, a rewarded video and Compose: the same calls on Android and iOS, in 65
          seconds.
        </figcaption>
      )}
    </figure>
  );
}
