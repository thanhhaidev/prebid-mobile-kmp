import {themes as prismThemes} from 'prism-react-renderer';
import type {Config} from '@docusaurus/types';
import type * as Preset from '@docusaurus/preset-classic';

const repo = 'https://github.com/thanhhaidev/prebid-mobile-kmp';

/** Matches the given docs pages ('' is the intro page). */
const docsPage = (pages: string[]) => {
  const named = pages
    .filter(Boolean)
    .map((p) => p.replace(/-/g, '\\-'))
    .join('|');
  return `/docs${pages.includes('') ? `(?:/(?:${named}))?` : `/(?:${named})`}/?$`;
};

const config: Config = {
  title: 'Prebid Mobile KMP',
  tagline: 'One Kotlin Multiplatform codebase for Prebid Mobile on Android and iOS.',
  favicon: 'img/favicon.svg',

  // GitHub Pages project site by default; set SITE_URL/BASE_URL for other hosts.
  url: process.env.SITE_URL ?? 'https://thanhhaidev.github.io',
  baseUrl: process.env.BASE_URL ?? '/prebid-mobile-kmp/',
  organizationName: 'thanhhaidev',
  projectName: 'prebid-mobile-kmp',
  // With `true`, static files such as search-index.json get redirected to a
  // trailing-slash URL by `docusaurus serve`.
  trailingSlash: false,

  onBrokenLinks: 'throw',
  markdown: {hooks: {onBrokenMarkdownLinks: 'throw'}},

  i18n: {defaultLocale: 'en', locales: ['en']},

  // Docusaurus v4 behavior, without the Rspack bundler of @docusaurus/faster (not a dependency).
  future: {v4: {removeLegacyPostBuildHeadAttribute: true, useCssCascadeLayers: true}},

  // Fonts are bundled from @fontsource, so the site loads nothing from third-party CDNs.
  clientModules: ['./src/fonts.ts'],

  presets: [
    [
      'classic',
      {
        docs: {
          routeBasePath: 'docs',
          sidebarPath: './sidebars.ts',
        },
        blog: false,
        theme: {customCss: './src/css/custom.css'},
      } satisfies Preset.Options,
    ],
  ],

  themes: [
    [
      '@easyops-cn/docusaurus-search-local',
      {
        hashed: true,
        docsRouteBasePath: 'docs',
        indexBlog: false,
        highlightSearchTermsOnTargetPage: true,
        searchBarShortcutHint: true,
      },
    ],
  ],

  themeConfig: {
    image: 'img/social-card.svg',
    colorMode: {defaultMode: 'light', respectPrefersColorScheme: false},
    docs: {sidebar: {hideable: false, autoCollapseCategories: false}},
    navbar: {
      title: '',
      logo: {alt: 'Prebid Mobile KMP', src: 'img/logo.svg', srcDark: 'img/logo-dark.svg'},
      items: [
        {type: 'html', position: 'left', value: '<span class="navbar-docs-badge">DOCS</span>'},
        {to: '/docs/', label: 'Guide', position: 'left', activeBaseRegex: docsPage(['', 'why-kmp', 'installation', 'demo-apps'])},
        {to: '/docs/original-api', label: 'Ad formats', position: 'left', activeBaseRegex: docsPage(['original-api', 'banner', 'fullscreen', 'native', 'measurement'])},
        {to: '/docs/integrations', label: 'Ad servers', position: 'left', activeBaseRegex: docsPage(['integrations', 'gam', 'mediation'])},
        {to: '/docs/architecture', label: 'Architecture', position: 'left', activeBaseRegex: docsPage(['architecture', 'platform-differences', 'contributing'])},
        {to: '/docs/vision', label: 'Roadmap', position: 'left', activeBaseRegex: docsPage(['roadmap', 'vision'])},
        {to: '/docs/versioning', label: 'v1.0.0', position: 'right', className: 'navbar-version-dropdown'},
        {href: repo, position: 'right', className: 'navbar-github', 'aria-label': 'GitHub repository'},
      ],
    },
    footer: {
      style: 'light',
      links: [
        {
          title: 'Guide',
          items: [
            {label: 'Getting started', to: '/docs/'},
            {label: 'Why Kotlin Multiplatform', to: '/docs/why-kmp'},
            {label: 'Demo apps', to: '/docs/demo-apps'},
          ],
        },
        {
          title: 'Ad formats',
          items: [
            {label: 'Original API', to: '/docs/original-api'},
            {label: 'Banner', to: '/docs/banner'},
            {label: 'Interstitial & rewarded', to: '/docs/fullscreen'},
            {label: 'Native', to: '/docs/native'},
          ],
        },
        {
          title: 'Project',
          items: [
            {label: 'Architecture', to: '/docs/architecture'},
            {label: 'Roadmap', to: '/docs/roadmap'},
            {label: 'Vision', to: '/docs/vision'},
          ],
        },
        {
          title: 'Prebid',
          items: [
            {label: 'prebid-mobile-android', href: 'https://github.com/prebid/prebid-mobile-android'},
            {label: 'prebid-mobile-ios', href: 'https://github.com/prebid/prebid-mobile-ios'},
            {label: 'Prebid Mobile docs', href: 'https://docs.prebid.org/prebid-mobile/prebid-mobile-getting-started.html'},
          ],
        },
      ],
      copyright: 'An independent project, not affiliated with or endorsed by Prebid.org, Inc. Derived from the Prebid Mobile SDKs (Copyright Prebid.org, Inc.). Apache 2.0 licensed · Built with Docusaurus.',
    },
    prism: {
      theme: prismThemes.github,
      darkTheme: prismThemes.vsDark,
      additionalLanguages: ['kotlin', 'java', 'swift', 'objectivec', 'bash', 'json', 'groovy'],
    },
  } satisfies Preset.ThemeConfig,
};

export default config;
