import { EditOutlined, UserAddOutlined, UsergroupAddOutlined } from '@ant-design/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Button,
  Card,
  Empty,
  Flex,
  Popconfirm,
  Result,
  Select,
  Skeleton,
  Table,
  Tabs,
  Tag,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { toApiError } from '../../api/errors'
import { formatDateTime, ignoreShownError } from '../format'
import { EntityAvatar } from '../ui/EntityAvatar'
import { ListCard } from '../ui/ListCard'
import { PageHeader } from '../ui/PageHeader'
import { StatusPill } from '../ui/StatusPill'
import { employeesApi } from './employeesApi'
import { TeamFormModal } from './TeamFormModal'
import { teamsApi, type PersonReference, type Team, type TeamMember } from './teamsApi'

const PAGE_SIZE = 20

function MemberName({ person }: { person: PersonReference }) {
  return (
    <Flex gap={12} align="center">
      <EntityAvatar name={person.fullName} />
      <Typography.Text strong>{person.fullName}</Typography.Text>
      {!person.active && <Tag>Deactivated</Tag>}
    </Flex>
  )
}

/** Picks an active employee who is not in the team yet; the server searches by name or email. */
function AddMember({ team }: { team: Team }) {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const [search, setSearch] = useState('')
  const [chosen, setChosen] = useState<string>()

  const employees = useQuery({
    queryKey: ['employees', 'picker', search],
    queryFn: () => employeesApi.list({ q: search || undefined, active: true, page: 0, size: 50 }),
    placeholderData: keepPreviousData,
  })

  const add = useMutation({
    mutationFn: (userId: string) => teamsApi.addMember(team.id, userId),
    onSuccess: async (member) => {
      setChosen(undefined)
      setSearch('')
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['teams'] }),
        queryClient.invalidateQueries({ queryKey: ['employees'] }),
      ])
      void message.success(`${member.employee.fullName} is now in ${team.name}.`)
    },
  })

  return (
    <Flex gap={8} wrap>
      <Select
        aria-label="Employee to add"
        style={{ width: 340, maxWidth: '100%' }}
        placeholder="Search an employee by name or email"
        value={chosen}
        loading={employees.isFetching}
        showSearch={{ filterOption: false, onSearch: setSearch }}
        options={employees.data?.content.map((employee) => {
          const inTeam = employee.teams.some((other) => other.id === team.id)
          return {
            value: employee.id,
            label: inTeam
              ? `${employee.fullName} (already in the team)`
              : `${employee.fullName} · ${employee.email}`,
            disabled: inTeam,
          }
        })}
        onChange={setChosen}
      />
      <Button
        type="primary"
        icon={<UserAddOutlined />}
        disabled={!chosen}
        loading={add.isPending}
        onClick={() => chosen && add.mutate(chosen)}
      >
        Add member
      </Button>
    </Flex>
  )
}

function MemberTable({ team, current }: { team: Team; current: boolean }) {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const [page, setPage] = useState(0)

  // The history shows everybody, also who is still in the team.
  const filter = { current: current || undefined, page, size: PAGE_SIZE }
  const members = useQuery({
    queryKey: ['teams', team.id, 'members', filter],
    queryFn: () => teamsApi.members(team.id, filter),
    placeholderData: keepPreviousData,
  })

  const remove = useMutation({
    mutationFn: (userId: string) => teamsApi.removeMember(team.id, userId),
    onSuccess: async (member) => {
      setPage(0)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['teams'] }),
        queryClient.invalidateQueries({ queryKey: ['employees'] }),
      ])
      void message.success(`${member.employee.fullName} is no longer in ${team.name}.`)
    },
  })

  const columns: TableColumnsType<TeamMember> = [
    {
      title: 'Employee',
      key: 'employee',
      render: (_, member) => <MemberName person={member.employee} />,
    },
    {
      title: 'Joined',
      key: 'joinedAt',
      render: (_, member) => formatDateTime(member.joinedAt),
    },
    {
      title: 'Added by',
      key: 'addedBy',
      render: (_, member) => member.addedBy?.fullName ?? '–',
    },
    ...(current
      ? ([
          {
            title: 'Actions',
            key: 'actions',
            align: 'right',
            render: (_, member) => (
              <Popconfirm
                title={`Remove ${member.employee.fullName}?`}
                description="Their time in the team stays in the history."
                okText="Remove"
                okButtonProps={{ danger: true }}
                onConfirm={() => remove.mutateAsync(member.employee.id).catch(ignoreShownError)}
              >
                <Button size="small" danger>
                  Remove
                </Button>
              </Popconfirm>
            ),
          },
        ] satisfies TableColumnsType<TeamMember>)
      : ([
          {
            title: 'Left',
            key: 'leftAt',
            render: (_, member) =>
              member.leftAt ? (
                formatDateTime(member.leftAt)
              ) : (
                <StatusPill tone="good" label="In the team" />
              ),
          },
          {
            title: 'Removed by',
            key: 'removedBy',
            render: (_, member) => member.removedBy?.fullName ?? '–',
          },
        ] satisfies TableColumnsType<TeamMember>)),
  ]

  return (
    <ListCard toolbar={current && team.active ? <AddMember team={team} /> : undefined}>
      <Table<TeamMember>
        rowKey="id"
        columns={columns}
        dataSource={members.data?.content}
        loading={members.isFetching}
        scroll={{ x: 'max-content' }}
        locale={{
          emptyText: (
            <Empty
              image={<UserAddOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
              description={
                current ? 'Nobody is in this team yet.' : 'Nobody was ever in this team.'
              }
              style={{ padding: 24 }}
            />
          ),
        }}
        pagination={{
          current: page + 1,
          pageSize: PAGE_SIZE,
          total: members.data?.totalElements,
          hideOnSinglePage: true,
          style: { marginInline: 16 },
          onChange: (next) => setPage(next - 1),
        }}
      />
    </ListCard>
  )
}

/** One maintenance team: who is in it now, adding and removing members, and who was in it before (US-03.3). */
export function TeamDetailPage() {
  const { id = '' } = useParams()
  const [editing, setEditing] = useState(false)
  const team = useQuery({ queryKey: ['teams', id], queryFn: () => teamsApi.get(id) })

  if (team.isError) {
    return (
      <Result
        status={toApiError(team.error).status === 404 ? '404' : 'error'}
        title="This team could not be shown"
        subTitle={toApiError(team.error).message}
        extra={<Link to="/admin/teams">Back to maintenance teams</Link>}
      />
    )
  }
  if (!team.data) {
    return (
      <Card>
        <Skeleton active />
      </Card>
    )
  }

  return (
    <Flex vertical gap={16}>
      <Link to="/admin/teams">Back to maintenance teams</Link>
      <PageHeader
        icon={<UsergroupAddOutlined />}
        title={team.data.name}
        description={team.data.description ?? undefined}
        actions={
          <Button icon={<EditOutlined />} onClick={() => setEditing(true)}>
            Edit
          </Button>
        }
      />
      {!team.data.active && (
        <Alert
          type="info"
          showIcon
          title="This team is deactivated. Activate it in the list of teams to add members."
        />
      )}
      <Tabs
        items={[
          {
            key: 'members',
            label: `Members (${team.data.memberCount})`,
            children: <MemberTable team={team.data} current />,
          },
          {
            key: 'history',
            label: 'History',
            children: <MemberTable team={team.data} current={false} />,
          },
        ]}
      />
      <TeamFormModal team={team.data} open={editing} onClose={() => setEditing(false)} />
    </Flex>
  )
}
