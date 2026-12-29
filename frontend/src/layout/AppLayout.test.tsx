import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, it } from 'vitest'
import { routes } from '../app/routes'
import { renderRoutes, signIn } from '../test/utils'

it('lets the keyboard jump over the menu', async () => {
  await signIn()
  renderRoutes(routes, '/help')
  await screen.findByRole('heading', { level: 1, name: 'Help' })

  await userEvent.tab()

  const skip = screen.getByRole('link', { name: 'Skip to the content' })
  expect(skip).toHaveFocus()
  expect(document.querySelector(skip.getAttribute('href')!)).toBe(screen.getByRole('main'))
})

it('starts a new page at its top and names it in the browser tab', async () => {
  await signIn()
  renderRoutes(routes, '/help')
  await waitFor(() => expect(document.title).toBe('Help · Workix'))
  expect(screen.getByRole('main')).not.toHaveFocus()

  await userEvent.click(screen.getByRole('link', { name: /^First steps/ }))

  expect(await screen.findByRole('heading', { level: 1, name: 'First steps' })).toBeInTheDocument()
  expect(document.title).toBe('First steps · Workix')
  expect(screen.getByRole('main')).toHaveFocus()
})

it('closes the menu on a phone with Escape', async () => {
  await signIn()
  renderRoutes(routes, '/help')
  await userEvent.click(await screen.findByRole('button', { name: 'Open menu' }))
  expect(screen.getByRole('navigation', { name: 'Main menu' })).toBeInTheDocument()

  await userEvent.keyboard('{Escape}')

  expect(screen.queryByRole('navigation', { name: 'Main menu' })).not.toBeInTheDocument()
})
