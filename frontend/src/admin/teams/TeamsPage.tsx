import {
  CheckCircleOutlined,
  PlusOutlined,
  StopOutlined,
  UsergroupAddOutlined,
} from '@ant-design/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  App,
  Button,
  Empty,
  Flex,
  Input,
  Popconfirm,
  Table,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { ignoreShownError, sortParam } from '../format'
import { clickableRow } from '../ui/clickableRow'
import { IconChip } from '../ui/IconChip'
import { ListCard } from '../ui/ListCard'
import { PageHeader } from '../ui/PageHeader'
import { StatRow, StatTile } from '../ui/StatTile'
import { StatusPill } from '../ui/StatusPill'
import { TeamFormModal } from './TeamFormModal'
import { teamsApi, type Team, type TeamFilter } from './teamsApi'

/** Maintenance teams of the organization (US-03.3). A row opens the team with its members. */
export function TeamsPage() {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [filter, setFilter] = useState<TeamFilter>({ page: 0, size: 20 })
  const [editing, setEditing] = useState<Team | null>(null)
  const [formOpen, setFormOpen] = useState(false)

  const teams = useQuery({
    queryKey: ['teams', filter],
    queryFn: () => teamsApi.list(filter),
    placeholderData: keepPreviousData,
  })

  /** The tile counts for the current search: one page of a single row each, read for its total. */
  const counts = useQuery({
    queryKey: ['teams', 'counts', filter.q],
    queryFn: async () => {
      const base = { q: filter.q, page: 0, size: 1 }
      const [all, active] = await Promise.all([
        teamsApi.list(base),
        teamsApi.list({ ...base, active: true }),
      ])
      return { all: all.totalElements, active: active.totalElements }
    },
  })

  const changeStatus = useMutation({
    mutationFn: ({ team, active }: { team: Team; active: boolean }) =>
      active ? teamsApi.activate(team.id) : teamsApi.deactivate(team.id),
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['teams'] })
      void message.success(`${saved.name} is now ${saved.active ? 'active' : 'deactivated'}.`)
    },
  })

  const openForm = (team: Team | null) => {
    setEditing(team)
    setFormOpen(true)
  }

  const showOnly = (active: boolean | undefined) => setFilter((f) => ({ ...f, active, page: 0 }))

  const columns: TableColumnsType<Team> = [
    {
      title: 'Team',
      dataIndex: 'name',
      key: 'name',
      sorter: true,
      defaultSortOrder: 'ascend',
      render: (name: string, team) => (
        <Flex gap={12} align="center">
          <IconChip icon={<UsergroupAddOutlined />} tone={team.active ? 'accent' : 'neutral'} />
          <Flex vertical style={{ minWidth: 0 }}>
            <Link to={`/admin/teams/${team.id}`}>
              <Typography.Text strong>{name}</Typography.Text>
            </Link>
            {team.description && (
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {team.description}
              </Typography.Text>
            )}
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Members',
      dataIndex: 'memberCount',
      key: 'memberCount',
      render: (count: number) =>
        count === 0 ? (
          <Typography.Text type="secondary">Nobody yet</Typography.Text>
        ) : (
          <Typography.Text strong>{count}</Typography.Text>
        ),
    },
    {
      title: 'Status',
      key: 'active',
      render: (_, team) =>
        team.active ? (
          <StatusPill tone="good" label="Active" />
        ) : (
          <StatusPill tone="neutral" label="Deactivated" />
        ),
    },
    {
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, team) => (
        <Flex gap={8} wrap justify="flex-end">
          <Button size="small" onClick={() => openForm(team)}>
            Edit
          </Button>
          {team.active ? (
            <Popconfirm
              title={`Deactivate ${team.name}?`}
              description="It gets no new members until it is activated again."
              okText="Deactivate"
              okButtonProps={{ danger: true }}
              onConfirm={() =>
                changeStatus.mutateAsync({ team, active: false }).catch(ignoreShownError)
              }
            >
              <Button size="small" danger>
                Deactivate
              </Button>
            </Popconfirm>
          ) : (
            <Button size="small" onClick={() => changeStatus.mutate({ team, active: true })}>
              Activate
            </Button>
          )}
        </Flex>
      ),
    },
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<UsergroupAddOutlined />}
        title="Maintenance teams"
        description="Groups of employees who do maintenance together. Someone can be in more than one team."
        actions={
          <Button type="primary" icon={<PlusOutlined />} onClick={() => openForm(null)}>
            New team
          </Button>
        }
      />

      <StatRow>
        <StatTile
          label="All teams"
          value={counts.data?.all}
          icon={<UsergroupAddOutlined />}
          tone="accent"
          hint="Active and deactivated"
          active={filter.active === undefined}
          onClick={() => showOnly(undefined)}
        />
        <StatTile
          label="Active"
          value={counts.data?.active}
          icon={<CheckCircleOutlined />}
          tone="good"
          hint="In use today"
          active={filter.active === true}
          onClick={() => showOnly(true)}
        />
        <StatTile
          label="Deactivated"
          value={counts.data === undefined ? undefined : counts.data.all - counts.data.active}
          icon={<StopOutlined />}
          tone="neutral"
          hint="Kept for their history"
          active={filter.active === false}
          onClick={() => showOnly(false)}
        />
      </StatRow>

      <ListCard
        toolbar={
          <Input.Search
            placeholder="Search name or description"
            allowClear
            style={{ maxWidth: 320 }}
            aria-label="Search teams"
            onSearch={(q) => setFilter((f) => ({ ...f, q: q || undefined, page: 0 }))}
          />
        }
      >
        <Table<Team>
          rowKey="id"
          onRow={clickableRow<Team>((team) => void navigate(`/admin/teams/${team.id}`))}
          columns={columns}
          dataSource={teams.data?.content}
          loading={teams.isFetching}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: (
              <Empty
                image={<UsergroupAddOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description="No teams yet. Add the first one."
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: teams.data?.totalElements,
            showSizeChanger: true,
            style: { marginInline: 16 },
          }}
          onChange={(pagination, _filters, sorter) => {
            const single = Array.isArray(sorter) ? sorter[0] : sorter
            setFilter((f) => ({
              ...f,
              page: (pagination.current ?? 1) - 1,
              size: pagination.pageSize ?? 20,
              sort: sortParam(single?.field, single?.order),
            }))
          }}
        />
      </ListCard>

      <TeamFormModal
        team={editing}
        open={formOpen}
        onClose={() => setFormOpen(false)}
        // A new team is empty, so go straight to adding its members.
        onSaved={(saved) => {
          if (!editing) {
            void navigate(`/admin/teams/${saved.id}`)
          }
        }}
      />
    </Flex>
  )
}
