-- Estadísticas (Pro) and Analíticas del negocio (Pro Asistente) (#92): read only the caller's own profile, reject with
-- their own error when the plan does not reach, and count appearances in searches through a daily aggregate counter
-- (no record of who searched). Fixtures use the ...9202NN range. Appointments are created through the real RPCs in
-- 2030 and then moved (their agenda reservation, the current start) to this month or the previous one.
begin;
create extension if not exists pgtap with schema extensions;
select plan(28);

insert into public.concejos(ine_code, name, boundary) values
 ('33929', 'Prueba Estadística', 'SRID=4326;MULTIPOLYGON(((-6.0 43.0,-5.9 43.0,-5.9 43.1,-6.0 43.1,-6.0 43.0)))'::extensions.geography);
insert into auth.users(id,email,email_confirmed_at)
 select ('00000000-0000-0000-0000-0000009202' || lpad(n::text, 2, '0'))::uuid, 'stats-' || n || '@example.org', now()
 from generate_series(1, 7) n;
-- 01: professional A, 02: professional B (same zone), 03..06: clients, 07: client with no profile.
insert into private.professional_profiles(id,owner_id,review_status) values
 ('10000000-0000-0000-0000-000000920201','00000000-0000-0000-0000-000000920201','approved'),
 ('10000000-0000-0000-0000-000000920202','00000000-0000-0000-0000-000000920202','approved');
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone) values
 ('10000000-0000-0000-0000-000000920201','Estadística A','Ficticio',array['plumbing','electrical'],array['Fugas'],
  '[{"code":"33929","name":"Prueba Estadística"}]',array['es'],'+34 000 000 921'),
 ('10000000-0000-0000-0000-000000920202','Estadística B','Ficticio',array['plumbing'],array['Fugas'],
  '[{"code":"33929","name":"Prueba Estadística"}]',array['es'],'+34 000 000 922');

-- Who reaches what, through the server-only counter the search function calls.
set local role authenticated;
select throws_ok($$select public.record_search_appearances(array['10000000-0000-0000-0000-000000920201'::uuid], 'plumbing')$$,
 '42501', null, 'app accounts cannot inflate appearances');
reset role;
set local role service_role;
select is(public.record_search_appearances(array['10000000-0000-0000-0000-000000920201',
  '10000000-0000-0000-0000-000000920202']::uuid[], 'plumbing'), 2, 'one search counts each listed profile');
select public.record_search_appearances(array['10000000-0000-0000-0000-000000920201',
  '10000000-0000-0000-0000-000000920201']::uuid[], 'plumbing');
select public.record_search_appearances(array['10000000-0000-0000-0000-000000920201']::uuid[], 'electrical');
select public.record_search_appearances(array['10000000-0000-0000-0000-000000920201']::uuid[], null);
reset role;
select columns_are('private','search_appearances',array['profile_id','day','trade','appearances'],
 'the counter is aggregated per profile, day and trade: it keeps no searcher');
-- Last month: not counted in this month's Estadísticas.
insert into private.search_appearances(profile_id, day, trade, appearances) values
 ('10000000-0000-0000-0000-000000920201', (date_trunc('month', now() at time zone 'Europe/Madrid') - interval '3 days')::date, 'painting', 3);

-- Conversations: c03, c04, c06 this month; c05 last month.
insert into public.conversations(id, profile_id, client_id, professional_id, name, created_at)
 select ('20000000-0000-0000-0000-0000009202' || lpad(n::text, 2, '0'))::uuid, '10000000-0000-0000-0000-000000920201',
  ('00000000-0000-0000-0000-0000009202' || lpad(n::text, 2, '0'))::uuid, '00000000-0000-0000-0000-000000920201', 'Estadística A',
  case when n = 5 then date_trunc('month', now()) - interval '5 days' else date_trunc('month', now()) + interval '1 hour' end
 from generate_series(3, 6) n;
-- Response time: A answers c03 in 20 minutes; B answers its only conversation in 2 minutes.
insert into public.chat_messages(conversation_id, author_id, request_id, body, created_at) values
 ('20000000-0000-0000-0000-000000920203','00000000-0000-0000-0000-000000920203',gen_random_uuid(),'Hola',now() - interval '2 days'),
 ('20000000-0000-0000-0000-000000920203','00000000-0000-0000-0000-000000920201',gen_random_uuid(),'Dime',now() - interval '2 days' + interval '20 minutes');
