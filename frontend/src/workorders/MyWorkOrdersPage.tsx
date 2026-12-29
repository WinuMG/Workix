import { CarryOutOutlined, RightOutlined } from '../admin/ui/icons'
import { useQuery } from '@tanstack/react-query'
import { Card, Col, Empty, Flex, Row, Skeleton, Typography } from 'antd'
import dayjs from 'dayjs'
import { useNavigate } from 'react-router'
import { PageHeader } from '../admin/ui/PageHeader'
import { useAuth } from '../auth/useAuth'
import { PriorityBadge, WorkOrderNumber, WorkOrderStatusBadge } from './badges'
import { isOverdue, UNFINISHED, workOrdersApi, type WorkOrderSummary } from './workOrdersApi'

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })

/**
 * The technician's own work (US-05.2, sub-task 05.2.2): every unfinished order they lead or help on, the most urgent
 * first, as large cards for a tablet. A tap opens the order with its start, hold and complete buttons.
 */
export function MyWorkOrdersPage() {
  const { user } = useAuth()
  const navigate = useNavigate()
  const filter = { technicianId: user?.id, status: UNFINISHED, size: 100 }
  const mine = useQuery({
    queryKey: ['work-orders', 'mine', filter],
    queryFn: () => workOrdersApi.list(filter),
    enabled: user !== null,
  })

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<CarryOutOutlined />}
        title="My work orders"
        description="The jobs you lead or help on, the most urgent first."
      />
      {!mine.data ? (
        <Skeleton active />
      ) : mine.data.content.length === 0 ? (
        <Card>
          <Empty description="Nothing assigned to you right now." />
        </Card>
      ) : (
        <Row gutter={[16, 16]}>
          {mine.data.content.map((order) => (
            <Col key={order.id} xs={24} md={12} xl={8}>
              <Card
                hoverable
                role="link"
                aria-label={`${order.numberLabel} ${order.title}`}
                tabIndex={0}
                onClick={() => navigate(`/work-orders/${order.id}`)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter' || event.key === ' ') {
                    navigate(`/work-orders/${order.id}`)
                  }
                }}
                styles={{ body: { padding: 20 } }}
                style={{ height: '100%' }}
              >
                <OrderCard order={order} leading={order.leadTechnician?.id === user?.id} />
              </Card>
            </Col>
          ))}
        </Row>
      )}
      <Typography.Text type="secondary" style={{ fontSize: 12 }}>
        Completed orders wait for a manager to verify them and leave this list.
      </Typography.Text>
    </Flex>
  )
}

function OrderCard({ order, leading }: { order: WorkOrderSummary; leading: boolean }) {
  return (
    <Flex vertical gap={10}>
      <Flex justify="space-between" align="center" gap={8}>
        <WorkOrderNumber label={order.numberLabel} />
        <RightOutlined aria-hidden />
      </Flex>
      <Typography.Text strong style={{ fontSize: 17 }}>
        {order.title}
      </Typography.Text>
      {order.equipment && (
        <Typography.Text type="secondary">
          {order.equipment.assetCode} · {order.equipment.name}
        </Typography.Text>
      )}
      <Flex gap={8} wrap>
        <PriorityBadge priority={order.priority} score={order.priorityScore} />
        <WorkOrderStatusBadge status={order.status} />
      </Flex>
      <Flex justify="space-between" wrap gap={8}>
        <Typography.Text type="secondary">
          {leading ? 'You lead this job' : 'You help on this job'}
        </Typography.Text>
        {order.dueDate && (
          <Typography.Text type={isOverdue(order) ? 'danger' : 'secondary'}>
            Due {dateFormat.format(dayjs(order.dueDate).toDate())}
            {isOverdue(order) && ' · Overdue'}
          </Typography.Text>
        )}
      </Flex>
    </Flex>
  )
}
