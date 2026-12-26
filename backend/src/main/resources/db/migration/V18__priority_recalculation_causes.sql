-- US-07.1, sub-task 07.1.4: priorities are recalculated when equipment stops or restarts, when its criticality
-- changes, and daily as due dates come close or pass. Each recalculation is stored with why it happened.
ALTER TABLE priority_assessment DROP CONSTRAINT ck_priority_assessment_cause;
ALTER TABLE priority_assessment ADD CONSTRAINT ck_priority_assessment_cause CHECK (cause IN (
    'WORK_ORDER_CREATED', 'ASSESSMENT_CORRECTED', 'EQUIPMENT_STATUS_CHANGED', 'CRITICALITY_CHANGED',
    'DUE_DATE_APPROACHED'));
