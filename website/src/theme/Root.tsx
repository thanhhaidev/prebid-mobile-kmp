import React, {type ReactNode} from 'react';
import Head from '@docusaurus/Head';
import useDocusaurusContext from '@docusaurus/useDocusaurusContext';
import {useLocation} from '@docusaurus/router';

/** Open Graph, Twitter and JSON-LD tags for every page. */
function SeoHead() {
  const {siteConfig} = useDocusaurusContext();
  const location = useLocation();
  const basePath = siteConfig.baseUrl.replace(/\/$/, '');
  const pathname = location.pathname.replace(new RegExp(`^${basePath}`), '').replace(/^\/|\/$/g, '');
  const home = pathname === '';
  const slug = pathname.replace(/^docs\/?/, '').replace(/-/g, ' ');
  const pageName = home ? 'Prebid Mobile on Kotlin Multiplatform' : slug ? slug.replace(/\b\w/g, (l) => l.toUpperCase()) : 'Documentation';
  const title = `${pageName} | Prebid Mobile KMP`;
  const description = home
    ? 'Prebid Mobile header bidding SDK rebuilt with Kotlin Multiplatform: one codebase for Android and iOS, with GAM, AdMob and AppLovin MAX.'
    : `Prebid Mobile KMP documentation: ${pageName.toLowerCase()}.`;
  const url = `${siteConfig.url}${siteConfig.baseUrl}${pathname}`;
  const image = `${siteConfig.url}${siteConfig.baseUrl}img/social-card.svg`;
  const jsonLd = {
    '@context': 'https://schema.org',
    '@type': home ? 'SoftwareApplication' : 'TechArticle',
    name: title,
    description,
    url,
    image,
    ...(home
      ? {applicationCategory: 'DeveloperApplication', operatingSystem: 'Android, iOS', programmingLanguage: ['Kotlin', 'Swift']}
      : {isPartOf: {'@type': 'WebSite', name: 'Prebid Mobile KMP', url: `${siteConfig.url}${siteConfig.baseUrl}`}}),
  };
  return (
    <Head>
      <meta property="og:type" content={home ? 'website' : 'article'} />
      <meta property="og:title" content={title} />
      <meta property="og:description" content={description} />
      <meta property="og:url" content={url} />
      <meta property="og:image" content={image} />
      <meta name="twitter:card" content="summary_large_image" />
      <meta name="twitter:title" content={title} />
      <meta name="twitter:description" content={description} />
      <link rel="canonical" href={url} />
      <script type="application/ld+json">{JSON.stringify(jsonLd)}</script>
    </Head>
  );
}

export default function Root({children}: {children: ReactNode}) {
  return (
    <>
      <SeoHead />
      {children}
    </>
  );
}