insert into public.conversations(id, profile_id, client_id, professional_id, name) values
 ('20000000-0000-0000-0000-000000920299','10000000-0000-0000-0000-000000920202','00000000-0000-0000-0000-000000920203',
  '00000000-0000-0000-0000-000000920202','Estadística B');
insert into public.chat_messages(conversation_id, author_id, request_id, body, created_at) values
 ('20000000-0000-0000-0000-000000920299','00000000-0000-0000-0000-000000920203',gen_random_uuid(),'Hola',now() - interval '2 days'),
 ('20000000-0000-0000-0000-000000920299','00000000-0000-0000-0000-000000920202',gen_random_uuid(),'Dime',now() - interval '2 days' + interval '2 minutes');

-- Appointments: 1 (c03) integrated 85 €, 2 (c04) direct 60 €, 3 (c03) cancelled, 4 (c05) integrated 100 € last month,
-- 5 (c06) still requested.
set local role authenticated;
create function pg_temp.client_of(n int) returns int language sql as $$ select (array[3,4,3,5,6])[n] $$;
grant execute on function pg_temp.client_of(int) to authenticated;
select set_config('request.jwt.claims', json_build_object('sub', ('00000000-0000-0000-0000-0000009202' || lpad(pg_temp.client_of(n)::text, 2, '0')),
  'role', 'authenticated')::text, true),
 public.request_appointment(('20000000-0000-0000-0000-0000009202' || lpad(pg_temp.client_of(n)::text, 2, '0'))::uuid,
  ('30000000-0000-0000-0000-00000092020' || n)::uuid, 'Job ' || n, '2030-01-15 08:00Z', '2030-01-15 09:00Z', 'Calle Secreta 7', 43.05, -5.95)
 from generate_series(1, 5) n;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920201","role":"authenticated"}',true);
select public.propose_appointment((select id from public.appointments where request_id = ('30000000-0000-0000-0000-00000092020' || n)::uuid),
 1, ('40000000-0000-0000-0000-00000092020' || n)::uuid, 'Scope ' || n,
 '2030-01-15 08:00Z'::timestamptz + (n - 1) * interval '2 hours', 60, (array[8500, 6000, 7000, 10000])[n], null, true, true)
 from generate_series(1, 4) n;
create function pg_temp.confirm(n int, mode text) returns void language plpgsql as $$
begin
    perform set_config('request.jwt.claims', json_build_object('sub', ('00000000-0000-0000-0000-0000009202'
        || lpad(pg_temp.client_of(n)::text, 2, '0')), 'role', 'authenticated')::text, true);
    perform public.confirm_proposal((select id from public.appointment_proposals where scope = 'Scope ' || n),
        ('50000000-0000-0000-0000-00000092020' || n)::uuid, mode);
end $$;
grant execute on function pg_temp.confirm(int, text) to authenticated;
select pg_temp.confirm(1, 'integrated'), pg_temp.confirm(2, 'direct'), pg_temp.confirm(3, 'integrated'),
 pg_temp.confirm(4, 'integrated');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920203","role":"authenticated"}',true);
select public.cancel_appointment((select id from public.appointments where request_id = '30000000-0000-0000-0000-000000920203'));
reset role;
update public.agenda_reservations r set during = tstzrange(
  case when a.request_id = '30000000-0000-0000-0000-000000920204' then date_trunc('month', now()) - interval '10 days'
       else date_trunc('month', now()) + interval '2 days' end + (right(a.request_id::text, 1)::int) * interval '2 hours',
  case when a.request_id = '30000000-0000-0000-0000-000000920204' then date_trunc('month', now()) - interval '10 days'
       else date_trunc('month', now()) + interval '2 days' end + (right(a.request_id::text, 1)::int) * interval '2 hours' + interval '1 hour', '[)')
 from public.appointments a where a.id = r.appointment_id and a.profile_id = '10000000-0000-0000-0000-000000920201';

