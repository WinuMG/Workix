-- In-app notifications (US-11.1, FR-11): one row per event and recipient, written after the event's transaction
-- committed. An event can be delivered more than once (event registry), so a recipient gets each event at most once.
CREATE TABLE notification (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    recipient_id    uuid         NOT NULL REFERENCES app_user (id),
    type            varchar(40)  NOT NULL,
    -- About a Critical item: delivered even when the recipient turned the type off.
    critical        boolean      NOT NULL,
    title           varchar(300) NOT NULL,
    message         varchar(600) NOT NULL,
    -- What the notification opens. No foreign key: the records belong to other modules.
    target_type     varchar(20)  NOT NULL,
    target_id       uuid         NOT NULL,
    -- The module event, or for overdue maintenance an id derived from the work order and its due date.
    source_event_id uuid         NOT NULL,
    read_at         timestamptz,
    CONSTRAINT uk_notification_source UNIQUE (organization_id, source_event_id, type, recipient_id),
    CONSTRAINT ck_notification_type CHECK (type IN (
        'BREAKDOWN_REPORTED', 'WORK_ORDER_ASSIGNED', 'CRITICAL_WORK_ORDER', 'MAINTENANCE_OVERDUE', 'LOW_STOCK')),
    CONSTRAINT ck_notification_target_type CHECK (target_type IN ('WORK_ORDER', 'SPARE_PART'))
);

-- A user's list, newest first.
CREATE INDEX ix_notification_organization_recipient
    ON notification (organization_id, recipient_id, created_at DESC, id DESC);
-- The unread count, which every open page asks for every 30 seconds.
CREATE INDEX ix_notification_organization_unread
    ON notification (organization_id, recipient_id) WHERE read_at IS NULL;

-- Which types a user wants. No row means the default: on.
CREATE TABLE notification_preference (
    id              uuid        PRIMARY KEY,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    version         bigint      NOT NULL DEFAULT 0,
    organization_id uuid        NOT NULL,
    user_id         uuid        NOT NULL REFERENCES app_user (id),
    type            varchar(40) NOT NULL,
    in_app_enabled  boolean     NOT NULL,
    CONSTRAINT uk_notification_preference_user_type UNIQUE (organization_id, user_id, type),
    CONSTRAINT ck_notification_preference_type CHECK (type IN (
        'BREAKDOWN_REPORTED', 'WORK_ORDER_ASSIGNED', 'CRITICAL_WORK_ORDER', 'MAINTENANCE_OVERDUE', 'LOW_STOCK'))
);
