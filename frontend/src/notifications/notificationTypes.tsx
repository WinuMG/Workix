import {
  AlertOutlined,
  AuditOutlined,
  BulbOutlined,
  CalendarOutlined,
  ClockCircleOutlined,
  DownloadOutlined,
  FileSearchOutlined,
  FireOutlined,
  InboxOutlined,
  ShoppingCartOutlined,
  ToolOutlined,
  WarningOutlined,
} from '../admin/ui/icons'
import type { ReactNode } from 'react'
import type { Tone } from '../admin/ui/tones'
import type { NotificationType } from './notificationsApi'

interface TypeInfo {
  label: string
  hint: string
  icon: ReactNode
  tone: Tone
  /** Only about Critical items, so it cannot be turned off in the app (FR-11). */
  alwaysInApp?: boolean
  /** When the email is not simply the same message. */
  emailHint?: string
}

export const TYPE: Record<NotificationType, TypeInfo> = {
  BREAKDOWN_REPORTED: {
    label: 'Breakdowns',
    hint: 'Someone reported a breakdown.',
    icon: <WarningOutlined />,
    tone: 'serious',
  },
  CRITICAL_BREAKDOWN: {
    label: 'Critical breakdowns',
    hint: 'A breakdown turned out to be Critical.',
    icon: <FireOutlined />,
    tone: 'critical',
    alwaysInApp: true,
  },
  WORK_ORDER_ASSIGNED: {
    label: 'My assignments',
    hint: 'A work order was assigned to you.',
    icon: <ToolOutlined />,
    tone: 'accent',
  },
  CRITICAL_WORK_ORDER: {
    label: 'Critical work orders',
    hint: 'A work order got Critical priority.',
    icon: <AlertOutlined />,
    tone: 'critical',
    alwaysInApp: true,
  },
  PREVENTIVE_ORDER_CREATED: {
    label: 'New preventive work orders',
    hint: 'A maintenance schedule created a work order.',
    icon: <CalendarOutlined />,
    tone: 'accent',
  },
  MAINTENANCE_OVERDUE: {
    label: 'Overdue maintenance',
    hint: 'Preventive maintenance was not done in time.',
    icon: <ClockCircleOutlined />,
    tone: 'warning',
    emailHint: 'By email once a day, all in one list.',
  },
  INVESTIGATION_ASSIGNED: {
    label: 'My investigations',
    hint: 'A failure investigation was assigned to you.',
    icon: <FileSearchOutlined />,
    tone: 'accent',
  },
  RECOMMENDATION_CREATED: {
    label: 'New recommendations',
    hint: 'A recommendation waits for your decision.',
    icon: <BulbOutlined />,
    tone: 'warning',
  },
  LOW_STOCK: {
    label: 'Low stock',
    hint: 'A part fell to its minimum stock.',
    icon: <InboxOutlined />,
    tone: 'warning',
    emailHint: 'By email only about critical spares.',
  },
  PURCHASE_REQUEST_SUBMITTED: {
    label: 'Purchases to approve',
    hint: 'A purchase request waits for your approval.',
    icon: <AuditOutlined />,
    tone: 'warning',
  },
  PURCHASE_REQUEST_DECIDED: {
    label: 'My purchase requests',
    hint: 'A purchase request of yours was approved or rejected.',
    icon: <ShoppingCartOutlined />,
    tone: 'accent',
  },
  REPORT_EXPORT: {
    label: 'Report files',
    hint: 'A report you asked for is ready.',
    icon: <DownloadOutlined />,
    tone: 'accent',
  },
}

/** The order of the preferences page. */
export const GROUPS: { title: string; types: NotificationType[] }[] = [
  {
    title: 'Breakdowns and work orders',
    types: [
      'BREAKDOWN_REPORTED',
      'CRITICAL_BREAKDOWN',
      'CRITICAL_WORK_ORDER',
      'WORK_ORDER_ASSIGNED',
    ],
  },
  { title: 'Preventive maintenance', types: ['PREVENTIVE_ORDER_CREATED', 'MAINTENANCE_OVERDUE'] },
  {
    title: 'Investigations and recommendations',
    types: ['INVESTIGATION_ASSIGNED', 'RECOMMENDATION_CREATED'],
  },
  {
    title: 'Spare parts and purchasing',
    types: ['LOW_STOCK', 'PURCHASE_REQUEST_SUBMITTED', 'PURCHASE_REQUEST_DECIDED'],
  },
  { title: 'Reports', types: ['REPORT_EXPORT'] },
]