-- Access.
set local role anon;
select throws_ok($$select public.my_statistics()$$, '42501', null, 'visitors have no Estadísticas');
select throws_ok($$select public.my_business_analytics()$$, '42501', null, 'visitors have no Analíticas');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920207","role":"authenticated"}',true);
select throws_ok($$select public.my_statistics()$$, '42501', 'professional_profile_required', 'a client has no Estadísticas');
select throws_ok($$select public.my_business_analytics()$$, '42501', 'professional_profile_required', 'a client has no Analíticas');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920201","role":"authenticated"}',true);
select throws_ok($$select public.my_statistics()$$, '42501', 'statistics_plan_required', 'Gratis: Estadísticas refused with its own error');
select throws_ok($$select public.my_business_analytics()$$, '42501', 'analytics_plan_required', 'Gratis: Analíticas refused with its own error');
select public.set_my_plan('pro');
select throws_ok($$select public.my_business_analytics()$$, '42501', 'analytics_plan_required', 'Pro: Analíticas still refused');

-- Estadísticas of this month.
select is(public.my_statistics()->>'month', to_char(now() at time zone 'Europe/Madrid', 'YYYY-MM'), 'the figures are of the current month');
select is((public.my_statistics()->>'search_appearances')::int, 4,
 'appearances in searches this month, once per search even if listed twice');
select is((public.my_statistics()->>'new_conversations')::int, 3, 'new conversations this month');
select is((public.my_statistics()->>'appointments')::int, 2, 'confirmed appointments starting this month, without cancelled or pending ones');
select ok(public.my_statistics()::text not like '%Calle Secreta%' and public.my_statistics()::text not like '%920203%',
 'Estadísticas carry figures only, never addresses or clients');

-- Analíticas of Pro Asistente.
select public.set_my_plan('assistant');
create temp table analytics on commit drop as select public.my_business_analytics() as a;
select is(jsonb_array_length((select a->'months' from analytics)), 6, 'six months of revenue, the current one last');
select is((select a->'months'->5 from analytics),
 jsonb_build_object('month', to_char(now() at time zone 'Europe/Madrid', 'YYYY-MM'), 'integrated_cents', 8500, 'direct_cents', 6000),
 'this month: integrated payment and direct agreements apart, cancelled excluded');
reset role;
-- 20 € of appointment 1 paid back to the client (as after a price decrease or a partial refund).
update public.appointment_payments set refunded_cents = 2000, pending_cents = pending_cents - 2000
 where appointment_id = (select id from public.appointments where request_id = '30000000-0000-0000-0000-000000920201');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920201","role":"authenticated"}',true);
select is((public.my_business_analytics()->'months'->5->>'integrated_cents')::int, 6500,
 'integrated payment counts the work actually paid, net of what was refunded');
select is((select a->'months'->4 from analytics),
 jsonb_build_object('month', to_char((now() at time zone 'Europe/Madrid') - interval '1 month', 'YYYY-MM'),
   'integrated_cents', 10000, 'direct_cents', 0), 'previous month');
select is((select (a->>'average_cents')::int from analytics), 8167, 'average amount of the agreed appointments');
select is((select a->'conversion' from analytics), '{"conversations":4,"with_appointment":3,"rate_percent":75}'::jsonb,
 'conversations that became an appointment');
select is((select a->'response' from analytics), '{"own_band":"under_30m","zone_band":"instant"}'::jsonb,
 'own response time against the median of the zone, both as bands');
select is((select a->'top_trades' from analytics), '[{"trade":"painting","count":3},{"trade":"plumbing","count":2},{"trade":"electrical","count":1}]'::jsonb,
 'trades most asked for in the searches it appears in');
select is((select a->'top_concejos' from analytics), '[{"code":"33929","name":"Prueba Estadística","count":5}]'::jsonb,
 'concejos most asked for in its requests');
select ok((select a::text not like '%Calle Secreta%' and a::text not like '%920203%' from analytics),
 'Analíticas carry figures only, never addresses or clients');
select is((public.my_statistics()->>'appointments')::int, 2, 'Pro Asistente also has Estadísticas');

-- Only the own profile: B sees its own figures.
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920202","role":"authenticated"}',true);
select public.set_my_plan('pro');
select is(public.my_statistics() - 'month', '{"search_appearances":1,"new_conversations":1,"appointments":0}'::jsonb,
 'another professional reads only its own Estadísticas');

-- Downgrading takes effect at once.
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920201","role":"authenticated"}',true);
select public.set_my_plan('pro');
select throws_ok($$select public.my_business_analytics()$$, '42501', 'analytics_plan_required', 'leaving Pro Asistente closes Analíticas at once');

select * from finish();
rollback;
