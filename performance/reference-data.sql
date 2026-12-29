-- The reference data set of the speed requirement (NFR-04): one organization with 5,000 machines and 200,000 work
-- orders over three years, with everything that belongs to them. For local databases only; see README.md.
--
-- It fills the organization of the user in :owner, which must already exist. Everything is saved at the end or not at
-- all. The same random numbers are used every time, so results can be compared.
\set ON_ERROR_STOP on
\timing off
begin;

set local synchronous_commit = off;
set local work_mem = '128MB';
select setseed(0.42);

create temporary table seed on commit drop as
select u.organization_id as org, u.id as owner, timestamptz 'today' as today,
       (select coalesce(max(number), 0) from work_order where organization_id = u.organization_id) as orders,
       (select coalesce(max(number), 0) from failure_report where organization_id = u.organization_id) as failures
from app_user u where u.email = lower(:'owner');

do $$
begin
    if not exists (select from seed) then
        raise exception 'There is no user with this email. Start the backend with the local profile first.';
    end if;
    if (select count(*) from equipment where organization_id = (select org from seed)) > 1000 then
        raise exception 'This organization already has the reference data.';
    end if;
end $$;

-- People: 60 technicians in 6 teams. Nobody can log in as them: the password hash matches no password.
create temporary table seed_technician on commit drop as
select n, gen_random_uuid() as id from generate_series(1, 60) n;

insert into app_user (id, created_at, updated_at, organization_id, email, password_hash, full_name)
select t.id, today - interval '3 years', today, org, 'technician-' || n || '@' || org || '.invalid',
       '$2a$10$' || repeat('x', 53), 'Technician ' || lpad(n::text, 2, '0')
from seed_technician t, seed;

insert into user_role (user_id, role_id)
select t.id, r.id from seed_technician t, seed, role r
where r.organization_id = seed.org and r.code = 'MAINTENANCE_TECHNICIAN';

create temporary table seed_team on commit drop as select n, gen_random_uuid() as id from generate_series(0, 5) n;

insert into maintenance_team (id, created_at, updated_at, organization_id, name)
select t.id, today, today, org, 'Shift team ' || n + 1 from seed_team t, seed;

insert into team_member (id, created_at, updated_at, organization_id, team_id, user_id, joined_at)
select gen_random_uuid(), today, today, org, team.id, t.id, today - interval '3 years'
from seed_technician t join seed_team team on team.n = t.n % 6, seed;

-- Places: 12 departments, and 3 sites with 5 areas each with 4 production lines each.
create temporary table seed_department on commit drop as select n, gen_random_uuid() as id from generate_series(0, 11) n;

insert into department (id, created_at, updated_at, organization_id, name, code, downtime_cost_per_hour)
select d.id, today, today, org, 'Reference department ' || n + 1, 'REF-' || n + 1, 200 + n * 75
from seed_department d, seed;

create temporary table seed_location on commit drop as
select n, gen_random_uuid() as id, case when n < 3 then 'SITE' when n < 18 then 'AREA' else 'PRODUCTION_LINE' end as type,
       case when n < 3 then null when n < 18 then (n - 3) % 3 else 3 + (n - 18) % 15 end as parent
from generate_series(0, 77) n;

insert into location (id, created_at, updated_at, organization_id, type, parent_id, name)
select l.id, today, today, org, l.type, p.id, 'Reference ' || lower(replace(l.type, '_', ' ')) || ' ' || l.n + 1
from seed_location l left join seed_location p on p.n = l.parent, seed order by l.n;

create temporary table seed_category on commit drop as select n, gen_random_uuid() as id from generate_series(0, 19) n;

insert into equipment_category (id, created_at, updated_at, organization_id, name)
select c.id, today, today, org, 'Reference category ' || n + 1 from seed_category c, seed;

create temporary table seed_equipment on commit drop as
select n, gen_random_uuid() as id, random() as r from generate_series(0, 4999) n;

