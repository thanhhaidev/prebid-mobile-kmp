import MDXComponents from '@theme-original/MDXComponents';
import Tabs from '@theme/Tabs';
import TabItem from '@theme/TabItem';
import * as docs from '@site/src/components/Docs';

/** Makes the docs components available in every MDX page without imports. */
export default {
  ...MDXComponents,
  Tabs,
  TabItem,
  ...docs,
};
