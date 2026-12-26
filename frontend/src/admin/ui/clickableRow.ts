import type { HTMLAttributes, MouseEvent } from 'react'

/** Clicks on these inside a row do their own thing and do not open the row. */
const OWN_ACTION = 'button, a, input, label, .ant-popover, .ant-table-row-expand-icon, .ant-select'

/**
 * Table `onRow` props that open a row when it is clicked anywhere, as its Edit button does. Buttons and links in
 * the row keep their own action. The row shows a pointer, and `.workix-clickable-row` gives it a hover tint.
 */
export function clickableRow<T>(open: (row: T) => void) {
  return (row: T): HTMLAttributes<HTMLElement> => ({
    className: 'workix-clickable-row',
    style: { cursor: 'pointer' },
    onClick: (event: MouseEvent<HTMLElement>) => {
      if (!(event.target as HTMLElement).closest(OWN_ACTION)) {
        open(row)
      }
    },
  })
}
