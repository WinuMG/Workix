import { Flex, Typography } from 'antd'
import { Link } from 'react-router'
import { Permission } from '../auth/permissions'
import { usePermission } from '../auth/useAuth'
import { AssetCode } from '../equipment/badges'
import type { Recommendation } from './recommendationsApi'

/** The equipment or spare part it is about, as a link for those who may open it. */
export function SubjectName({ subject }: { subject: Recommendation['subject'] }) {
  const isPart = subject.type === 'SPARE_PART'
  const maySee = usePermission(isPart ? Permission.INVENTORY_READ : Permission.EQUIPMENT_READ)
  const name = subject.name ?? 'No longer available'

  return (
    <Flex gap={6} align="center" wrap>
      {subject.code && <AssetCode code={subject.code} />}
      {maySee && subject.name ? (
        <Link to={isPart ? `/inventory/parts/${subject.id}` : `/equipment/${subject.id}`}>
          {name}
        </Link>
      ) : (
        <Typography.Text>{name}</Typography.Text>
      )}
    </Flex>
  )
}
