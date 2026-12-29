-- Email next to the in-app notifications (US-11.2) and the daily digest of overdue maintenance (US-11.3).

ALTER TABLE notification DROP CONSTRAINT ck_notification_type;
ALTER TABLE notification ADD CONSTRAINT ck_notification_type CHECK (type IN (
    'BREAKDOWN_REPORTED', 'CRITICAL_BREAKDOWN', 'WORK_ORDER_ASSIGNED', 'CRITICAL_WORK_ORDER',
    'PREVENTIVE_ORDER_CREATED', 'MAINTENANCE_OVERDUE', 'INVESTIGATION_ASSIGNED', 'RECOMMENDATION_CREATED',
    'LOW_STOCK', 'PURCHASE_REQUEST_SUBMITTED', 'PURCHASE_REQUEST_DECIDED', 'REPORT_EXPORT'));

ALTER TABLE notification DROP CONSTRAINT ck_notification_target_type;
ALTER TABLE notification ADD CONSTRAINT ck_notification_target_type CHECK (target_type IN (
    'WORK_ORDER', 'FAILURE_REPORT', 'INVESTIGATION', 'RECOMMENDATION', 'SPARE_PART', 'PURCHASE_REQUEST',
    'REPORT_EXPORT'));

ALTER TABLE notification_preference DROP CONSTRAINT ck_notification_preference_type;
ALTER TABLE notification_preference ADD CONSTRAINT ck_notification_preference_type CHECK (type IN (
    'BREAKDOWN_REPORTED', 'CRITICAL_BREAKDOWN', 'WORK_ORDER_ASSIGNED', 'CRITICAL_WORK_ORDER',
    'PREVENTIVE_ORDER_CREATED', 'MAINTENANCE_OVERDUE', 'INVESTIGATION_ASSIGNED', 'RECOMMENDATION_CREATED',
    'LOW_STOCK', 'PURCHASE_REQUEST_SUBMITTED', 'PURCHASE_REQUEST_DECIDED', 'REPORT_EXPORT'));

-- Empty: the user never chose, so the type's default counts.
ALTER TABLE notification_preference ADD COLUMN email_enabled boolean;

-- Emails to send. A row is written in the same transaction as the in-app notification and sent by a job, so a slow or
-- broken mail server never holds up anybody's work.
CREATE TABLE notification_email (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    -- The address is looked up when the email is sent, so a changed address or a deactivated user counts.
    recipient_id    uuid         NOT NULL REFERENCES app_user (id),
    type            varchar(40)  NOT NULL,
    -- As in notification, and for the digest an id derived from the day.
    source_event_id uuid         NOT NULL,
    subject         varchar(300) NOT NULL,
    text_body       text         NOT NULL,
    html_body       text         NOT NULL,
    status          varchar(10)  NOT NULL,
    attempts        integer      NOT NULL DEFAULT 0,
    -- When to try (again); empty once it is sent, failed for good or skipped.
    next_attempt_at timestamptz,
    sent_at         timestamptz,
    last_error      varchar(500),
    CONSTRAINT uk_notification_email_source UNIQUE (organization_id, source_event_id, type, recipient_id),
    CONSTRAINT ck_notification_email_status CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_notification_email_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_notification_email_next_attempt CHECK ((status = 'PENDING') = (next_attempt_at IS NOT NULL)),
    CONSTRAINT ck_notification_email_sent CHECK ((status = 'SENT') = (sent_at IS NOT NULL))
);

-- What is due, asked every few seconds.
CREATE INDEX ix_notification_email_organization_due
    ON notification_email (organization_id, next_attempt_at) WHERE status = 'PENDING';
-- For deleting old ones.
CREATE INDEX ix_notification_email_organization_created
    ON notification_email (organization_id, created_at);
