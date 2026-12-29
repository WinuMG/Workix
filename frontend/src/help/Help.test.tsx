import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { routes } from '../app/routes'
import { renderRoutes, signIn } from '../test/utils'
import { GUIDES, loadGuide } from './guides'

/** Everything the app can write on a screen. */
const APP = Object.entries(
  import.meta.glob<string>(['../**/*.{ts,tsx}', '!../**/*.test.*', '!./**'], {
    query: '?raw',
    import: 'default',
    eager: true,
  }),
)
  .map(([, source]) => source)
  .join('\n')
  .replaceAll(/\s+/g, ' ')

/** Bold in the guides without being the name of something on a screen. */
const ONLY_EMPHASIS = [
  'The menu on the left',
  'Shift + Tab',
  'If someone is in danger, act first and report afterwards.',
  'Lead or helper:',
]

describe('help', () => {
  it('puts the guide of the own job first', async () => {
    await signIn([], { roles: ['MAINTENANCE_TECHNICIAN'] })
    renderRoutes(routes, '/help')

    const mine = within(await screen.findByRole('region', { name: 'For you' }))
    expect(mine.getAllByRole('link').map((link) => link.getAttribute('href'))).toEqual([
      '/help/getting-started',
      '/help/technician',
    ])
    const others = within(screen.getByRole('region', { name: 'Other jobs' }))
    expect(others.getAllByRole('link')).toHaveLength(GUIDES.length - 2)
  })

  it('shows a guide and leads to its sections', async () => {
    await signIn()
    renderRoutes(routes, '/help/technician')

    const contents = within(await screen.findByRole('navigation', { name: 'On this page' }))
    const section = screen.getByRole('heading', { level: 2, name: 'Get parts for a job' })
    section.scrollIntoView = () => {}
    await userEvent.click(contents.getByRole('link', { name: 'Get parts for a job' }))

    expect(section).toHaveFocus()
    expect(screen.getByRole('table')).toBeInTheDocument()
  })

  it('says so when there is no such guide', async () => {
    await signIn()
    renderRoutes(routes, '/help/unknown')

    expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeInTheDocument()
  })

  it.each(GUIDES)('uses the words of the screens in the guide "$title"', async ({ slug }) => {
    const bold = [...(await loadGuide(slug)).matchAll(/\*\*(.+?)\*\*/g)].map((match) => match[1])

    expect(bold.length).toBeGreaterThan(5)
    expect(bold.filter((name) => !ONLY_EMPHASIS.includes(name) && !APP.includes(name))).toEqual([])
  })
})
