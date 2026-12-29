// The speed test of NFR-04: with 5,000 machines and 200,000 work orders, 95 of 100 list and detail requests take less
// than 500 ms and a dashboard is there in less than 2 seconds, while 20 people work at the same time.
//
// The limits apply to every request on its own: a slow one cannot hide behind many fast ones. How to run it: README.md.
import { check, sleep } from 'k6'
import http from 'k6/http'
import { Trend } from 'k6/metrics'

const BASE = `${__ENV.API_URL || 'http://localhost:8080'}/api/v1`
// The password of the demo users in local development; see the README of the project.
const PASSWORD = __ENV.PASSWORD || 'Workix-Demo-2026'
const DOMAIN = __ENV.EMAIL_DOMAIN || 'workix.local'
const PEOPLE = Number(__ENV.PEOPLE || 20)
const DURATION = __ENV.DURATION || '3m'

const UNFINISHED = 'status=OPEN&status=ASSIGNED&status=IN_PROGRESS&status=ON_HOLD&status=COMPLETED'
const day = (offset) => new Date(Date.now() + offset * 86400000).toISOString().slice(0, 10)
const time = (offset) => new Date(Date.now() + offset * 86400000).toISOString()

// What the screens ask for, with the filters people use and the pages far back that databases find hard.
const LISTS = {
  maintenance: {
    'work orders': '/work-orders?page=0&size=20',
    'work orders - unfinished': `/work-orders?${UNFINISHED}&page=0&size=20`,
    'work orders - search': '/work-orders?q=Repair machine 12&page=0&size=20',
    'work orders - search by number': '/work-orders?q=WO-150000&page=0&size=20',
    'work orders - search without a result': '/work-orders?q=xyzxyz&page=0&size=20',
    'work orders - last page': '/work-orders?page=9999&size=20',
    'work orders - newest first': '/work-orders?sort=createdAt,desc&page=0&size=20',
    'work orders - overdue': `/work-orders?${UNFINISHED}&dueTo=${day(-1)}&page=0&size=20`,
    'work orders of a machine': '/work-orders?equipmentId={equipment}&page=0&size=20',
    'work orders of a technician': '/work-orders?technicianId={technician}&page=0&size=20',
    equipment: '/equipment?page=0&size=20',
    'equipment - search': '/equipment?q=pump&page=0&size=20',
    'equipment - critical': '/equipment?criticality=CRITICAL&status=RUNNING&page=0&size=20',
    'equipment history': '/equipment/{equipment}/history?page=0&size=20',
    'meter readings': '/equipment/{equipment}/meter-readings?page=0&size=20',
    failures: '/failures?page=0&size=20',
    'failures - by category': '/failures?category=ELECTRICAL&status=CLOSED&page=0&size=20',
    downtime: '/downtime?page=0&size=20',
    'downtime - one month': `/downtime?from=${time(-60)}&to=${time(-30)}&page=0&size=20`,
    'maintenance plans': '/maintenance-schedules?page=0&size=20',
    'maintenance due': '/maintenance-schedules/due?days=30&page=0&size=20',
    recommendations: '/recommendations?page=0&size=20',
    investigations: '/investigations?page=0&size=20',
    notifications: '/notifications?page=0&size=20',
    technicians: '/work-orders/technicians',
    locations: '/locations/tree',
  },
  inventory: {
    parts: '/parts?page=0&size=20',
    'parts - search': '/parts?q=part 12&page=0&size=20',
    'parts - low stock': '/parts?lowStock=true&page=0&size=20',
    'part movements': '/parts/{part}/movements?page=0&size=20',
    'purchase requests': '/purchase-requests?page=0&size=20',
    'purchase suggestions': '/purchase-requests/suggestions',
  },
  admin: {
    'audit log': '/audit-log?page=0&size=20',
    'audit log - status changes': '/audit-log?action=STATUS_CHANGED&entityType=WORK_ORDER&page=0&size=20',
    'audit log - last page': '/audit-log?page=30000&size=20',
    employees: '/employees?page=0&size=20',
    users: '/users?page=0&size=20',
  },
}

const DETAILS = {
  maintenance: {
    'work order': '/work-orders/{workOrder}',
    'work order priority': '/work-orders/{workOrder}/priority',
    'work order parts': '/work-order-parts?workOrderId={workOrder}&page=0&size=100',
    'work order cost': '/analytics/maintenance-cost/work-orders/{workOrder}',
    machine: '/equipment/{equipment}',
    failure: '/failures/{failure}',
  },
  inventory: { part: '/parts/{part}' },
}

