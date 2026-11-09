import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { renderWithProviders, signIn } from '../test/utils'
import { Can } from './Can'
import { NO_PERMISSION_MESSAGE, PermissionButton } from './PermissionButton'
import { Permission } from './permissions'

describe('<Can>', () => {
  it('shows its children to users with the permission', async () => {
    await signIn([Permission.EQUIPMENT_MANAGE])

    renderWithProviders(
      <Can permission={Permission.EQUIPMENT_MANAGE}>
        <p>Edit form</p>
      </Can>,
    )

    expect(screen.getByText('Edit form')).toBeInTheDocument()
  })

  it('shows the fallback (or nothing) to users without it', async () => {
    await signIn([Permission.EQUIPMENT_READ])

    renderWithProviders(
      <>
        <Can permission={Permission.EQUIPMENT_MANAGE}>
          <p>Edit form</p>
        </Can>
        <Can permission={Permission.EQUIPMENT_MANAGE} fallback={<p>Read only</p>}>
          <p>Edit form 2</p>
        </Can>
      </>,
    )

    expect(screen.queryByText('Edit form')).not.toBeInTheDocument()
    expect(screen.queryByText('Edit form 2')).not.toBeInTheDocument()
    expect(screen.getByText('Read only')).toBeInTheDocument()
  })

  it('shows nothing when nobody is logged in', () => {
    renderWithProviders(
      <Can permission={Permission.EQUIPMENT_READ}>
        <p>Secret</p>
      </Can>,
    )

    expect(screen.queryByText('Secret')).not.toBeInTheDocument()
  })
})

describe('<PermissionButton>', () => {
  it('is a normal button for users with the permission', async () => {
    await signIn([Permission.WORK_ORDER_MANAGE])
    const onClick = vi.fn()

    renderWithProviders(
      <PermissionButton permission={Permission.WORK_ORDER_MANAGE} onClick={onClick}>
        New work order
      </PermissionButton>,
    )
    await userEvent.click(screen.getByRole('button', { name: 'New work order' }))

    expect(onClick).toHaveBeenCalledOnce()
  })

  it('is disabled with an explanation for users without the permission', async () => {
    await signIn([])
    const onClick = vi.fn()

    renderWithProviders(
      <PermissionButton permission={Permission.WORK_ORDER_MANAGE} onClick={onClick}>
        New work order
      </PermissionButton>,
    )
    const button = screen.getByRole('button', { name: 'New work order' })
    await userEvent.hover(button.parentElement!)

    expect(button).toBeDisabled()
    expect(await screen.findByText(NO_PERMISSION_MESSAGE)).toBeInTheDocument()
    await userEvent.click(button, { pointerEventsCheck: 0 })
    expect(onClick).not.toHaveBeenCalled()
  })

  it('can be hidden instead of disabled', async () => {
    await signIn([])

    renderWithProviders(
      <PermissionButton permission={Permission.USER_MANAGE} whenDenied="hide">
        Invite user
      </PermissionButton>,
    )

    expect(screen.queryByRole('button', { name: 'Invite user' })).not.toBeInTheDocument()
  })

  it('stays disabled when the caller disables it, even with the permission', async () => {
    await signIn([Permission.WORK_ORDER_MANAGE])

    renderWithProviders(
      <PermissionButton permission={Permission.WORK_ORDER_MANAGE} disabled>
        New work order
      </PermissionButton>,
    )

    expect(screen.getByRole('button', { name: 'New work order' })).toBeDisabled()
  })
})
