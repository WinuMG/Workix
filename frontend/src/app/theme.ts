import type { ThemeConfig } from 'antd'

/** Ant Design theme for Workix. Change brand colors, spacing and the table look here, not in components. */
export const workixTheme: ThemeConfig = {
  token: {
    colorPrimary: '#1f6f8b',
    // Ant Design works out paler and stronger steps from a color by itself. For these dark ones they come out gray or
    // too weak to read, so the steps are set here. Every text color has a contrast of at least 4.5:1 (WCAG 2.1 AA).
    colorPrimaryHover: '#1a5d75',
    colorPrimaryActive: '#134a5e',
    colorPrimaryBg: '#e6f1f5',
    colorPrimaryBgHover: '#d5e7ee',
    // The ring around what the keyboard is on, and the edge of fields: at least 3:1.
    colorPrimaryBorder: '#458ba4',
    colorBorder: '#8494a0',
    colorLink: '#1a5d75',
    colorLinkHover: '#2b7f9c',
    colorLinkActive: '#134a5e',
    colorInfo: '#1f6f8b',
    colorInfoBg: '#e9f3f7',
    colorInfoBorder: '#a9cbd7',
    colorError: '#cf2d2d',
    colorErrorHover: '#b52525',
    colorErrorActive: '#971d1d',
    colorErrorBg: '#fdf1f1',
    colorErrorBgHover: '#fbe3e3',
    colorErrorBorder: '#eeb4b4',
    colorErrorBorderHover: '#e08e8e',
    colorSuccess: '#0a7d0a',
    colorSuccessBg: '#eef8ee',
    colorSuccessBorder: '#a8d8a8',
    colorWarning: '#96650a',
    colorWarningBg: '#fff8e8',
    colorWarningBorder: '#f0d28e',
    colorBgLayout: '#f3f6f8',
    colorTextTertiary: 'rgba(0, 0, 0, 0.6)',
    colorTextDescription: 'rgba(0, 0, 0, 0.6)',
    colorTextPlaceholder: 'rgba(0, 0, 0, 0.55)',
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
    Menu: {
      itemBorderRadius: 8,
      itemMarginInline: 8,
      itemSelectedBg: '#e3eff3',
      itemSelectedColor: '#1a5d75',
      groupTitleColor: 'rgba(0, 0, 0, 0.6)',
    },
    Tabs: { titleFontSize: 15 },
  },
}
