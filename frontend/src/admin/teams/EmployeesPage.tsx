import { IdcardOutlined } from '@ant-design/icons'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Button,
  Drawer,
  Empty,
  Flex,
  Input,
  Select,
  Skeleton,
  Table,
  Tag,
  Timeline,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState } from 'react'
import { Link } from 'react-router'
import { toApiError } from '../../api/errors'
import { departmentsApi } from '../departments/departmentsApi'
import { formatDateTime } from '../format'
import { EntityAvatar } from '../ui/EntityAvatar'
import { ListCard } from '../ui/ListCard'
import { PageHeader } from '../ui/PageHeader'
import { employeesApi, type Assignment, type Employee, type EmployeeFilter } from './employeesApi'
import { teamsApi } from './teamsApi'

/** Everything in one page: an organization has a few dozen departments and teams, and the API returns 100 at most. */
const ALL = { page: 0, size: 100 }

function period(assignment: Assignment): string {
  const from = `From ${formatDateTime(assignment.joinedAt)}`
  const by = (person: { fullName: string } | null) => (person ? ` by ${person.fullName}` : '')
  return assignment.leftAt
    ? `${from}${by(assignment.addedBy)} to ${formatDateTime(assignment.leftAt)}${by(assignment.removedBy)}`
    : `${from}${by(assignment.addedBy)} until now`
}

function HistoryDrawer({ employee, onClose }: { employee: Employee | null; onClose: () => void }) {
  const id = employee?.id
  const assignments = useQuery({
    queryKey: ['employees', id, 'assignments'],
    queryFn: () => employeesApi.assignments(id!),
    enabled: id !== undefined,
  })

  return (
    <Drawer
      title={employee ? `Departments and teams of ${employee.fullName}` : ''}
      open={employee !== null}
      onClose={onClose}
      size={460}
    >
      {assignments.isError ? (
        <Alert type="error" showIcon title={toApiError(assignments.error).message} />
      ) : !assignments.data ? (
        <Skeleton active />
      ) : assignments.data.length === 0 ? (
        <Empty description="Never assigned to a department or team." />
      ) : (
        <Timeline
          items={assignments.data.map((assignment) => ({
            key: assignment.id,
            color: assignment.leftAt ? 'gray' : 'green',
            content: (
              <Flex vertical>
                <Typography.Text strong>
                  {assignment.target.name}{' '}
                  <Tag>{assignment.kind === 'TEAM' ? 'Team' : 'Department'}</Tag>
                </Typography.Text>
                <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                  {period(assignment)}
                </Typography.Text>
              </Flex>
            ),
          }))}
        />
      )}
    </Drawer>
  )
}