insert into equipment (id, created_at, updated_at, organization_id, asset_code, name, category_id, manufacturer,
                       model_number, serial_number, department_id, location_id, installation_date, criticality, status,
                       downtime_cost_per_hour, current_meter_reading)
select e.id, today - interval '4 years' + e.n * interval '1 minute', today, org, 'REF-' || lpad(e.n::text, 5, '0'),
       (array['Pump', 'Conveyor', 'Press', 'Compressor', 'Mixer', 'Lathe', 'Robot', 'Packing machine'])[1 + e.n % 8]
           || ' ' || e.n,
       c.id, 'Maker ' || e.n % 40, 'Model ' || e.n % 200, 'SN-' || e.n, d.id, l.id, (today - interval '4 years')::date,
       case when r < 0.1 then 'CRITICAL' when r < 0.35 then 'HIGH' when r < 0.75 then 'MEDIUM' else 'LOW' end,
       'RUNNING', case when r < 0.35 then 500 end, 20000
from seed_equipment e join seed_category c on c.n = e.n % 20 join seed_department d on d.n = e.n % 12
     join seed_location l on l.n = 18 + e.n % 60, seed;

insert into meter_reading (id, created_at, organization_id, equipment_id, read_at, reading, running_hours)
select gen_random_uuid(), read_at, org, e.id, read_at, k * 500, k * 500
from seed_equipment e, seed, generate_series(1, 36) k, lateral (select today - (36 - k) * interval '30 days' as read_at) t
where e.n < 3000;

create temporary table seed_schedule on commit drop as
select n, gen_random_uuid() as id, n % 5000 as equipment from generate_series(0, 7999) n;

insert into maintenance_schedule (id, created_at, updated_at, organization_id, equipment_id, title, interval_value,
                                  interval_unit, next_due_date, lead_time_days, grace_period_days)
select s.id, today - interval '3 years', today, org, e.id, 'Inspection ' || s.n, 3, 'MONTHS',
       today::date + (s.n % 90) + 8, 7, 0
from seed_schedule s join seed_equipment e on e.n = s.equipment, seed;

insert into maintenance_schedule_task (id, created_at, updated_at, organization_id, schedule_id, position, description)
select gen_random_uuid(), today, today, org, s.id, k, 'Check point ' || k + 1
from seed_schedule s, seed, generate_series(0, 3) k;

-- Work orders: 45% from schedules, 35% from breakdowns, 20% by hand. The newest 4,000 are not finished, as in a factory
-- of this size; of the older ones 1% was cancelled. Some machines break down far more often than others.
create temporary table seed_order on commit drop as
select o.*, created_at + (0.5 + 40 * o.r2) * interval '1 hour' as started_at,
       created_at + (0.5 + 40 * o.r2 + 0.5 + 9 * o.r3) * interval '1 hour' as completed_at,
       case when n <= 196000 then case when o.r1 < 0.01 then 'CANCELLED' else 'CLOSED' end
            when o.r1 < 0.30 then 'OPEN' when o.r1 < 0.60 then 'ASSIGNED' when o.r1 < 0.80 then 'IN_PROGRESS'
            when o.r1 < 0.88 then 'ON_HOLD' else 'COMPLETED' end as status
from (select n, schedule, coalesce(schedule % 5000, floor(5000 * power(random(), 1.6))::int) as equipment,
             gen_random_uuid() as id, gen_random_uuid() as failure, random() as r1, random() as r2, random() as r3,
             1 + floor(60 * random())::int as technician,
             case when n % 20 < 9 then 'SCHEDULE' when n % 20 < 16 then 'BREAKDOWN' else 'MANUAL' end as source,
             today - interval '3 years' + (n / 200000.0) * (interval '3 years' - interval '3 days') as created_at
      from generate_series(1, 200000) n, seed,
           -- Every scheduled order takes the next schedule: one can have a single unfinished order only.
           lateral (select case when n % 20 < 9 then (n / 20 * 9 + n % 20) % 8000 end as schedule) s) o;

create unique index on seed_order (id);
analyze;

