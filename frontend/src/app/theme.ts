import type { ThemeConfig } from 'antd'

/** Ant Design theme for Workix. Change brand colors here, not in components. */
export const workixTheme: ThemeConfig = {
  token: {
    colorPrimary: '#1f6f8b',
    borderRadius: 6,
    fontFamily:
      "-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif",
  },
  components: {
    Layout: { headerHeight: 64 },
  },
}
