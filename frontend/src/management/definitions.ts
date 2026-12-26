/** What each measure means, shown behind the info icon next to its name (US-12.2). The wording follows FR-09. */
export const DEFINITION = {
  openWorkOrders: 'Work orders that still have work to do: open, assigned, in progress or on hold.',
  overdue:
    'Preventive work orders whose due date plus the grace period has passed and that are not completed.',
  lowStock:
    'Active parts whose available stock (on hand minus reserved) is at or below their minimum stock.',
  availability:
    'Operating time ÷ (operating time + unplanned downtime) × 100. Operating time is scheduled time minus all downtime. Planned stops do not lower availability.',
  mtbf: 'Mean time between failures: operating time ÷ number of failures. A failure is a breakdown report where the equipment stopped.',
  mttr: 'Mean time to repair: total time of the repairs ÷ number of repairs. A repair is an ended unplanned downtime linked to a breakdown report.',
  compliance:
    'Preventive work orders completed by their due date ÷ preventive work orders due in the period × 100.',
  downtimeCost:
    'Estimate: unplanned downtime hours × cost per hour of the equipment, otherwise its department, otherwise the organization.',
  maintenanceCost:
    'Work completed in the period: parts issued at their average cost + labor hours × labor rate.',
  trend:
    'Hours all equipment together was down. Downtime is cut off at the edges of the period, and downtime that is still open counts up to now.',
} as const

/** Added where operating time counts, when the organization takes it from hour meters (US-12.5). */
export const METER_BASED =
  'Operating time is the hour-meter difference for equipment whose readings cover the period, and scheduled time minus downtime for the rest.'