insert into failure_report (id, created_at, updated_at, organization_id, number, equipment_id, failed_at, symptoms,
                            equipment_stopped, category, status, reported_severity, reported_impact, reported_safety_risk,
                            severity, production_impact, safety_risk, reported_by, work_order_id)
select o.failure, o.created_at, o.created_at, org,
       failures + row_number() over (order by o.n),
       e.id, o.created_at - interval '10 minutes', 'Strange noise and high temperature, stopped by the operator', r2 < 0.8,
       (array['MECHANICAL', 'ELECTRICAL', 'HYDRAULIC', 'PNEUMATIC', 'THERMAL', 'OPERATIONAL'])[1 + floor(6 * r3)::int],
       case when status in ('CLOSED', 'CANCELLED') then 'CLOSED' when status = 'COMPLETED' then 'RESOLVED'
            when status in ('IN_PROGRESS', 'ON_HOLD') then 'IN_REPAIR' else 'REPORTED' end,
       s, s, 1, s, s, 1, owner, null
from seed_order o join seed_equipment e on e.n = o.equipment, seed, lateral (select 1 + floor(5 * r3)::int as s) rating
where source = 'BREAKDOWN';

insert into work_order (id, created_at, updated_at, organization_id, number, title, description, type, source,
                        failure_report_id, schedule_id, equipment_id, status, priority, priority_score, due_date,
                        lead_technician_id, created_by, estimated_minutes, started_at, completed_at, hold_reason,
                        verified_by, verified_at, closed_at, cancelled_at, cancellation_reason, work_notes, parts_used,
                        in_progress_since, worked_seconds)
select o.id, o.created_at, o.created_at, org,
       orders + row_number() over (order by o.n),
       case source when 'SCHEDULE' then 'Inspection ' || o.schedule when 'BREAKDOWN' then 'Repair machine ' || o.equipment
                   else 'Adjust machine ' || o.equipment end,
       'Created for the speed test', case source when 'SCHEDULE' then 'PREVENTIVE' else 'CORRECTIVE' end, source,
       case source when 'BREAKDOWN' then o.failure end, s.id, e.id, status,
       case when score >= 4 then 'CRITICAL' when score >= 3 then 'HIGH' when score >= 2 then 'MEDIUM' else 'LOW' end,
       score, (o.created_at + interval '5 days')::date,
       case when status not in ('OPEN', 'CANCELLED') then t.id end, owner, 60 + floor(180 * r2)::int,
       case when status in ('IN_PROGRESS', 'ON_HOLD', 'COMPLETED', 'CLOSED') then o.started_at end,
       case when status in ('COMPLETED', 'CLOSED') then o.completed_at end,
       case when status = 'ON_HOLD' then 'WAITING_FOR_PARTS' end,
       case when status = 'CLOSED' then owner end,
       case when status = 'CLOSED' then o.completed_at + interval '3 hours' end,
       case when status = 'CLOSED' then o.completed_at + interval '3 hours' end,
       case when status = 'CANCELLED' then o.created_at + interval '1 day' end,
       case when status = 'CANCELLED' then 'Not needed any more' end,
       case when status in ('COMPLETED', 'CLOSED') then 'Replaced the worn part and tested the machine' end,
       case when status in ('COMPLETED', 'CLOSED') then 'Bearing' end,
       case when status = 'IN_PROGRESS' then o.started_at end,
       case when status in ('COMPLETED', 'CLOSED') then extract(epoch from o.completed_at - o.started_at)::bigint else 0 end
from seed_order o join seed_equipment e on e.n = o.equipment left join seed_schedule s on s.n = o.schedule
     left join seed_technician t on t.n = o.technician, seed,
     lateral (select round((1 + 3.9 * power(r3, 1.5))::numeric, 2) as score) priority;

update failure_report f set work_order_id = o.id from seed_order o where o.failure = f.id;

insert into work_order_assignment (id, created_at, organization_id, work_order_id, technician_id, role, assigned_by,
                                   released_at)
