import { StatusPill } from '../admin/ui/StatusPill'
import { CRITICALITY, STATUS, type Criticality, type EquipmentStatus } from './equipmentApi'

export function CriticalityBadge({ criticality }: { criticality: Criticality }) {
  const { label, tone } = CRITICALITY[criticality]
  return <StatusPill tone={tone} label={label} />
}

export function EquipmentStatusBadge({ status }: { status: EquipmentStatus }) {
  const { label, tone } = STATUS[status]
  return <StatusPill tone={tone} label={label} />
}

/** An asset code as a small monospace chip, the way it is printed on the machine's label. */
export function AssetCode({ code }: { code: string }) {
  return (
    <span
      style={{
        fontFamily: "ui-monospace, SFMono-Regular, Menlo, Consolas, 'Courier New', monospace",
        fontSize: 12.5,
        letterSpacing: 0.4,
        padding: '2px 8px',
        borderRadius: 6,
        background: 'rgba(31, 111, 139, 0.10)',
        color: '#1a5d75',
        whiteSpace: 'nowrap',
      }}
    >
      {code}
    </span>
  )
}
