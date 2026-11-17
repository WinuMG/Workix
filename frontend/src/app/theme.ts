import type { ThemeConfig } from 'antd'

/** Ant Design theme for Workix. Change brand colors, spacing and the table look here, not in components. */
export const workixTheme: ThemeConfig = {
  token: {
    colorPrimary: '#1f6f8b',
    colorBgLayout: '#f3f6f8',
    borderRadius: 8,
    borderRadiusLG: 12,
    fontFamily:
      "-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif",
  },
  components: {
    Layout: { headerHeight: 64 },
    Card: { headerFontSize: 15 },
    Table: {
      headerBg: '#f7f9fb',
      headerColor: '#5a6673',
      headerSplitColor: 'transparent',
      rowHoverBg: '#f2f8fa',
      cellPaddingBlock: 14,
    },
    Menu: { itemBorderRadius: 8, itemMarginInline: 8 },
    Tabs: { titleFontSize: 15 },
  },
}
