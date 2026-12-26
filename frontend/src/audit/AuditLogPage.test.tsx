import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { routes } from '../app/routes'
import { Permission } from '../auth/permissions'
import { page, renderRoutes, signIn } from '../test/utils'
import { usersApi } from '../admin/users/usersApi'
import { auditApi, type AuditEntry } from './auditApi'

function entry(overrides: Partial<AuditEntry> = {}): AuditEntry {
  return {
    id: 'a-1',
    occurredAt: '2026-12-13T10:24:03Z',
    actorId: 'user-ada',
    entityType: 'ROLE',
    entityId: 'role-12345678-aaaa',
    action: 'ROLE_UPDATED',
    changes: {
      permissions: { before: ['EQUIPMENT_READ'], after: ['EQUIPMENT_READ', 'AUDIT_READ'] },
    },
    details: { roleCode: 'VIEWER' },
    ipAddress: '127.0.0.1',
    requestId: 'req-1',
    ...overrides,
  }
}

const refused = entry({
  id: 'a-2',
  actorId: null,
  entityType: 'USER',
  entityId: 'user-tess',
  action: 'LOGIN_FAILED',
  changes: {},
  details: { reason: 'WRONG_PASSWORD' },
})

beforeEach(async () => {
  await signIn([Permission.AUDIT_READ, Permission.USER_MANAGE])
  vi.spyOn(auditApi, 'list').mockResolvedValue(page([entry(), refused]))
  vi.spyOn(usersApi, 'list').mockResolvedValue(
    page([
      { id: 'user-ada', fullName: 'Ada Admin' },
      { id: 'user-tess', fullName: 'Tess Technician' },
    ] as never),
  )
})

describe('audit log page', () => {
  it('lists entries with their action, record and who did it', async () => {
    renderRoutes(routes, '/admin/audit-log')

    const row = (await screen.findByText('Role changed')).closest('tr')!
    expect(within(row).getByText('Role')).toBeInTheDocument()
    expect(await within(row).findByText('Ada Admin')).toBeInTheDocument()
    expect(within(row).getByText('permissions')).toBeInTheDocument()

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

  it('is closed to users who may not read the audit log', async () => {
    await signIn([Permission.USER_MANAGE])
    renderRoutes(routes, '/admin/audit-log')

    expect(await screen.findByText(/403|not allowed|permission/i)).toBeInTheDocument()
    expect(auditApi.list).not.toHaveBeenCalled()
  })
})
