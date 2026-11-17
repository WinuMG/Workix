const dateTime = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' })

/** A timestamp from the API in the user's locale, or a dash when there is none. */
export function formatDateTime(value: string | null | undefined): string {
  return value ? dateTime.format(new Date(value)) : '–'
}

/** An amount of money in the organization's currency, or a dash when there is none. */
export function formatMoney(
  value: number | null | undefined,
  currency: string | undefined,
): string {
  if (value === null || value === undefined) {
    return '–'
  }
  return currency
    ? new Intl.NumberFormat(undefined, { style: 'currency', currency }).format(value)
    : value.toFixed(2)
}

/** `sort` query parameter from an Ant Design table sorter. */
export function sortParam(field: unknown, order: 'ascend' | 'descend' | null | undefined) {
  return typeof field === 'string' && order
    ? `${field},${order === 'ascend' ? 'asc' : 'desc'}`
    : undefined
}

/**
 * For `Popconfirm onConfirm={() => mutation.mutateAsync(...).catch(ignoreShownError)}`: the confirmation waits for
 * the action, and the query client has already shown the error as a notification.
 */
export function ignoreShownError(): void {}
