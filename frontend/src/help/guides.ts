/** The user guides (US-15.3), one per role. The texts are the Markdown files in `guides/`, also linked from the docs. */
export interface Guide {
  slug: string
  title: string
  summary: string
  /** The role this guide is for; none: for everybody. */
  role?: string
}

export const GUIDES: Guide[] = [
  {
    slug: 'getting-started',
    title: 'First steps',
    summary: 'Log in, find your way and choose what you are told. For everybody.',
  },
  {
    slug: 'production-supervisor',
    title: 'Production supervisor',
    summary: 'Report a breakdown and keep track of when machines stand still.',
    role: 'PRODUCTION_SUPERVISOR',
  },
  {
    slug: 'technician',
    title: 'Maintenance technician',
    summary: 'Do your jobs, take parts and write down what you did.',
    role: 'MAINTENANCE_TECHNICIAN',
  },
  {
    slug: 'maintenance-manager',
    title: 'Maintenance manager',
    summary: 'Hand out and check work, plan maintenance and find causes.',
    role: 'MAINTENANCE_MANAGER',
  },
  {
    slug: 'inventory-manager',
    title: 'Inventory manager',
    summary: 'Keep the stock right, buy parts and look after suppliers.',
    role: 'INVENTORY_MANAGER',
  },
  {
    slug: 'factory-manager',
    title: 'Factory manager',
    summary: 'See how the factory is doing, approve purchases and export reports.',
    role: 'FACTORY_MANAGER',
  },
  {
    slug: 'administrator',
    title: 'Administrator',
    summary: 'Set up Workix, add people and see who did what.',
    role: 'SYSTEM_ADMIN',
  },
]

const texts = import.meta.glob<string>('./guides/*.md', { query: '?raw', import: 'default' })

/** Loads the text of a guide, without its heading: the page shows the title itself. */
export async function loadGuide(slug: string): Promise<string> {
  const text = await texts[`./guides/${slug}.md`]()
  return text.replace(/^# .*\n+/, '')
}
