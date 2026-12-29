import { useQuery } from '@tanstack/react-query'
import { Button, Card, Flex, Result, Skeleton } from 'antd'
import { Markdown } from 'markdown-to-jsx/react'
import { Link, useParams } from 'react-router'
import { PageHeader } from '../admin/ui/PageHeader'
import { ButtonLink } from '../admin/ui/ButtonLink'
import { ArrowLeftOutlined, QuestionCircleOutlined } from '../admin/ui/icons'
import { NotFoundPage } from '../pages/NotFoundPage'
import { GUIDES, loadGuide, type Guide } from './guides'
import './help.css'

/** One user guide, with links to its sections on the side. */
export function GuidePage() {
  const { slug } = useParams()
  const guide = GUIDES.find((candidate) => candidate.slug === slug)
  return guide ? <GuideText guide={guide} /> : <NotFoundPage />
}

function GuideText({ guide }: { guide: Guide }) {
  const { data, isError, refetch } = useQuery({
    queryKey: ['guide', guide.slug],
    queryFn: () => loadGuide(guide.slug),
    staleTime: Infinity,
    meta: { silent: true },
  })

  return (
    <Flex vertical gap={16}>
      <PageHeader
        icon={<QuestionCircleOutlined />}
        title={guide.title}
        description={guide.summary}
        actions={
          <ButtonLink to="/help" icon={<ArrowLeftOutlined />}>
            All guides
          </ButtonLink>
        }
      />
      {isError ? (
        <Result
          status="warning"
          title="The guide could not be loaded"
          extra={<Button onClick={() => refetch()}>Try again</Button>}
        />
      ) : data === undefined ? (
        <Card>
          <Skeleton active paragraph={{ rows: 8 }} />
        </Card>
      ) : (
        <div className="workix-guide-page">
          <nav aria-label="On this page" className="workix-guide-contents">
            <strong>On this page</strong>
            <ul>
              {sections(data).map((title) => (
                <li key={title}>
                  <Link to={`#${anchor(title)}`} onClick={() => goTo(anchor(title))}>
                    {title}
                  </Link>
                </li>
              ))}
            </ul>
          </nav>
          <Card>
            <article className="workix-guide">
              <Markdown
                options={{
                  disableParsingRawHTML: true,
                  slugify: anchor,
                  wrapper: 'div',
                  overrides: { table: GuideTable },
                }}
              >
                {data}
              </Markdown>
            </article>
          </Card>
        </div>
      )}
    </Flex>
  )
}

/** A table that is wider than a phone scrolls on its own, also with the keyboard. */
function GuideTable(props: React.ComponentProps<'table'>) {
  return (
    <div className="workix-guide-table" tabIndex={0} role="group" aria-label="Table">
      <table {...props} />
    </div>
  )
}

function sections(text: string): string[] {
  return [...text.matchAll(/^## (.+)$/gm)].map((match) => match[1])
}

function anchor(title: string): string {
  return title
    .toLowerCase()
    .replaceAll(/[^a-z0-9]+/g, '-')
    .replaceAll(/^-|-$/g, '')
}

function goTo(id: string): void {
  const heading = document.getElementById(id)
  if (heading) {
    heading.tabIndex = -1
    heading.scrollIntoView({ block: 'start' })
    heading.focus({ preventScroll: true })
  }
}
