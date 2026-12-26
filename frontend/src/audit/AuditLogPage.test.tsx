import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { page, renderRoutes, signIn } from '../test/utils'
import { auditApi, type AuditEntry } from './auditApi'

function entry(overrides: Partial<AuditEntry> = {}): AuditEntry {
  return {
    id: 'a-1',
    occurredAt: '2026-12-13T10:24:03Z',
    actorId: 'user-ada',
    actorName: 'Ada Admin',
    entityType: 'ROLE',
    entityId: 'role-12345678-aaaa',
    entityName: 'VIEWER',
    action: 'ROLE_UPDATED',
    changes: {
      permissions: { before: ['EQUIPMENT_READ'], after: ['EQUIPMENT_READ', 'AUDIT_READ'] },
    },
    details: { roleCode: 'VIEWER' },
    people: {},
    ipAddress: '127.0.0.1',
    requestId: 'req-1',
    ...overrides,
  }
}

const refused = entry({
  id: 'a-2',
  actorId: null,
  actorName: null,
  entityType: 'USER',
  entityId: 'user-tess',
  entityName: 'Tess Technician',
  action: 'LOGIN_FAILED',
  changes: {},
  details: { reason: 'WRONG_PASSWORD' },
})

beforeEach(async () => {
  // Like a factory manager: may read the audit log, but not manage users.
  await signIn([Permission.AUDIT_READ])
  vi.spyOn(auditApi, 'list').mockResolvedValue(page([entry(), refused]))
  vi.spyOn(auditApi, 'actors').mockResolvedValue([
    { id: 'user-ada', fullName: 'Ada Admin', email: 'ada@example.com', active: true },
    { id: 'user-old', fullName: 'Olga Old', email: 'olga@example.com', active: false },
  ])
})

describe('audit log page', () => {
  it('lists entries with their action, record and who did it', async () => {
    renderRoutes(routes, '/admin/audit-log')

    const row = (await screen.findByText('Role changed')).closest('tr')!
    expect(within(row).getByText('Role')).toBeInTheDocument()
    expect(within(row).getByText('VIEWER')).toBeInTheDocument()
    expect(await within(row).findByText('Ada Admin')).toBeInTheDocument()
    expect(within(row).getByText('Permissions')).toBeInTheDocument()

    const refusedRow = (await screen.findAllByText('Login refused'))
      .map((element) => element.closest('tr'))
      .find(Boolean)!
    expect(within(refusedRow).getByText('Tess Technician')).toBeInTheDocument()
    expect(within(refusedRow).getByText('System or not logged in')).toBeInTheDocument()
  })

  it('shows the change field by field when an entry is opened', async () => {
    renderRoutes(routes, '/admin/audit-log')

    const row = (await screen.findByText('Role changed')).closest('tr')!
    await userEvent.click(row)
    const drawer = await screen.findByRole('dialog')

    expect(within(drawer).getByText('EQUIPMENT_READ')).toBeInTheDocument()
    expect(within(drawer).getByText('EQUIPMENT_READ, AUDIT_READ')).toBeInTheDocument()
    expect(within(drawer).getByText('VIEWER')).toBeInTheDocument()
    expect(within(drawer).getByText('req-1')).toBeInTheDocument()
  })

  it('narrows the list from the tiles', async () => {
    renderRoutes(routes, '/admin/audit-log')

    await userEvent.click(await screen.findByRole('button', { name: /refused logins/i }))

    await waitFor(() =>
      expect(auditApi.list).toHaveBeenCalledWith(
        expect.objectContaining({ action: 'LOGIN_FAILED', page: 0, size: 50 }),
      ),
    )
  })

  it('filters by who did it', async () => {
    renderRoutes(routes, '/admin/audit-log')

    await userEvent.click(await screen.findByRole('combobox', { name: 'User' }))
    expect(await screen.findByTitle(/Olga Old.*deactivated/)).toBeInTheDocument()
    await userEvent.click(screen.getByTitle('Ada Admin (ada@example.com)'))

    await waitFor(() =>
      expect(auditApi.list).toHaveBeenCalledWith(
        expect.objectContaining({ actorId: 'user-ada', page: 0 }),
      ),
    )
  })

  it('finds a record by its number or code, and clears every filter at once', async () => {
    renderRoutes(routes, '/admin/audit-log')

    const box = await screen.findByRole('searchbox', { name: 'Item' })
    await userEvent.type(box, ' WO-000012 {Enter}')
    await waitFor(() =>
      expect(auditApi.list).toHaveBeenCalledWith(expect.objectContaining({ item: 'WO-000012' })),
    )

    vi.mocked(auditApi.list).mockClear()
    await userEvent.click(screen.getByRole('button', { name: 'Clear filters' }))
    expect(box).toHaveValue('')
    expect(screen.queryByRole('button', { name: 'Clear filters' })).not.toBeInTheDocument()
  })

  it('shows the whole history of a record from one of its entries', async () => {
    renderRoutes(routes, '/admin/audit-log')

    await userEvent.click((await screen.findByText('Role changed')).closest('tr')!)
    const drawer = await screen.findByRole('dialog')
    await userEvent.click(
      within(drawer).getByRole('button', { name: /all entries of this record/i }),
    )

    await waitFor(() =>
      expect(auditApi.list).toHaveBeenLastCalledWith({
        entityType: 'ROLE',
        entityId: 'role-12345678-aaaa',
        page: 0,
        size: 50,
      }),
    )
    expect(screen.getByText('History of Role VIEWER')).toBeInTheDocument()
  })

  it('shows people by name in the old and new values', async () => {
    vi.mocked(auditApi.list).mockResolvedValue(
      page([
        entry({
          entityType: 'WORK_ORDER',
          entityName: 'WO-000012',
          action: 'REASSIGNED',
          changes: { leadTechnicianId: { before: 'user-tess', after: 'user-ravi' } },
          details: { helperIds: ['user-tess'] },
          people: { 'user-tess': 'Tess Technician', 'user-ravi': 'Ravi Perera' },
        }),
      ]),
    )
    renderRoutes(routes, '/admin/audit-log')

    await userEvent.click((await screen.findByText('WO-000012')).closest('tr')!)
    const drawer = await screen.findByRole('dialog')
    expect(within(drawer).getByText('Lead technician')).toBeInTheDocument()
    expect(within(drawer).getByText('Ravi Perera')).toBeInTheDocument()
    expect(within(drawer).getAllByText('Tess Technician')).toHaveLength(2)
  })

  it('asks for the next page with the same filters', async () => {
    vi.mocked(auditApi.list).mockResolvedValue({
      ...page([entry()]),
      size: 50,
      totalElements: 120,
      totalPages: 3,
    })
    renderRoutes(routes, '/admin/audit-log')

    await userEvent.click(await screen.findByRole('button', { name: /refused logins/i }))
    await userEvent.click(await screen.findByRole('button', { name: 'Page 2' }))

    await waitFor(() =>
      expect(auditApi.list).toHaveBeenCalledWith(
        expect.objectContaining({ action: 'LOGIN_FAILED', page: 1 }),
      ),
    )
  })

  it('is closed to users who may not read the audit log', async () => {
    await signIn([Permission.USER_MANAGE])
    renderRoutes(routes, '/admin/audit-log')

    expect(await screen.findByText(/403|not allowed|permission/i)).toBeInTheDocument()
    expect(auditApi.list).not.toHaveBeenCalled()
  })
})
