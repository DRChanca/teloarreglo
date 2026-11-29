-- What Protección covers (#91, ADR 0003): compensation when the professional does not show up, the warranty claim
-- after the close and the fondo de Protección. Fixtures use the ...9102NN range.
-- 2030-01-15 is a Tuesday; Madrid is UTC+1 then (09:00–14:00 local = 08:00–13:00Z).
begin;
create extension if not exists pgtap with schema extensions;
select plan(34);

insert into public.concejos(ine_code, name, boundary) values
 ('33892', 'Prueba Cobertura', 'SRID=4326;MULTIPOLYGON(((-6.0 43.0,-5.9 43.0,-5.9 43.1,-6.0 43.1,-6.0 43.0)))'::extensions.geography);
insert into auth.users(id,email,email_confirmed_at) values
 ('00000000-0000-0000-0000-000000910201','coverage-client@example.org',now()),
 ('00000000-0000-0000-0000-000000910202','coverage-pro@example.org',now()),
 ('00000000-0000-0000-0000-000000910203','coverage-other@example.org',now()),
 ('00000000-0000-0000-0000-000000910204','coverage-admin@example.org',now());
insert into private.administrators(user_id) values ('00000000-0000-0000-0000-000000910204');
insert into private.professional_profiles(id,owner_id) values
 ('10000000-0000-0000-0000-000000910201','00000000-0000-0000-0000-000000910202');
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone)
 values ('10000000-0000-0000-0000-000000910201','Coverage plumber','Public',array['plumbing'],array['Repairs'],
  '[{"code":"33892","name":"Prueba Cobertura"}]',array['es'],'000');

set local role authenticated;
-- Six jobs of 30 minutes from 08:00Z, all 8500 cents:
--   1 integrated, completed (warranty)       2 integrated, started (absence)     3 direct, completed
--   4 integrated, completed 31 days ago      5 integrated, confirmed only        6 direct, started (absence)
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910201","role":"authenticated"}',true);
select public.register_push_device('90000000-0000-0000-0000-000000910201', 'token-coverage-client', true);
select public.request_appointment((public.open_conversation('10000000-0000-0000-0000-000000910201')->>'id')::uuid,
 ('30000000-0000-0000-0000-00000091020' || n)::uuid, 'Job ' || n, '2030-01-15 08:00Z', '2030-01-15 09:00Z',
 'Calle 2', 43.05, -5.95) from generate_series(1, 6) n;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910202","role":"authenticated"}',true);
select public.save_agenda(30, '[{"weekday":2,"start":"09:00","end":"14:00"}]');
select public.propose_appointment((select id from public.appointments where request_id = ('30000000-0000-0000-0000-00000091020' || n)::uuid),
 1, ('40000000-0000-0000-0000-00000091020' || n)::uuid, 'Scope ' || n,
 '2030-01-15 08:00Z'::timestamptz + (n - 1) * interval '30 minutes', 30, 8500, null, true, true) from generate_series(1, 6) n;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910201","role":"authenticated"}',true);
select public.confirm_proposal((select id from public.appointment_proposals where scope = 'Scope ' || n),
 ('50000000-0000-0000-0000-00000091020' || n)::uuid, case when n in (3, 6) then 'direct' else 'integrated' end)
 from generate_series(1, 6) n;
create temp table ids on commit drop as select
 (select id from public.appointments where request_id = '30000000-0000-0000-0000-000000910201') as warranty,
 (select id from public.appointments where request_id = '30000000-0000-0000-0000-000000910202') as absent,
 (select id from public.appointments where request_id = '30000000-0000-0000-0000-000000910203') as direct,
 (select id from public.appointments where request_id = '30000000-0000-0000-0000-000000910204') as old,
 (select id from public.appointments where request_id = '30000000-0000-0000-0000-000000910205') as open,
 (select id from public.appointments where request_id = '30000000-0000-0000-0000-000000910206') as direct_absent;
grant select on ids to authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910202","role":"authenticated"}',true);
select public.start_work(id) from public.appointments where id in
 (select warranty from ids union all select absent from ids union all select direct from ids union all select old from ids
  union all select direct_absent from ids);
select public.mark_done(id) from public.appointments where id in
 (select warranty from ids union all select direct from ids union all select old from ids);
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910201","role":"authenticated"}',true);
select public.confirm_done(id) from public.appointments where id in
 (select warranty from ids union all select direct from ids union all select old from ids);
reset role;
update public.appointments set completed_at = now() - interval '31 days' where id = (select old from ids);
set local role authenticated;

-- Absence: the administrator decides «no realizada» on an integrated appointment.
select public.open_incident((select absent from ids), '70000000-0000-0000-0000-000000910202', 'not_performed', 'No vino', true);
select public.open_incident((select direct_absent from ids), '70000000-0000-0000-0000-000000910206', 'not_performed', 'No vino', true);
create temp table inc on commit drop as select
 (select id from public.incidents where appointment_id = (select absent from ids)) as absent,
 (select id from public.incidents where appointment_id = (select direct_absent from ids)) as direct_absent;
