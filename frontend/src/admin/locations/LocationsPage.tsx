import {
  ApartmentOutlined,
  BankOutlined,
  EnvironmentOutlined,
  NodeIndexOutlined,
  PlusOutlined,
} from '@ant-design/icons'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Alert,
  App,
  Button,
  Empty,
  Flex,
  Form,
  Input,
  Modal,
  Popconfirm,
  Table,
  Tag,
  Typography,
  type TableColumnsType,
} from 'antd'
import { useState, type ReactNode } from 'react'
import { ignoreShownError } from '../format'
import { applyFieldErrors } from '../../api/formErrors'
import { toApiError } from '../../api/errors'
import { clickableRow } from '../ui/clickableRow'
import { IconChip } from '../ui/IconChip'
import { ListCard } from '../ui/ListCard'
import { PageHeader } from '../ui/PageHeader'
import { StatRow, StatTile } from '../ui/StatTile'
import { StatusPill } from '../ui/StatusPill'
import {
  CHILD_TYPE,
  LOCATION_TYPE_LABELS,
  locationsApi,
  type LocationNode,
  type LocationType,
} from './locationsApi'

/** One icon per level, so the depth of a row is readable without counting the indents. */
const TYPE_ICONS: Record<LocationType, ReactNode> = {
  SITE: <BankOutlined />,
  AREA: <ApartmentOutlined />,
  PRODUCTION_LINE: <NodeIndexOutlined />,
}

interface LocationForm {
  name: string
  description?: string
}

/** What the form is doing: adding a location of `type` under `parent`, or editing `location`. */
type FormTarget =
  | { mode: 'create'; type: LocationType; parent: LocationNode | null }
  | { mode: 'edit'; location: LocationNode }

/** The tree as table rows: Ant Design expands rows that have a `children` array, so leaves have none. */
interface LocationRow extends Omit<LocationNode, 'children'> {
  children?: LocationRow[]
  /** Set in a list of one type, where the parents are not shown: "Main plant / Press shop". */
  within?: string
}

function toRows(nodes: LocationNode[]): LocationRow[] {
  return nodes.map(({ children, ...node }) =>
    children.length > 0 ? { ...node, children: toRows(children) } : node,
  )
}

/** Every location of one type, without the rows under it, each with the names of what it stands in. */
function ofType(nodes: LocationNode[], type: LocationType, within: string[] = []): LocationRow[] {
  return nodes.flatMap(({ children, ...node }) => [
    ...(node.type === type ? [{ ...node, within: within.join(' / ') }] : []),
    ...ofType(children, type, [...within, node.name]),
  ])
}

function allIds(nodes: LocationNode[]): string[] {
  return nodes.flatMap((node) => [node.id, ...allIds(node.children)])
}

function countByType(nodes: LocationNode[]): Record<LocationType, number> {
  const counts: Record<LocationType, number> = { SITE: 0, AREA: 0, PRODUCTION_LINE: 0 }
  const walk = (list: LocationNode[]) => {
    for (const node of list) {
      counts[node.type] += 1
      walk(node.children)
    }
  }
  walk(nodes)
  return counts
}

function formTitle(target: FormTarget): string {
  if (target.mode === 'edit') {
    return `Edit ${target.location.name}`
  }
  const label = LOCATION_TYPE_LABELS[target.type].toLowerCase()
  return target.parent ? `New ${label} in ${target.parent.name}` : `New ${label}`
}

