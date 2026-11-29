-- Protección on every integrated payment (#91, ADR 0003). Fixtures use the ...9101NN range.
-- 2030-01-15 is a Tuesday; Madrid is UTC+1 then (09:00–14:00 local = 08:00–13:00Z).
begin;
create extension if not exists pgtap with schema extensions;
select plan(16);

insert into public.concejos(ine_code, name, boundary) values
 ('33891', 'Prueba Protección', 'SRID=4326;MULTIPOLYGON(((-6.0 43.0,-5.9 43.0,-5.9 43.1,-6.0 43.1,-6.0 43.0)))'::extensions.geography);
insert into auth.users(id,email,email_confirmed_at) values
 ('00000000-0000-0000-0000-000000910101','protection-client@example.org',now()),
 ('00000000-0000-0000-0000-000000910102','protection-pro@example.org',now());
insert into private.professional_profiles(id,owner_id) values
 ('10000000-0000-0000-0000-000000910101','00000000-0000-0000-0000-000000910102');
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone)
 values ('10000000-0000-0000-0000-000000910101','Protection plumber','Public',array['plumbing'],array['Repairs'],
  '[{"code":"33891","name":"Prueba Protección"}]',array['es'],'000');

set local role authenticated;
-- Six jobs of 30 minutes from 08:00Z: (amount, visit fee, mode)
--   1: 8500, -, integrated   2: 2000, -, integrated (minimum)   3: 200000, -, integrated (maximum)
--   4: 0, 2500, integrated (visit fee only)   5: 8500, -, direct   6: 120000, -, integrated
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910101","role":"authenticated"}',true);
select public.request_appointment((public.open_conversation('10000000-0000-0000-0000-000000910101')->>'id')::uuid,
 ('30000000-0000-0000-0000-00000091010' || n)::uuid, 'Job ' || n, '2030-01-15 08:00Z', '2030-01-15 09:00Z',
 'Calle 1', 43.05, -5.95) from generate_series(1, 6) n;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910102","role":"authenticated"}',true);
select public.save_agenda(30, '[{"weekday":2,"start":"09:00","end":"14:00"}]');
select public.propose_appointment((select id from public.appointments where request_id = ('30000000-0000-0000-0000-00000091010' || n)::uuid),
 1, ('40000000-0000-0000-0000-00000091010' || n)::uuid, 'Scope ' || n,
 '2030-01-15 08:00Z'::timestamptz + (n - 1) * interval '30 minutes', 30,
 (array[8500, 2000, 200000, 0, 8500, 120000])[n], case when n = 4 then 2500 end, true, true) from generate_series(1, 6) n;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910101","role":"authenticated"}',true);

-- The proposal already shows the client what Protección would cost.
select is((select string_agg(protection_cents::text, ',' order by scope) from public.appointment_proposals
 where scope like 'Scope %'), '425,150,5000,150,425,5000',
 'each proposal shows 5 % of the work, at least 150 and at most 5000 cents (also for a visit fee)');

select is(public.confirm_proposal((select id from public.appointment_proposals where scope = 'Scope 1'),
 '50000000-0000-0000-0000-000000910101', 'integrated') - 'created_at' - 'appointment_id' - 'proposal_id' - 'client_id'
 - 'professional_id' - 'request_id',
 '{"mode":"integrated","agreed_cents":8500,"paid_cents":8500,"pending_cents":8500,"refunded_cents":0,
   "delivered_cents":0,"simulated":true,"protection_paid_cents":425,"protection_refunded_cents":0}'::jsonb,
 'integrated payment charges the work and Protección apart; the work balance is unchanged');
select is((select array_agg((public.confirm_proposal((select id from public.appointment_proposals where scope = 'Scope ' || n),
 ('50000000-0000-0000-0000-00000091010' || n)::uuid, 'integrated')->>'protection_paid_cents')::integer order by n)
 from generate_series(2, 4) n), array[150, 5000, 150],
 'below 3000 cents Protección is the minimum, above 100000 the maximum, and a visit fee carries it too');
select is((select string_agg(protection_paid_cents::text, ',' order by agreed_cents) from public.appointment_payments),
 '150,150,425,5000', 'minimum, visit fee, regular and maximum Protección are stored with each payment');
select is((public.confirm_proposal((select id from public.appointment_proposals where scope = 'Scope 5'),
 '50000000-0000-0000-0000-000000910105', 'direct')->>'protection_paid_cents')::integer, 0,
 'direct payment carries no Protección');
select is((select array_agg(m.concept || ':' || m.kind || ':' || m.amount_cents order by m.concept desc, m.amount_cents)
 from public.payment_movements m join public.appointment_payments p using (appointment_id) where p.agreed_cents = 8500),
 array['work:paid:8500', 'protection:paid:425'], 'movements tell Protección apart from the work');
