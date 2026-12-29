import { useEffect } from 'react'

/**
 * Enter in a date field takes over the date that was typed. The browser would also send the form around it, so a
 * record was saved before the person had filled in the rest. This stops only that second effect, for every date field.
 */
export function useDateFieldEnter(): void {
  useEffect(() => {
    const keepFormOpen = (event: KeyboardEvent) => {
      if (
        event.key === 'Enter' &&
        event.target instanceof HTMLInputElement &&
        event.target.closest('.ant-picker')
      ) {
        event.preventDefault()
      }
    }
    document.addEventListener('keydown', keepFormOpen)
    return () => document.removeEventListener('keydown', keepFormOpen)
  }, [])
}
