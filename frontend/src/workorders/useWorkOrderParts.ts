import { useQuery } from '@tanstack/react-query'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { formatQuantity, inventoryApi, type WorkOrderPart } from '../inventory/inventoryApi'

/** The parts of one work order, for its Parts tab and the completion page. */
export function useWorkOrderParts(workOrderId: string) {
  const canSeeStock = usePermission(Permission.INVENTORY_READ)
  return useQuery({
    queryKey: ['work-order-parts', { workOrderId }],
    queryFn: () => inventoryApi.workOrderParts({ workOrderId, size: 100, sort: 'createdAt,asc' }),
    enabled: canSeeStock,
  })
}

/** "2 EA BRG-6204 Ball bearing; 1 L OIL-46 Hydraulic oil": the parts still in use, for the completion notes. */
export function partsInUseText(lines: WorkOrderPart[]): string {
  return lines
    .filter((line) => line.quantityInUse > 0 && line.part)
    .map(
      (line) =>
        `${formatQuantity(line.quantityInUse, line.part!.unit)} ${line.part!.partNumber} ${line.part!.name}`,
    )
    .join('; ')
}
