-- "Your report is ready" (US-12.4): a new type of notification, which opens the list of report files.

ALTER TABLE notification DROP CONSTRAINT ck_notification_type;
ALTER TABLE notification ADD CONSTRAINT ck_notification_type CHECK (type IN (
    'BREAKDOWN_REPORTED', 'WORK_ORDER_ASSIGNED', 'CRITICAL_WORK_ORDER', 'MAINTENANCE_OVERDUE', 'LOW_STOCK',
    'REPORT_EXPORT'));

ALTER TABLE notification DROP CONSTRAINT ck_notification_target_type;
ALTER TABLE notification ADD CONSTRAINT ck_notification_target_type CHECK (target_type IN (
    'WORK_ORDER', 'SPARE_PART', 'REPORT_EXPORT'));

ALTER TABLE notification_preference DROP CONSTRAINT ck_notification_preference_type;
ALTER TABLE notification_preference ADD CONSTRAINT ck_notification_preference_type CHECK (type IN (
    'BREAKDOWN_REPORTED', 'WORK_ORDER_ASSIGNED', 'CRITICAL_WORK_ORDER', 'MAINTENANCE_OVERDUE', 'LOW_STOCK',
    'REPORT_EXPORT'));