/** Which department and maintenance teams each employee belongs to (US-03.3). Accounts are on the Users page. */
export function EmployeesPage() {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const [filter, setFilter] = useState<EmployeeFilter>({ page: 0, size: 20, active: true })
  const [history, setHistory] = useState<Employee | null>(null)

  const employees = useQuery({
    queryKey: ['employees', filter],
    queryFn: () => employeesApi.list(filter),
    placeholderData: keepPreviousData,
  })
  const departments = useQuery({
    queryKey: ['departments', { ...ALL, active: true }],
    queryFn: () => departmentsApi.list({ ...ALL, active: true }),
  })
  const teams = useQuery({ queryKey: ['teams', ALL], queryFn: () => teamsApi.list(ALL) })

  const assign = useMutation({
    mutationFn: ({ employee, departmentId }: { employee: Employee; departmentId: string | null }) =>
      employeesApi.assignDepartment(employee.id, departmentId),
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['employees'] })
      void message.success(
        saved.department
          ? `${saved.fullName} now works in ${saved.department.name}.`
          : `${saved.fullName} has no department now.`,
      )
    },
  })

  const departmentOptions = (departments.data?.content ?? []).map((department) => ({
    value: department.id,
    label: department.name,
  }))

  const columns: TableColumnsType<Employee> = [
    {
      title: 'Employee',
      key: 'fullName',
      render: (_, employee) => (
        <Flex gap={12} align="center">
          <EntityAvatar name={employee.fullName} />
          <Flex vertical style={{ minWidth: 0 }}>
            <Flex gap={8} align="center" wrap>
              <Typography.Text strong>{employee.fullName}</Typography.Text>
              {!employee.active && <Tag>Deactivated</Tag>}
            </Flex>
            <Typography.Text type="secondary" style={{ fontSize: 13 }}>
              {employee.email}
            </Typography.Text>
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Department',
      key: 'department',
      render: (_, employee) => {
        const own = employee.department
        // A deactivated department is not offered, but someone who is still in it must see its name.
        const options =
          own && !departmentOptions.some((option) => option.value === own.id)
            ? [...departmentOptions, { value: own.id, label: own.name }]
            : departmentOptions
        return (
          <Select
            aria-label={`Department of ${employee.fullName}`}
            style={{ width: 220 }}
            placeholder="No department"
            allowClear
            disabled={!employee.active && !own}
            loading={assign.isPending && assign.variables.employee.id === employee.id}
            value={own?.id}
            options={options}
            showSearch={{ optionFilterProp: 'label' }}
            onChange={(departmentId?: string) =>
              assign.mutate({ employee, departmentId: departmentId ?? null })
            }
          />
        )
      },
    },
    {
      title: 'Maintenance teams',
      key: 'teams',
      render: (_, employee) =>
        employee.teams.length === 0 ? (
          <Typography.Text type="secondary">No team</Typography.Text>
        ) : (
          <Flex gap={4} wrap>
            {employee.teams.map((team) => (
              <Link key={team.id} to={`/admin/teams/${team.id}`}>
                <Tag color="blue">{team.name}</Tag>
              </Link>
            ))}
          </Flex>
        ),
    },
    {
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, employee) => (
        <Button size="small" onClick={() => setHistory(employee)}>
          History
        </Button>
      ),
    },
  ]

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<IdcardOutlined />}
        title="Employees"
        description="The department each employee works in and the maintenance teams they are in. Open a team to change its members."
      />

      <ListCard
        toolbar={
          <Flex gap={8} wrap>
            <Input.Search
              placeholder="Search name or email"
              allowClear
              style={{ maxWidth: 320 }}
              aria-label="Search employees"
              onSearch={(q) => setFilter((f) => ({ ...f, q: q || undefined, page: 0 }))}
            />
            <Select
              aria-label="Department"
              style={{ width: 200 }}
              allowClear
              placeholder="Any department"
              value={filter.departmentId}
              options={departmentOptions}
              onChange={(departmentId?: string) =>
                setFilter((f) => ({ ...f, departmentId, page: 0 }))
              }
            />
            <Select
              aria-label="Team"
              style={{ width: 200 }}
              allowClear
              placeholder="Any team"
              value={filter.teamId}
              options={teams.data?.content.map((team) => ({ value: team.id, label: team.name }))}
              onChange={(teamId?: string) => setFilter((f) => ({ ...f, teamId, page: 0 }))}
            />
            <Select
              aria-label="Status"
              style={{ width: 160 }}
              value={filter.active === undefined ? 'all' : filter.active ? 'active' : 'inactive'}
              options={[
                { value: 'active', label: 'Active' },
                { value: 'inactive', label: 'Deactivated' },
                { value: 'all', label: 'Everyone' },
              ]}
              onChange={(value: string) =>
                setFilter((f) => ({
                  ...f,
                  active: value === 'all' ? undefined : value === 'active',
                  page: 0,
                }))
              }
            />
          </Flex>
        }
      >
        <Table<Employee>
          rowKey="id"
          columns={columns}
          dataSource={employees.data?.content}
          loading={employees.isFetching}
          scroll={{ x: 'max-content' }}
          locale={{
            emptyText: (
              <Empty
                image={<IdcardOutlined style={{ fontSize: 40, opacity: 0.35 }} />}
                description="No employees match this search."
                style={{ padding: 24 }}
              />
            ),
          }}
          pagination={{
            current: (filter.page ?? 0) + 1,
            pageSize: filter.size,
            total: employees.data?.totalElements,
            showSizeChanger: true,
            style: { marginInline: 16 },
            onChange: (page, size) => setFilter((f) => ({ ...f, page: page - 1, size })),
          }}
        />
      </ListCard>

      <HistoryDrawer employee={history} onClose={() => setHistory(null)} />
    </Flex>
  )
}