grant select on inc to authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910204","role":"authenticated"}',true);
select public.admin_decide_incident_performance((select absent from inc), 'not_performed', 'No se presentó');
select public.admin_decide_incident_performance((select direct_absent from inc), 'not_performed', 'No se presentó');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910201","role":"authenticated"}',true);
select is((select string_agg(m.concept || ':' || m.kind || ':' || m.amount_cents, ',' order by m.created_at, m.concept desc)
 from public.payment_movements m where m.appointment_id = (select absent from ids)),
 'work:paid:8500,protection:paid:425,protection:refunded:425,compensation:refunded:1000',
 '«no realizada» returns Protección and pays a 1000-cent compensation from the fondo');
select is((select p.pending_cents || '/' || p.protection_refunded_cents from public.appointment_payments p
 where p.appointment_id = (select absent from ids)), '8500/425',
 'the work money still waits for its own settlement; Protección is fully returned');
select is((select count(*)::integer from public.payment_movements m where m.appointment_id = (select direct_absent from ids)), 0,
 'a direct-payment absence has no Protección and no compensation');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910204","role":"authenticated"}',true);
select public.admin_decide_incident_performance((select absent from inc), 'not_performed', 'No se presentó');
select public.admin_settle_incident((select absent from inc), 'refund', null, 8500, 'Devolución por ausencia');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910201","role":"authenticated"}',true);
select is((select count(*)::integer from public.payment_movements m where m.appointment_id = (select absent from ids)
 and m.concept = 'compensation'), 1, 'the compensation is paid once, however the decision is repeated or settled');

-- Warranty claim: only the client, only integrated payment, at most 30 days after the close, one open per appointment.
select public.send_text((select conversation_id from public.appointments where id = (select warranty from ids)),
 '60000000-0000-0000-0000-000000910201', 'Foto de la gotera');
create function pg_temp.claim(p_appointment uuid, p_request text, p_description text default 'Vuelve a gotear',
    p_messages uuid[] default '{}', p_ack boolean default true) returns jsonb language sql as $$
    select public.open_warranty_claim(p_appointment, p_request::uuid, p_description, p_messages, p_ack) $$;
select throws_ok($$select pg_temp.claim((select direct from ids), '80000000-0000-0000-0000-000000910201')$$,
 'PT409', 'not_integrated', 'a direct-payment appointment has no warranty');
select throws_ok($$select pg_temp.claim((select old from ids), '80000000-0000-0000-0000-000000910202')$$,
 'PT409', 'warranty_expired', 'more than 30 days after the close there is no warranty');
select throws_ok($$select pg_temp.claim((select open from ids), '80000000-0000-0000-0000-000000910203')$$,
 'PT409', 'incompatible_state', 'only a closed appointment has a warranty');
select throws_ok($$select pg_temp.claim((select warranty from ids), '80000000-0000-0000-0000-000000910204', '   ')$$,
 '22023', 'invalid_claim', 'a description is required');
select throws_ok($$select pg_temp.claim((select warranty from ids), '80000000-0000-0000-0000-000000910204', 'X', '{}', false)$$,
 '22023', 'visibility_not_acknowledged', 'evidence is sent only after the visibility notice');
select throws_ok($$select pg_temp.claim((select warranty from ids), '80000000-0000-0000-0000-000000910204', 'X',
 array['99999999-0000-0000-0000-000000910299'::uuid])$$,
 '42501', 'permission_denied', 'only messages of the appointment''s conversation are evidence');
select is((select c->>'status' || '/' || jsonb_array_length(c->'warranty_claim_evidence') || '/'
 || (c->'warranty_claim_evidence'->0->>'message_body')
 from pg_temp.claim((select warranty from ids), '80000000-0000-0000-0000-000000910205', 'Vuelve a gotear',
 array[(select id from public.chat_messages where body = 'Foto de la gotera')]) c), 'open/1/Foto de la gotera',
 'the client opens a claim with a description and chat messages as evidence');
select is(pg_temp.claim((select warranty from ids), '80000000-0000-0000-0000-000000910205')->>'id',
 (select id::text from public.warranty_claims where appointment_id = (select warranty from ids)),
 'retrying the same key returns the same claim');
select throws_ok($$select pg_temp.claim((select warranty from ids), '80000000-0000-0000-0000-000000910206')$$,
 'PT409', 'claim_open', 'only one open claim per appointment');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910202","role":"authenticated"}',true);
select throws_ok($$select pg_temp.claim((select warranty from ids), '80000000-0000-0000-0000-000000910207')$$,
 '42501', 'permission_denied', 'the professional cannot open a warranty claim');
select is((select count(*)::integer from public.warranty_claims), 1, 'the professional sees the claim on its appointment');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910203","role":"authenticated"}',true);
select throws_ok($$select pg_temp.claim((select warranty from ids), '80000000-0000-0000-0000-000000910208')$$,
 '42501', 'permission_denied', 'a third account cannot open a claim');
