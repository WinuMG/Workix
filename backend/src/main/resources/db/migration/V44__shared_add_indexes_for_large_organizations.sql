-- US-15.2: keeps Workix fast with 5,000 machines and 200,000 work orders (NFR-04).

-- Hibernate reads the lists of an entity, such as the tasks of a work order, by the id of that entity alone. The indexes
-- that start with organization_id cannot help there, so every work order that was opened read a whole table. The id is
-- unique in the whole system, and its entity was already found within the organization.
CREATE INDEX ix_work_order_task_work_order ON work_order_task (work_order_id);
CREATE INDEX ix_work_order_assignment_work_order ON work_order_assignment (work_order_id);
CREATE INDEX ix_work_order_status_history_work_order ON work_order_status_history (work_order_id);
CREATE INDEX ix_work_order_labor_work_order ON work_order_labor (work_order_id);
CREATE INDEX ix_work_order_note_work_order ON work_order_note (work_order_id);
CREATE INDEX ix_maintenance_schedule_task_schedule ON maintenance_schedule_task (schedule_id);
CREATE INDEX ix_investigation_failure_investigation ON investigation_failure (investigation_id);
CREATE INDEX ix_investigation_why_investigation ON investigation_why (investigation_id);
CREATE INDEX ix_investigation_finding_investigation ON investigation_finding (investigation_id);
CREATE INDEX ix_purchase_request_line_purchase_request ON purchase_request_line (purchase_request_id);
CREATE INDEX ix_recommendation_action_recommendation ON recommendation_action (recommendation_id);

-- The list of work orders is also sorted by id, so that pages never overlap. With the id in the index PostgreSQL reads
-- the rows in the right order instead of sorting them.
DROP INDEX ix_work_order_organization_queue;
CREATE INDEX ix_work_order_organization_queue
    ON work_order (organization_id, priority_rank DESC, priority_score_rank DESC, due_date, created_at, id);

-- Everything the cost of a period needs from its orders is in the index, so the orders themselves are not read.
DROP INDEX ix_work_order_organization_completed_at;
CREATE INDEX ix_work_order_organization_completed_at
    ON work_order (organization_id, completed_at) INCLUDE (id, equipment_id) WHERE completed_at IS NOT NULL;

-- The search looks for text anywhere in a title. An ordinary index only helps with the beginning, one of all groups of
-- three letters with everything. btree_gin lets the organization stand in front as in every other index.
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS btree_gin;
CREATE INDEX ix_work_order_organization_title ON work_order USING gin (organization_id, lower(title) gin_trgm_ops);
