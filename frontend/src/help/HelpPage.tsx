import { Flex, Typography } from 'antd'
import { Link } from 'react-router'
import { IconChip } from '../admin/ui/IconChip'
import { PageHeader } from '../admin/ui/PageHeader'
import {
  ArrowRightOutlined,
  BulbOutlined,
  QuestionCircleOutlined,
  UserOutlined,
} from '../admin/ui/icons'
import { useAuth } from '../auth/useAuth'
import { GUIDES, type Guide } from './guides'
import './help.css'

/** The user guides: the first steps and the reader's own job at the top, every other job below. */
export function HelpPage() {
  const { user } = useAuth()
  const isMine = (guide: Guide) => !guide.role || (user?.roles.includes(guide.role) ?? false)

  return (
    <Flex vertical gap={24}>
      <PageHeader
        icon={<QuestionCircleOutlined />}
        title="Help"
        description="Short guides that show what to do, step by step. Start with your own job."
      />
      <GuideGroup title="For you" guides={GUIDES.filter(isMine)} mine />
      <GuideGroup title="Other jobs" guides={GUIDES.filter((guide) => !isMine(guide))} />
    </Flex>
  )
}

function GuideGroup({
  title,
  guides,
  mine = false,
}: {
  title: string
  guides: Guide[]
  mine?: boolean
}) {
  if (guides.length === 0) {
    return null
  }
  return (
    <section aria-label={title}>
      <Typography.Title level={2} style={{ fontSize: 18, marginTop: 0 }}>
        {title}
      </Typography.Title>
      <ul className="workix-guides">
        {guides.map((guide) => (
          <li key={guide.slug}>
            <Link to={`/help/${guide.slug}`} className="workix-guide-card">
              <IconChip
                icon={guide.role ? <UserOutlined /> : <BulbOutlined />}
                tone={mine ? 'accent' : 'neutral'}
                size={40}
              />
              <span className="workix-guide-card-text">
                <strong>{guide.title}</strong>
                <span>{guide.summary}</span>
              </span>
              <ArrowRightOutlined />
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )
}
