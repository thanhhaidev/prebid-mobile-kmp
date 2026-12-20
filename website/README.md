# Prebid Mobile KMP docs

The documentation site, built with [Docusaurus](https://docusaurus.io/). By default it is built for GitHub Pages at
`https://thanhhaidev.github.io/prebid-mobile-kmp/`.

## Develop

Requires Node 20+.

```bash
cd website
npm ci
npm start          # serves on http://localhost:3000/prebid-mobile-kmp/
```

## Build

```bash
npm run build      # output in build/
npm run serve      # preview the build
```

For another host, set `SITE_URL` and `BASE_URL`, e.g. `BASE_URL=/ npm run build`. The GitHub repository link is
the `repo` constant at the top of `docusaurus.config.ts`.

## Structure

| Path | Content |
| --- | --- |
| `docs/` | MDX pages; the components in `src/components/Docs` (`Steps`, `Cards`, `Only`, `Planned`, `ShareBar`) are available without imports |
| `src/pages/index.tsx` | Landing page |
| `src/css/custom.css` | Theme (Prebid colors, fonts, navbar, sidebar), shared with the prebid-mobile-flutter docs |
| `src/fonts.ts` | Rethink Sans and JetBrains Mono, bundled from `@fontsource` (no font CDN) |
| `src/theme/Root.tsx` | Open Graph and JSON-LD tags |

Pages that describe work the SDK doesn't do yet (`docs/vision.mdx`) mark it with `<Planned />`. Keep code samples
in step with the public API: `README.md` at the repository root and `samples/` are the reference.
