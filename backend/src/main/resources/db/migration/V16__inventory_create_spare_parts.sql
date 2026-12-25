-- Spare parts, stock movements (US-09.1) and parts reserved for and issued to work orders (US-09.2).
--
-- Stock levels live on spare_part and change only together with a stock_movement row, under a row lock on the part.
-- The CHECK constraints are the last line of defence: the database itself rejects negative stock and reserving more
-- than is on hand, whatever the application does.
--
-- Unit costs carry four decimals: small parts cost fractions of a cent, and the moving average would drift if every
-- receipt rounded it to cents. Amounts of money (an order's parts cost) keep NUMERIC(14,2) (section 10.2).

CREATE TABLE spare_part (
    id                 uuid          PRIMARY KEY,
    created_at         timestamptz   NOT NULL,
    updated_at         timestamptz   NOT NULL,
    version            bigint        NOT NULL DEFAULT 0,
    organization_id    uuid          NOT NULL,
    -- Stored in upper case, so "brg-6204" and "BRG-6204" are the same part.
    part_number        varchar(50)   NOT NULL,
    name               varchar(200)  NOT NULL,
    description        varchar(1000),
    category           varchar(100),
    -- For example EA, SET, L, KG, M.
    unit               varchar(20)   NOT NULL,
    storage_location   varchar(100),
    -- The reorder level: the part is low on stock when what is available is at or below it.
    minimum_stock      numeric(12,3) NOT NULL DEFAULT 0,
    reorder_quantity   numeric(12,3),
    active             boolean       NOT NULL DEFAULT true,
    quantity_on_hand   numeric(12,3) NOT NULL DEFAULT 0,
    -- Held for work orders; available = on hand - reserved.
    quantity_reserved  numeric(12,3) NOT NULL DEFAULT 0,
    average_unit_cost  numeric(14,4) NOT NULL DEFAULT 0,
    CONSTRAINT uk_spare_part_organization_part_number UNIQUE (organization_id, part_number),
    CONSTRAINT ck_spare_part_on_hand CHECK (quantity_on_hand >= 0),
    CONSTRAINT ck_spare_part_reserved CHECK (quantity_reserved >= 0 AND quantity_reserved <= quantity_on_hand),
    CONSTRAINT ck_spare_part_minimum_stock CHECK (minimum_stock >= 0),
    CONSTRAINT ck_spare_part_reorder_quantity CHECK (reorder_quantity IS NULL OR reorder_quantity > 0),
    CONSTRAINT ck_spare_part_average_unit_cost CHECK (average_unit_cost >= 0)
);

CREATE INDEX ix_spare_part_organization_name ON spare_part (organization_id, name);
CREATE INDEX ix_spare_part_organization_category ON spare_part (organization_id, category);

-- One line per part on a work order: what the job needs, what is held for it, issued and given back.
CREATE TABLE work_order_part (
    id                 uuid          PRIMARY KEY,
    created_at         timestamptz   NOT NULL,
    updated_at         timestamptz   NOT NULL,
    version            bigint        NOT NULL DEFAULT 0,
    organization_id    uuid          NOT NULL,
    work_order_id      uuid          NOT NULL REFERENCES work_order (id),
    part_id            uuid          NOT NULL REFERENCES spare_part (id),
    quantity_required  numeric(12,3) NOT NULL,
    quantity_reserved  numeric(12,3) NOT NULL DEFAULT 0,
    quantity_issued    numeric(12,3) NOT NULL DEFAULT 0,
    quantity_returned  numeric(12,3) NOT NULL DEFAULT 0,
    -- What the parts still in use cost: issued at the average cost, less what was given back.
    issued_cost        numeric(14,2) NOT NULL DEFAULT 0,
    added_by           uuid          REFERENCES app_user (id),
    CONSTRAINT uk_work_order_part_organization_work_order_part UNIQUE (organization_id, work_order_id, part_id),
    CONSTRAINT ck_work_order_part_quantities CHECK (quantity_required >= 0 AND quantity_reserved >= 0
                                                    AND quantity_issued >= 0 AND quantity_returned >= 0
                                                    AND quantity_returned <= quantity_issued),
    CONSTRAINT ck_work_order_part_issued_cost CHECK (issued_cost >= 0)
);

CREATE INDEX ix_work_order_part_organization_part ON work_order_part (organization_id, part_id);

-- Every change of the quantity on hand, never changed afterwards. quantity is signed: in > 0, out < 0.
CREATE TABLE stock_movement (
    id                 uuid          PRIMARY KEY,
    created_at         timestamptz   NOT NULL,
    organization_id    uuid          NOT NULL,
    part_id            uuid          NOT NULL REFERENCES spare_part (id),
    type               varchar(20)   NOT NULL,
    quantity           numeric(12,3) NOT NULL,
    unit_cost          numeric(14,4) NOT NULL,
    quantity_after     numeric(12,3) NOT NULL,
    average_cost_after numeric(14,4) NOT NULL,
    adjustment_reason  varchar(30),
    -- A delivery note, purchase order or count sheet number.
    reference          varchar(100),
    notes              varchar(500),
    work_order_id      uuid          REFERENCES work_order (id),
    work_order_part_id uuid          REFERENCES work_order_part (id),
    -- Empty when the system recorded it (local demo data).
    performed_by       uuid          REFERENCES app_user (id),
    CONSTRAINT ck_stock_movement_type CHECK (type IN ('RECEIPT', 'ADJUSTMENT', 'ISSUE', 'RETURN')),
    CONSTRAINT ck_stock_movement_direction CHECK (
        (type IN ('RECEIPT', 'RETURN') AND quantity > 0) OR (type = 'ISSUE' AND quantity < 0)
        OR (type = 'ADJUSTMENT' AND quantity <> 0)),
    CONSTRAINT ck_stock_movement_work_order CHECK (
        (type IN ('ISSUE', 'RETURN')) = (work_order_id IS NOT NULL AND work_order_part_id IS NOT NULL)),
    CONSTRAINT ck_stock_movement_adjustment_reason CHECK ((type = 'ADJUSTMENT') = (adjustment_reason IS NOT NULL)),
    CONSTRAINT ck_stock_movement_adjustment_reason_values CHECK (adjustment_reason IN (
        'COUNT_CORRECTION', 'DAMAGED', 'EXPIRED', 'LOST', 'FOUND', 'OTHER')),
    CONSTRAINT ck_stock_movement_quantity_after CHECK (quantity_after >= 0),
    CONSTRAINT ck_stock_movement_costs CHECK (unit_cost >= 0 AND average_cost_after >= 0)
);

CREATE INDEX ix_stock_movement_organization_part ON stock_movement (organization_id, part_id, created_at);
CREATE INDEX ix_stock_movement_organization_work_order
    ON stock_movement (organization_id, work_order_id) WHERE work_order_id IS NOT NULL;
