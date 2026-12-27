import { StatusPill } from '../admin/ui/StatusPill'
import type { SparePart } from './inventoryApi'

/** Where a part's stock stands: deactivated, out of stock, low, or fine. */
export function StockBadge({
  part,
}: {
  part: Pick<SparePart, 'active' | 'lowStock' | 'quantityAvailable'>
}) {
  if (!part.active) {
    return <StatusPill tone="neutral" label="Deactivated" />
  }
  if (part.quantityAvailable <= 0) {
    return <StatusPill tone="critical" label="Out of stock" />
  }
  if (part.lowStock) {
    return <StatusPill tone="warning" label="Low stock" />
  }
  return <StatusPill tone="good" label="In stock" />
}

/** Marks a part the factory cannot run long without. */
export function CriticalSpareTag() {
  return <StatusPill tone="serious" label="Critical spare" />
}