// All requests of one page together: that is what a person waits for.
const HOME = [
  `/work-orders?${UNFINISHED}&page=0&size=1`,
  `/work-orders?${UNFINISHED}&priority=CRITICAL&priority=HIGH&page=0&size=1`,
  `/work-orders?${UNFINISHED}&dueTo=${day(-1)}&page=0&size=1`,
  '/work-orders?status=IN_PROGRESS&page=0&size=1',
  `/work-orders?${UNFINISHED}&page=0&size=5`,
  '/equipment/summary',
  '/investigations/summary',
  '/recommendations/summary',
  '/notifications/unread-count',
]
const DASHBOARDS = {
  maintenance: {
    'start page': HOME,
  },
  management: {
    'management - 30 days': [`/analytics/dashboard?from=${day(-30)}`],
    'management - 1 year': [`/analytics/dashboard?from=${day(-365)}`],
    'downtime - 1 year': [`/analytics/downtime?from=${day(-365)}`],
    'repair times - 1 year': [`/analytics/mttr?from=${day(-365)}`],
    'time between failures - 1 year': [`/analytics/mtbf?from=${day(-365)}`],
    'availability - 1 year': [`/analytics/availability?from=${day(-365)}`],
    'maintenance cost - 1 year': [`/analytics/maintenance-cost?from=${day(-365)}`],
  },
}

const dashboardTime = new Trend('dashboard_duration', true)

function names(kind) {
  return Object.values(kind).flatMap((requests) => Object.keys(requests))
}

export const options = {
  scenarios: {
    people: { executor: 'constant-vus', vus: PEOPLE, duration: DURATION },
  },
  thresholds: Object.fromEntries([
    ['checks', ['rate==1']],
    ...[...names(LISTS), ...names(DETAILS)].map((name) => [`http_req_duration{name:${name}}`, ['p(95)<500']]),
    ...names(DASHBOARDS).map((name) => [`dashboard_duration{name:${name}}`, ['p(95)<2000']]),
  ]),
  summaryTrendStats: ['count', 'med', 'p(95)', 'max'],
}

export function setup() {
  const tokens = {
    maintenance: login('maintenance.manager'),
    inventory: login('inventory.manager'),
    admin: login('admin'),
    management: login('factory.manager'),
  }
  // Records from all over the three years, not only the newest.
  const ids = (role, path, pages) =>
    pages.flatMap((page) => read(tokens[role], `${path}&page=${page}&size=50`).json('content').map((item) => item.id))
  return {
    tokens,
    ids: {
      workOrder: ids('maintenance', '/work-orders?sort=createdAt,asc', [0, 500, 2000, 3500, 3990]),
      equipment: ids('maintenance', '/equipment?sort=assetCode,asc', [0, 5, 30, 90]),
      failure: ids('maintenance', '/failures?sort=failedAt,asc', [0, 300, 1000]),
      part: ids('inventory', '/parts?sort=partNumber,asc', [0, 10, 30]),
      technician: read(tokens.maintenance, '/work-orders/technicians').json().map((technician) => technician.id),
    },
  }
}

export default function (data) {
  const kind = Math.random()
  if (kind < 0.55) {
    ask(data, LISTS, 'list')
  } else if (kind < 0.85) {
    ask(data, DETAILS, 'detail')
  } else {
    openDashboard(data)
  }
  // The time a person looks at the page.
  sleep(0.5 + Math.random())
}

function ask(data, requests, kind) {
  const [role, name, path] = pickRequest(requests)
  const address = path.replace(/\{(\w+)\}/g, (_, record) => pick(data.ids[record]))
  const response = read(data.tokens[role], address, { name, kind })
  check(response, { 'answered with 200': (r) => r.status === 200 })
}

function openDashboard(data) {
  const [role, name, paths] = pickRequest(DASHBOARDS)
  const start = Date.now()
  const responses = http.batch(
    paths.map((path) => ['GET', encodeURI(BASE + path), null, parameters(data.tokens[role], { name, kind: 'dashboard' })]),
  )
  dashboardTime.add(Date.now() - start, { name })
  check(responses, { 'answered with 200': (all) => all.every((r) => r.status === 200) })
}

function login(person) {
  const response = http.post(`${BASE}/auth/login`, JSON.stringify({ email: `${person}@${DOMAIN}`, password: PASSWORD }), {
    headers: { 'Content-Type': 'application/json' },
  })
  if (response.status !== 200) {
    throw new Error(`${person} cannot log in: ${response.status}`)
  }
  return response.json('accessToken')
}

function read(token, path, tags = { name: 'preparation' }) {
  return http.get(encodeURI(BASE + path), parameters(token, tags))
}

function parameters(token, tags) {
  return { headers: { Authorization: `Bearer ${token}` }, tags }
}

/** One of the requests, with the role that may make it. */
function pickRequest(requests) {
  return pick(
    Object.entries(requests).flatMap(([role, list]) => Object.entries(list).map((entry) => [role, ...entry])),
  )
}

function pick(list) {
  return list[Math.floor(Math.random() * list.length)]
}
