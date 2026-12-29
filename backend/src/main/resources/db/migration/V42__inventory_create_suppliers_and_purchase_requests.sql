-- Suppliers (US-09.3) and purchase requests with their lines (US-09.4, FR-08).

CREATE TABLE supplier (
    id              uuid         PRIMARY KEY,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0,
    organization_id uuid         NOT NULL,
    name            varchar(200) NOT NULL,
    contact_name    varchar(200),
    email           varchar(254),
    phone           varchar(50),
    address         varchar(500),
    notes           varchar(1000),
    -- Suppliers are deactivated, never deleted: old orders keep naming them.
    active          boolean      NOT NULL DEFAULT true
);

-- "Bearings Ltd" and "BEARINGS LTD" are the same supplier.
CREATE UNIQUE INDEX uk_supplier_organization_name ON supplier (organization_id, lower(name));

ALTER TABLE spare_part
    -- How much the store holds at most; the suggested order fills it up to here (FR-08). Empty when not set.
    ADD COLUMN maximum_stock         numeric(12,3),
    ADD COLUMN preferred_supplier_id uuid REFERENCES supplier (id),
    ADD CONSTRAINT ck_spare_part_maximum_stock
        CHECK (maximum_stock IS NULL OR (maximum_stock > 0 AND maximum_stock >= minimum_stock));

CREATE INDEX ix_spare_part_organization_supplier
    ON spare_part (organization_id, preferred_supplier_id) WHERE preferred_supplier_id IS NOT NULL;

CREATE TABLE purchase_request (
    id               uuid          PRIMARY KEY,
    created_at       timestamptz   NOT NULL,
    updated_at       timestamptz   NOT NULL,
    version          bigint        NOT NULL DEFAULT 0,
    organization_id  uuid          NOT NULL,
    -- Counted per organization, shown as PR-000042.
    number           bigint        NOT NULL,
    status           varchar(30)   NOT NULL,
    origin           varchar(20)   NOT NULL,
    -- Can stay open until it is ordered.
    supplier_id      uuid          REFERENCES supplier (id),
    reason           varchar(1000),
    needed_by        date,
    requested_by     uuid          NOT NULL REFERENCES app_user (id),
    submitted_by     uuid          REFERENCES app_user (id),
    submitted_at     timestamptz,
    decided_by       uuid          REFERENCES app_user (id),
    decided_at       timestamptz,
    decision_note    varchar(500),
    ordered_by       uuid          REFERENCES app_user (id),
    ordered_at       timestamptz,
    -- The supplier's or our own order number.
    order_reference  varchar(100),
    expected_on      date,
    last_received_at timestamptz,
    -- Closed or cancelled.
    ended_by         uuid          REFERENCES app_user (id),
    ended_at         timestamptz,
    end_note         varchar(500),
    CONSTRAINT uk_purchase_request_organization_number UNIQUE (organization_id, number),
    CONSTRAINT ck_purchase_request_status CHECK (status IN (
        'DRAFT', 'SUBMITTED', 'APPROVED', 'REJECTED', 'ORDERED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CLOSED',
        'CANCELLED')),
    CONSTRAINT ck_purchase_request_origin CHECK (origin IN ('MANUAL', 'RECOMMENDATION')),
    CONSTRAINT ck_purchase_request_submitted CHECK (status IN ('DRAFT', 'CANCELLED') OR submitted_at IS NOT NULL),
    CONSTRAINT ck_purchase_request_decided CHECK (
        (decided_at IS NULL) = (decided_by IS NULL)
        AND (status IN ('DRAFT', 'SUBMITTED', 'CANCELLED') OR decided_at IS NOT NULL)),
    CONSTRAINT ck_purchase_request_submitter CHECK ((submitted_at IS NULL) = (submitted_by IS NULL)),
    -- Nobody approves or rejects what they requested or handed in.
    CONSTRAINT ck_purchase_request_decided_by_other CHECK (decided_by <> requested_by AND decided_by <> submitted_by),
    CONSTRAINT ck_purchase_request_ordered CHECK (
        (ordered_at IS NULL) = (ordered_by IS NULL)
        AND (ordered_at IS NOT NULL) = (status IN ('ORDERED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CLOSED'))
        AND (ordered_at IS NULL OR supplier_id IS NOT NULL)),
    CONSTRAINT ck_purchase_request_ended CHECK (
        (ended_at IS NULL) = (ended_by IS NULL)
        AND (ended_at IS NOT NULL) = (status IN ('CLOSED', 'CANCELLED')))
);

CREATE INDEX ix_purchase_request_organization_status ON purchase_request (organization_id, status, number DESC);
CREATE INDEX ix_purchase_request_organization_supplier
    ON purchase_request (organization_id, supplier_id) WHERE supplier_id IS NOT NULL;

CREATE TABLE purchase_request_line (
    id                  uuid          PRIMARY KEY,
    created_at          timestamptz   NOT NULL,
    updated_at          timestamptz   NOT NULL,
    version             bigint        NOT NULL DEFAULT 0,
    organization_id     uuid          NOT NULL,
    purchase_request_id uuid          NOT NULL REFERENCES purchase_request (id),
    part_id             uuid          NOT NULL REFERENCES spare_part (id),
    position            integer       NOT NULL,
    quantity            numeric(12,3) NOT NULL,
    -- What one is expected to cost; what it did cost is on its receipts.
    estimated_unit_cost numeric(14,4) NOT NULL,
    quantity_received   numeric(12,3) NOT NULL DEFAULT 0,
    CONSTRAINT uk_purchase_request_line_organization_part UNIQUE (organization_id, purchase_request_id, part_id),
    CONSTRAINT ck_purchase_request_line_quantity CHECK (quantity > 0),
    CONSTRAINT ck_purchase_request_line_cost CHECK (estimated_unit_cost >= 0),
    CONSTRAINT ck_purchase_request_line_received CHECK (quantity_received >= 0 AND quantity_received <= quantity)
);

CREATE INDEX ix_purchase_request_line_organization_part ON purchase_request_line (organization_id, part_id);

-- Goods received for a request are ordinary receipts that know what they were ordered with.
ALTER TABLE stock_movement
    ADD COLUMN purchase_request_id      uuid REFERENCES purchase_request (id),
    ADD COLUMN purchase_request_line_id uuid REFERENCES purchase_request_line (id),
    ADD CONSTRAINT ck_stock_movement_purchase_request CHECK (
        (purchase_request_id IS NULL) = (purchase_request_line_id IS NULL)
        AND (purchase_request_id IS NULL OR type = 'RECEIPT'));

CREATE INDEX ix_stock_movement_organization_purchase_request
    ON stock_movement (organization_id, purchase_request_id) WHERE purchase_request_id IS NOT NULL;