select gen_random_uuid(), created_at, org, o.id, t.id, 'LEAD', owner,
       case when status in ('COMPLETED', 'CLOSED') then completed_at end
from seed_order o join seed_technician t on t.n = o.technician, seed where status not in ('OPEN', 'CANCELLED');

insert into work_order_status_history (id, created_at, organization_id, work_order_id, sequence, action, from_status,
                                       to_status, changed_by)
select gen_random_uuid(), step.at, org, o.id, step.sequence, step.action, step.before, step.after, owner
from seed_order o, seed, lateral (values
    (1, 'CREATED', null, 'OPEN', o.created_at, true),
    (2, 'ASSIGNED', 'OPEN', 'ASSIGNED', o.created_at + interval '5 minutes', status not in ('OPEN', 'CANCELLED')),
    (3, 'STARTED', 'ASSIGNED', 'IN_PROGRESS', o.started_at, status not in ('OPEN', 'CANCELLED', 'ASSIGNED')),
    (4, 'COMPLETED', 'IN_PROGRESS', 'COMPLETED', o.completed_at, status in ('COMPLETED', 'CLOSED')),
    (4, 'HELD', 'IN_PROGRESS', 'ON_HOLD', o.started_at + interval '1 hour', status = 'ON_HOLD'),
    (5, 'VERIFIED', 'COMPLETED', 'CLOSED', o.completed_at + interval '3 hours', status = 'CLOSED'),
    (2, 'CANCELLED', 'OPEN', 'CANCELLED', o.created_at + interval '1 day', status = 'CANCELLED')
) step (sequence, action, before, after, at, happened)
where step.happened;

insert into work_order_task (id, created_at, updated_at, organization_id, work_order_id, position, description, result,
                             completed_by, completed_at)
select gen_random_uuid(), created_at, created_at, org, o.id, k, 'Check point ' || k + 1,
       case when done then 'DONE' end, case when done then t.id end, case when done then completed_at end
from seed_order o join seed_technician t on t.n = o.technician, seed, generate_series(0, 3) k,
     lateral (select status in ('COMPLETED', 'CLOSED') as done) d
where source = 'SCHEDULE';

insert into work_order_labor (id, created_at, updated_at, organization_id, work_order_id, technician_id, work_date, hours,
                              recorded_by)
select gen_random_uuid(), completed_at, completed_at, org, o.id, t.id, completed_at::date, round((0.5 + 7 * r3)::numeric, 2),
       t.id
from seed_order o join seed_technician t on t.n = o.technician, seed where status in ('COMPLETED', 'CLOSED');

insert into work_order_note (id, created_at, organization_id, work_order_id, author_id, text)
select gen_random_uuid(), started_at, org, o.id, t.id, 'Looked at it, a spare part is needed'
from seed_order o join seed_technician t on t.n = o.technician, seed
where r2 < 0.3 and status not in ('OPEN', 'CANCELLED', 'ASSIGNED');

-- Why each order has its priority. The organization's weights are used, or the standard ones if it has none yet.
insert into priority_weight_set (id, created_at, organization_id, algorithm_version, weight_criticality, weight_severity,
                                 weight_impact, weight_safety, weight_urgency)
select gen_random_uuid(), today, org, 'reference', 0.20, 0.25, 0.20, 0.25, 0.10 from seed;

insert into priority_assessment (id, created_at, organization_id, work_order_id, weight_set_id, cause, rating_criticality,
                                 rating_severity, rating_impact, rating_safety, rating_urgency, contribution_criticality,
                                 contribution_severity, contribution_impact, contribution_safety, contribution_urgency,
                                 score, score_priority, priority)
select gen_random_uuid(), w.created_at, org, w.id, p.id, 'WORK_ORDER_CREATED', 3, 3, 3, 1, 2, 0.60, 0.75, 0.60, 0.25, 0.20,
       w.priority_score, w.priority, w.priority
from work_order w join seed_order o on o.id = w.id, seed, priority_weight_set p
where p.organization_id = org and p.algorithm_version = 'reference';

