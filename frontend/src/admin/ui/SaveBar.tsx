import { Flex, theme } from 'antd'
import type { ReactNode } from 'react'

/** The bar that holds a form's buttons, kept in view while a long form is scrolled. */
export function SaveBar({ children }: { children: ReactNode }) {
  const { token } = theme.useToken()

  return (
    <div
      style={{
        position: 'sticky',
        bottom: 0,
        zIndex: 2,
        paddingBlock: 12,
        background: token.colorBgContainer,
        borderTop: `1px solid ${token.colorBorderSecondary}`,
      }}
    >
      <Flex gap={8} wrap>
        {children}
      </Flex>
    </div>
  )
}