select is((select count(*)::integer from public.payment_movements m join public.appointment_payments p using (appointment_id)
 where p.mode = 'direct'), 0, 'direct payment moves no money, Protección included');

-- Delivering the job never hands Protección to the professional.
select public.confirm_proposal((select id from public.appointment_proposals where scope = 'Scope 6'),
 '50000000-0000-0000-0000-000000910106', 'integrated');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910102","role":"authenticated"}',true);
select public.start_work(id) from public.appointments where request_id = '30000000-0000-0000-0000-000000910106';
select public.mark_done(id) from public.appointments where request_id = '30000000-0000-0000-0000-000000910106';
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910101","role":"authenticated"}',true);
select public.confirm_done(id) from public.appointments where request_id = '30000000-0000-0000-0000-000000910106';
select is((select p.delivered_cents || '/' || p.protection_paid_cents || '/' || (select string_agg(m.concept || ':' || m.kind
 || ':' || m.amount_cents, ',' order by m.created_at, m.concept desc) from public.payment_movements m where m.appointment_id = p.appointment_id)
 from public.appointment_payments p where p.agreed_cents = 120000),
 '120000/5000/work:paid:120000,protection:paid:5000,work:delivered:120000',
 'the professional receives exactly the work; Protección stays with Teloarreglo');

-- Price changes after confirming: the professional proposes, the client accepts (same hour and length).
create function pg_temp.change_price(p_job integer, p_amount integer, p_request text) returns jsonb language plpgsql as $$
declare appt record; change jsonb;
begin
    select id, version into appt from public.appointments where request_id = ('30000000-0000-0000-0000-00000091010' || p_job)::uuid;
    perform set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910102","role":"authenticated"}',true);
    change := public.propose_change(appt.id, appt.version, p_request::uuid, 'Changed ' || p_job,
        (select start_at from public.appointment_proposals where appointment_id = appt.id and status = 'accepted'), 30,
        p_amount, null, true, true);
    perform set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000910101","role":"authenticated"}',true);
    return public.accept_change((change->>'id')::uuid);
end $$;
create function pg_temp.protection_of(p_job integer) returns text language sql as $$
    select p.agreed_cents || '/' || p.protection_paid_cents || '/' || p.protection_refunded_cents
    from public.appointment_payments p join public.appointments a on a.id = p.appointment_id
    where a.request_id = ('30000000-0000-0000-0000-00000091010' || p_job)::uuid $$;

select pg_temp.change_price(1, 12000, '60000000-0000-0000-0000-000000910101');
select is(pg_temp.protection_of(1), '12000/600/0', 'an increase charges 5 % of the difference (175 on 3500)');
select pg_temp.change_price(2, 4000, '60000000-0000-0000-0000-000000910102');
select is(pg_temp.protection_of(2), '4000/250/0', 'an increase over the minimum charges only 5 % of the difference');
select pg_temp.change_price(3, 300000, '60000000-0000-0000-0000-000000910103');
select is(pg_temp.protection_of(3), '300000/5000/0', 'an increase never goes past the 5000-cent maximum');
select is((select count(*)::integer from public.payment_movements m join public.appointments a on a.id = m.appointment_id
 where a.request_id = '30000000-0000-0000-0000-000000910103' and m.concept = 'protection'), 1,
 'nothing more is charged once the maximum is reached');
select pg_temp.change_price(1, 6000, '60000000-0000-0000-0000-000000910104');
select is(pg_temp.protection_of(1), '6000/600/300', 'a reduction returns the proportional part of Protección');
select is((select string_agg(m.concept || ':' || m.kind || ':' || m.amount_cents, ',' order by m.created_at, m.concept desc)
 from public.payment_movements m join public.appointments a on a.id = m.appointment_id
 where a.request_id = '30000000-0000-0000-0000-000000910101'),
 'work:paid:8500,protection:paid:425,work:paid:3500,protection:paid:175,work:refunded:6000,protection:refunded:300',
 'each change moves the work and Protección as separate movements');

-- Cancelling before the start returns Protección in full, without penalty.
select is((select (m->>'refunded_cents') || '/' || (m->>'protection_refunded_cents')
 from public.cancel_appointment((select id from public.appointments where request_id = '30000000-0000-0000-0000-000000910104')) m),
 '2500/150', 'cancelling before the start refunds the work and the whole Protección');
select is(pg_temp.protection_of(4), '2500/150/150', 'nothing of Protección is kept after a cancellation');

reset role;
select * from finish();
rollback;