insert into downtime_event (id, created_at, updated_at, organization_id, equipment_id, started_at, ended_at, reason,
                            production_impact, source, failure_report_id, work_order_id, opened_by)
select gen_random_uuid(), o.created_at, o.created_at, org, e.id, o.created_at - interval '10 minutes',
       case when status in ('COMPLETED', 'CLOSED') then completed_at
            when status = 'CANCELLED' then o.created_at + interval '1 day' end,
       'BREAKDOWN', 'STOPPED', 'BREAKDOWN', o.failure, o.id, owner
from seed_order o join seed_equipment e on e.n = o.equipment, seed where source = 'BREAKDOWN' and r2 < 0.8
order by o.n
-- A machine that is already down cannot go down again.
on conflict do nothing;

update equipment e set status = 'UNDER_MAINTENANCE'
where organization_id = (select org from seed)
  and exists (select from work_order w where w.organization_id = e.organization_id and w.equipment_id = e.id
              and w.status = 'IN_PROGRESS');

-- Spare parts, and the ones that repairs used.
create temporary table seed_part on commit drop as select n, gen_random_uuid() as id from generate_series(0, 1999) n;

insert into spare_part (id, created_at, updated_at, organization_id, part_number, name, category, unit, minimum_stock,
                        reorder_quantity, maximum_stock, quantity_on_hand, average_unit_cost, critical)
select p.id, today - interval '3 years', today, org, 'REF-P-' || lpad(n::text, 4, '0'), 'Reference part ' || n,
       'Category ' || n % 15, 'pcs', 10, 20, 100, case when n % 25 = 0 then 5 else 60 end, 5 + n % 200, n % 25 = 0
from seed_part p, seed;

create temporary table seed_use on commit drop as
select gen_random_uuid() as id, o.id as work_order, floor(2000 * power(r1, 2))::int as part, 1 + floor(3 * r2)::int as quantity,
       completed_at as at
from seed_order o where status in ('COMPLETED', 'CLOSED') and r3 < 0.6;

insert into work_order_part (id, created_at, updated_at, organization_id, work_order_id, part_id, quantity_required,
                             quantity_issued, issued_cost)
select u.id, at, at, org, work_order, p.id, quantity, quantity, quantity * (5 + p.n % 200)
from seed_use u join seed_part p on p.n = u.part, seed;

insert into stock_movement (id, created_at, organization_id, part_id, type, quantity, unit_cost, quantity_after,
                            average_cost_after, work_order_id, work_order_part_id, performed_by)
select gen_random_uuid(), at, org, p.id, 'ISSUE', -quantity, 5 + p.n % 200, 60, 5 + p.n % 200, work_order, u.id, owner
from seed_use u join seed_part p on p.n = u.part, seed;

-- What was written down along the way.
insert into audit_log (id, created_at, organization_id, event_id, actor_id, entity_type, entity_id, action, changes)
select gen_random_uuid(), h.created_at, h.organization_id, gen_random_uuid(), h.changed_by, 'WORK_ORDER', h.work_order_id,
       'STATUS_CHANGED', jsonb_build_object('status', jsonb_build_object('old', h.from_status, 'new', h.to_status))
from work_order_status_history h, seed where h.organization_id = org and h.from_status is not null;

insert into notification (id, created_at, updated_at, organization_id, recipient_id, type, critical, title, message,
                          target_type, target_id, source_event_id, read_at)
select gen_random_uuid(), o.created_at, o.created_at, org, owner, 'BREAKDOWN_REPORTED', false,
       'Breakdown on machine ' || o.equipment, 'Strange noise and high temperature', 'FAILURE_REPORT', o.failure,
       gen_random_uuid(), case when n < 199000 then o.created_at + interval '1 hour' end
from seed_order o, seed where source = 'BREAKDOWN' and n > 100000;

commit;

-- PostgreSQL does this by itself after a while. The test should not have to wait for it.
vacuum analyze;