select is((select count(*)::integer from public.warranty_claims), 0, 'nor read it');

-- Resolution: only administration, amount 0..work, mandatory reason, immutable; paid by the fondo even into the red.
reset role;
create temp table claim on commit drop as select id from public.warranty_claims where appointment_id = (select warranty from ids);
grant select on claim to authenticated;
set local role authenticated;
select throws_ok($$select public.admin_warranty_claims('open')$$, '42501', 'permission_denied', 'a third account gets no list');
select throws_ok($$select public.admin_resolve_warranty_claim((select id from claim), 8500, 'Yo')$$,
 '42501', 'permission_denied', 'a third account cannot resolve');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910201","role":"authenticated"}',true);
select throws_ok($$select public.admin_resolve_warranty_claim((select id from claim), 8500, 'Yo')$$,
 '42501', 'permission_denied', 'the client cannot resolve its own claim');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910204","role":"authenticated"}',true);
select is((select r->>'description' || '/' || (r->'payment'->>'work_cents') || '/' || jsonb_array_length(r->'evidence')
 || '/' || (r->'appointment'->>'stage') from jsonb_array_elements(public.admin_warranty_claims('open')) r
 where r->>'id' = (select id::text from claim)), 'Vuelve a gotear/8500/1/completed',
 'administration lists the claim with the work amount, the evidence and the appointment');
select throws_ok($$select public.admin_resolve_warranty_claim((select id from claim), 8500, ' ')$$,
 '22023', 'reason_required', 'a reason is required');
select throws_ok($$select public.admin_resolve_warranty_claim((select id from claim), 8501, 'Trabajo defectuoso')$$,
 '22023', 'invalid_amount', 'never more than the work');
select throws_ok($$select public.admin_resolve_warranty_claim((select id from claim), -1, 'Trabajo defectuoso')$$,
 '22023', 'invalid_amount', 'never a negative amount');
create temp table fund_before on commit drop as select public.admin_protection_fund() f;
select is((select r->>'status' || '/' || (r->>'amount_cents') || '/' || (r->>'reason')
 from public.admin_resolve_warranty_claim((select id from claim), 8500, 'Trabajo defectuoso') r),
 'resolved/8500/Trabajo defectuoso', 'administration pays the whole work back');
select is((select ((select f->>'balance_cents' from fund_before)::integer - (f->>'balance_cents')::integer) || '/'
 || ((f->>'warranty_cents')::integer - (select f->>'warranty_cents' from fund_before)::integer) || '/' || ((f->>'balance_cents')::integer < 0)
 from (select public.admin_protection_fund() f) x), '8500/8500/true',
 'the fondo pays the warranty and may end up negative');
select is(public.admin_resolve_warranty_claim((select id from claim), 8500, 'Trabajo defectuoso')->>'status', 'resolved',
 'repeating the same resolution returns it');
select throws_ok($$select public.admin_resolve_warranty_claim((select id from claim), 0, 'Otra idea')$$,
 'PT409', 'decision_already_recorded', 'an executed resolution is never changed');
reset role;
select throws_ok($$update public.warranty_claims set amount_cents = 1 where id = (select id from claim)$$,
 '42501', 'warranty_resolution_locked', 'not even trusted SQL edits a resolution');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910201","role":"authenticated"}',true);
select is((select p.delivered_cents || '/' || (select string_agg(m.concept || ':' || m.kind || ':' || m.amount_cents, ','
 order by m.created_at, m.concept desc) from public.payment_movements m where m.appointment_id = p.appointment_id)
 from public.appointment_payments p where p.appointment_id = (select warranty from ids)),
 '8500/work:paid:8500,protection:paid:425,work:delivered:8500,warranty:refunded:8500',
 'the warranty is paid by the fondo: the professional keeps what was delivered');
reset role;
select is((select string_agg(recipient_id::text, ',' order by recipient_id) from private.notices
 where payload->>'appointment_id' = (select warranty::text from ids) and payload->>'event' = 'warranty_resolved'),
 '00000000-0000-0000-0000-000000910201,00000000-0000-0000-0000-000000910202',
 'client and professional are told about the resolution');
select is((select string_agg(distinct (payload->>'amount_cents') || '/' || (payload->>'reason'), ',') from private.notices
 where payload->>'appointment_id' = (select warranty::text from ids) and payload->>'event' = 'warranty_resolved'),
 '8500/Trabajo defectuoso', 'the resolution notice carries the amount and the reason');
reset role; set local role service_role;
select is((select string_agg(distinct (d->>'amount_cents') || '/' || (d->>'reason'), ',')
  from jsonb_array_elements(public.claim_push_deliveries(500)) d where d->>'event' = 'warranty_resolved'),
 '8500/Trabajo defectuoso', 'its push carries the amount and the reason too');
reset role;
set local role authenticated;
select is((select count(*)::integer from public.appointments a where a.id = (select warranty from ids) and a.stage = 'completed'), 1,
 'the appointment stays closed');

reset role;
select * from finish();
rollback;
