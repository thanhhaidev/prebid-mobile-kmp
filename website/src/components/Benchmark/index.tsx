import React from 'react';
import styles from './styles.module.css';
import type {FeatureStatus, Pair} from '@site/src/data/benchmark';

const fmt = (v: number, unit: string) => {
  const n = v >= 1000 ? Math.round(v).toLocaleString('en-US') : v < 10 ? v.toFixed(2) : Number.isInteger(v) ? String(v) : v.toFixed(1);
  return `${n} ${unit}`.trim();
};

export function Legend() {
  return (
    <div className={styles.legend} aria-hidden="true">
      <span><i className={styles.swKmp} />Prebid Mobile KMP 1.0.0</span>
      <span><i className={styles.swNative} />Native Prebid Mobile 3.5.0</span>
    </div>
  );
}

/** Paired horizontal bars: KMP against the native SDK, one pair per row, one shared scale. */
export function CompareChart({
  title,
  unit,
  better = 'lower',
  rows,
  note,
}: {
  title: string;
  unit: string;
  better?: 'lower' | 'higher';
  rows: Pair[];
  note?: string;
}) {
  const max = Math.max(...rows.flatMap((r) => [r.kmp, r.native]));
  return (
    <figure className={styles.chart}>
      <figcaption className={styles.chartHead}>
        <span className={styles.chartTitle}>{title}</span>
        <span className={styles.better}>{better === 'lower' ? '↓ lower is better' : '↑ higher is better'}</span>
      </figcaption>
      <Legend />
      <div className={styles.rows}>
        {rows.map((r) => {
          const kmpWins = better === 'lower' ? r.kmp < r.native : r.kmp > r.native;
          const ratio = kmpWins
            ? better === 'lower' ? r.native / r.kmp : r.kmp / r.native
            : better === 'lower' ? r.kmp / r.native : r.native / r.kmp;
          const tie = ratio < 1.05;
          return (
            <div className={styles.row} key={r.label}>
              <div className={styles.rowLabel}>
                {r.label}
                <span className={styles.delta} data-who={tie ? 'tie' : kmpWins ? 'kmp' : 'native'}>
                  {tie ? 'about the same' : `${kmpWins ? 'KMP' : 'native'} ${ratio.toFixed(1)}× ${better === 'lower' ? 'lower' : 'higher'}`}
                </span>
              </div>
              {(['kmp', 'native'] as const).map((who) => (
                <div className={styles.barLine} key={who} title={`${r.label}: ${who === 'kmp' ? 'KMP' : 'native'} ${fmt(r[who], unit)}`}>
                  <span
                    className={styles.bar}
                    data-who={who}
                    style={{width: `${Math.max(0.6, (r[who] / max) * 100)}%`}}
                  />
                  <span className={styles.value}>{fmt(r[who], unit)}</span>
                </div>
              ))}
            </div>
          );
        })}
      </div>
      {note && <p className={styles.note}>{note}</p>}
    </figure>
  );
}

/** Share of the native public API found under the same name in KMP. */
export function CoverageChart({rows}: {rows: {label: string; covered: number; total: number}[]}) {
  return (
    <figure className={styles.chart}>
      <figcaption className={styles.chartHead}>
        <span className={styles.chartTitle}>Native public API found under the same name in KMP</span>
        <span className={styles.better}>↑ higher is better</span>
      </figcaption>
      <div className={styles.rows}>
        {rows.map((r) => {
          const pct = (100 * r.covered) / r.total;
          return (
            <div className={styles.meterRow} key={r.label} title={`${r.label}: ${r.covered} of ${r.total}`}>
              <span className={styles.rowLabel}>{r.label}</span>
              <span className={styles.track}>
                <span className={styles.bar} data-who="kmp" style={{width: `${pct}%`}} />
              </span>
              <span className={styles.value}>
                {pct.toFixed(0)}% <small>{r.covered} / {r.total}</small>
              </span>
            </div>
          );
        })}
      </div>
    </figure>
  );
}

/** A headline number with its native counterpart. */
export function StatGrid({items}: {items: {label: string; kmp: string; native: string; verdict: string; who: 'kmp' | 'native' | 'tie'}[]}) {
  return (
    <div className={styles.stats}>
      {items.map((s) => (
        <div className={styles.stat} key={s.label}>
          <span className={styles.statLabel}>{s.label}</span>
          <span className={styles.statValue}>{s.kmp}</span>
          <span className={styles.statNative}>{s.native}</span>
          <span className={styles.delta} data-who={s.who}>{s.verdict}</span>
        </div>
      ))}
    </div>
  );
}

const statusText: Record<FeatureStatus, string> = {yes: 'Ported', partial: 'Partly', no: 'Not yet'};

/** Feature checklist per area with a count bar. */
export function FeatureMatrix({areas}: {areas: {area: string; items: [string, FeatureStatus][]}[]}) {
  const all = areas.flatMap((a) => a.items);
  const yes = all.filter(([, s]) => s === 'yes').length;
  const partial = all.filter(([, s]) => s === 'partial').length;
  return (
    <div className={styles.features}>
      <p className={styles.featureSummary}>
        <strong>{yes}</strong> of {all.length} features ported, {partial} partly, {all.length - yes - partial} not yet.
      </p>
      <div className={styles.featureGrid}>
        {areas.map((a) => {
          const n = a.items.filter(([, s]) => s === 'yes').length;
          return (
            <div className={styles.featureCard} key={a.area}>
              <div className={styles.featureHead}>
                <span>{a.area}</span>
                <span className={styles.featureCount}>{n} / {a.items.length}</span>
              </div>
              <ul>
                {a.items.map(([name, s]) => (
                  <li key={name} data-status={s}>
                    <span className={styles.mark} aria-hidden="true">{s === 'yes' ? '✓' : s === 'partial' ? '◐' : '–'}</span>
                    <span>{name}</span>
                    <span className={styles.sr}>{statusText[s]}</span>
                  </li>
                ))}
              </ul>
            </div>
          );
        })}
      </div>
    </div>
  );
}