function LocationFormModal({
  target,
  onClose,
}: {
  target: FormTarget | null
  onClose: () => void
}) {
  const [form] = Form.useForm<LocationForm>()
  const [error, setError] = useState<string | null>(null)
  const queryClient = useQueryClient()
  const { message } = App.useApp()

  const save = useMutation({
    mutationFn: (values: LocationForm) => {
      const description = values.description?.trim() || null
      if (!target) {
        throw new Error('The location form is not open.')
      }
      if (target.mode === 'edit') {
        return locationsApi.update(target.location.id, {
          name: values.name,
          description,
          version: target.location.version,
        })
      }
      return locationsApi.create({
        type: target.type,
        parentId: target.parent?.id ?? null,
        name: values.name,
        description,
      })
    },
    meta: { silent: true },
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['locations'] })
      void message.success(`${saved.path} was saved.`)
      onClose()
    },
    onError: (e) => {
      if (toApiError(e).code === 'LOCATION_NAME_TAKEN') {
        form.setFields([{ name: 'name', errors: [toApiError(e).message] }])
        setError(null)
      } else {
        setError(applyFieldErrors(form, e))
      }
    },
  })

  return (
    <Modal
      title={target ? formTitle(target) : ''}
      open={target !== null}
      onCancel={onClose}
      onOk={() => form.submit()}
      okText="Save"
      confirmLoading={save.isPending}
      destroyOnHidden
      afterOpenChange={(visible) => {
        if (visible) {
          setError(null)
          form.resetFields()
        }
      }}
    >
      {error && <Alert type="error" title={error} showIcon style={{ marginBottom: 16 }} />}
      <Form<LocationForm>
        form={form}
        layout="vertical"
        requiredMark="optional"
        initialValues={
          target?.mode === 'edit'
            ? {
                name: target.location.name,
                description: target.location.description ?? undefined,
              }
            : {}
        }
        onFinish={(values) => save.mutate(values)}
      >
        <Form.Item
          label="Name"
          name="name"
          rules={[{ required: true, whitespace: true, message: 'Enter a name.' }, { max: 100 }]}
        >
          <Input />
        </Form.Item>
        <Form.Item label="Description" name="description" rules={[{ max: 500 }]}>
          <Input.TextArea autoSize={{ minRows: 2, maxRows: 4 }} />
        </Form.Item>
      </Form>
    </Modal>
  )
}

