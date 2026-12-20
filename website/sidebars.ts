import type {SidebarsConfig} from '@docusaurus/plugin-content-docs';

const sidebars: SidebarsConfig = {
  docs: [
    {type: 'category', label: 'Getting Started', collapsible: false, items: ['index', 'concepts', 'why-kmp', 'installation', 'migration', 'demo-apps']},
    {type: 'category', label: 'Ad Formats', collapsible: false, items: ['original-api', 'banner', 'fullscreen', 'native', 'compose', 'measurement']},
    {type: 'category', label: 'Ad Servers', collapsible: false, items: ['integrations', 'gam', 'mediation']},
    {type: 'category', label: 'Data & Privacy', collapsible: false, items: ['targeting', 'ad-events', 'privacy']},
    {type: 'category', label: 'Architecture', collapsible: false, items: ['architecture', 'platform-differences', 'contributing']},
    {type: 'category', label: 'Roadmap', collapsible: false, items: ['parity', 'benchmark', 'versioning', 'roadmap', 'vision']},
  ],
};

export default sidebars;
