/** "18,250.5 h" */
export function formatMeter(hours: number): string {
  return `${hours.toLocaleString(undefined, { maximumFractionDigits: 1 })} h`
}