/** The location hierarchy (US-03.2): sites contain areas, areas contain production lines. */
export function LocationsPage() {
  const { message } = App.useApp()
  const queryClient = useQueryClient()
  const [target, setTarget] = useState<FormTarget | null>(null)
  /** Everything starts expanded; this holds the rows the user folded. */
  const [collapsed, setCollapsed] = useState<Set<string>>(new Set())
  const tree = useQuery({ queryKey: ['locations', 'tree'], queryFn: locationsApi.tree })

  /** A tile narrows the list to one kind of location; none shows the whole tree. */
  const [only, setOnly] = useState<LocationType | null>(null)
  const nodes = tree.data ?? []
  const counts = tree.data ? countByType(nodes) : undefined

  const changeStatus = useMutation({
    mutationFn: ({ id, active }: { id: string; active: boolean }) =>
      active ? locationsApi.activate(id) : locationsApi.deactivate(id),
    onSuccess: async (saved) => {
      await queryClient.invalidateQueries({ queryKey: ['locations'] })
      void message.success(`${saved.path} is now ${saved.active ? 'active' : 'deactivated'}.`)
    },
  })

  const findNode = (id: string, list = nodes): LocationNode | null => {
    for (const node of list) {
      if (node.id === id) {
        return node
      }
      const found = findNode(id, node.children)
      if (found) {
        return found
      }
    }
    return null
  }

  const columns: TableColumnsType<LocationRow> = [
    {
      title: 'Location',
      dataIndex: 'name',
      key: 'name',
      render: (name: string, row) => (
        <Flex gap={12} align="center">
          <IconChip
            icon={TYPE_ICONS[row.type]}
            tone={row.active ? 'accent' : 'neutral'}
            size={32}
          />
          <Flex vertical style={{ minWidth: 0 }}>
            <Typography.Text strong>{name}</Typography.Text>
            {row.within && (
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                In {row.within}
              </Typography.Text>
            )}
            {row.description && (
              <Typography.Text type="secondary" style={{ fontSize: 13 }}>
                {row.description}
              </Typography.Text>
            )}
          </Flex>
        </Flex>
      ),
    },
    {
      title: 'Type',
      dataIndex: 'type',
      key: 'type',
      render: (type: LocationType) => <Tag color="blue">{LOCATION_TYPE_LABELS[type]}</Tag>,
    },
    {
      title: 'Status',
      key: 'active',
      render: (_, row) =>
        row.active ? (
          <StatusPill tone="good" label="Active" />
        ) : (
          <StatusPill tone="neutral" label="Deactivated" />
        ),
    },
    {
      title: 'Actions',
      key: 'actions',
      align: 'right',
      render: (_, row) => {
        const node = findNode(row.id)
        const childType = CHILD_TYPE[row.type]
        return (
          <Flex gap={8} wrap justify="flex-end">
            {childType && row.active && node && (
              <Button
                size="small"
                icon={<PlusOutlined />}
                onClick={() => setTarget({ mode: 'create', type: childType, parent: node })}
              >
                Add {LOCATION_TYPE_LABELS[childType].toLowerCase()}
              </Button>
            )}
            {node && (
              <Button size="small" onClick={() => setTarget({ mode: 'edit', location: node })}>
                Edit
              </Button>
            )}
            {row.active ? (
              <Popconfirm
                title={`Deactivate ${row.name}?`}
                description="Locations inside it must be deactivated first."
                okText="Deactivate"
                okButtonProps={{ danger: true }}
                onConfirm={() =>
                  changeStatus.mutateAsync({ id: row.id, active: false }).catch(ignoreShownError)
                }
              >
                <Button size="small" danger>
                  Deactivate
                </Button>
              </Popconfirm>
            ) : (
              <Button
                size="small"
                onClick={() => changeStatus.mutate({ id: row.id, active: true })}
              >
                Activate
              </Button>
            )}
          </Flex>
        )
      },
    },
  ]

  const newSite = (
    <Button
      type="primary"
      icon={<PlusOutlined />}
      onClick={() => setTarget({ mode: 'create', type: 'SITE', parent: null })}
    >
      New site
    </Button>
  )

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<EnvironmentOutlined />}
        title="Locations"
        description="Where the equipment stands. Sites contain areas, and areas contain production lines."
        actions={newSite}
      />

      <StatRow>
        <StatTile
          label="All locations"
          value={counts && counts.SITE + counts.AREA + counts.PRODUCTION_LINE}
          icon={<EnvironmentOutlined />}
          tone="accent"
          hint="The whole tree"
          active={only === null}
          onClick={() => setOnly(null)}
        />
        <StatTile
          label="Sites"
          active={only === 'SITE'}
          onClick={() => setOnly('SITE')}
          value={counts?.SITE}
          icon={<BankOutlined />}
          tone="accent"
          hint="Factories or plants"
        />
        <StatTile
          label="Areas"
          active={only === 'AREA'}
          onClick={() => setOnly('AREA')}
          value={counts?.AREA}
          icon={<ApartmentOutlined />}
          tone="accent"
          hint="Inside the sites"
        />
        <StatTile
          label="Production lines"
          active={only === 'PRODUCTION_LINE'}
          onClick={() => setOnly('PRODUCTION_LINE')}
          value={counts?.PRODUCTION_LINE}
          icon={<NodeIndexOutlined />}
          tone="accent"
          hint="Inside the areas"
        />
      </StatRow>

      {nodes.length === 0 && tree.data ? (
        <ListCard>
          <Empty
            image={<EnvironmentOutlined style={{ fontSize: 48, opacity: 0.35 }} />}
            description="No locations yet. Start by adding a site."
            style={{ padding: 40 }}
          >
            {newSite}
          </Empty>
        </ListCard>
      ) : (
        <ListCard
          toolbar={
            <Flex gap={8} wrap justify="space-between" align="center">
              <Typography.Text type="secondary">
                {only
                  ? `Showing ${LOCATION_TYPE_LABELS[only].toLowerCase()}s only.`
                  : 'Open a site to see its areas, and an area to see its production lines.'}
              </Typography.Text>
              <Flex gap={8} style={{ visibility: only ? 'hidden' : 'visible' }}>
                <Button size="small" onClick={() => setCollapsed(new Set())}>
                  Expand all
                </Button>
                <Button size="small" onClick={() => setCollapsed(new Set(allIds(nodes)))}>
                  Collapse all
                </Button>
              </Flex>
            </Flex>
          }
        >
          <Table<LocationRow>
            rowKey="id"
            onRow={clickableRow<LocationRow>((row) => {
              const node = findNode(row.id)
              if (node) {
                setTarget({ mode: 'edit', location: node })
              }
            })}
            columns={columns}
            dataSource={only ? ofType(nodes, only) : toRows(nodes)}
            loading={tree.isFetching}
            pagination={false}
            scroll={{ x: 'max-content' }}
            expandable={{
              expandedRowKeys: allIds(nodes).filter((id) => !collapsed.has(id)),
              onExpand: (expanded, row) =>
                setCollapsed((previous) => {
                  const next = new Set(previous)
                  if (expanded) {
                    next.delete(row.id)
                  } else {
                    next.add(row.id)
                  }
                  return next
                }),
            }}
          />
        </ListCard>
      )}

      <LocationFormModal target={target} onClose={() => setTarget(null)} />
    </Flex>
  )
}
