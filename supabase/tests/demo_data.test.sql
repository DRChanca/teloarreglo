-- Demo data loader (#94): only the service role loads or resets the reviewed plan of scripts/demo_data.py; a load
-- claims only ownerless profiles, never duplicates, creates no notices for past history and keeps the history's
-- timestamps; a reset deletes only the listed rows (locked ones included) and gives the profile back to the catalogue.
-- Fixtures use the ...9400NN range.
begin;
create extension if not exists pgtap with schema extensions;
select plan(25);

insert into public.concejos(ine_code, name, boundary) values
 ('33940', 'Prueba Demo', 'SRID=4326;MULTIPOLYGON(((-6.0 43.0,-5.9 43.0,-5.9 43.1,-6.0 43.1,-6.0 43.0)))'::extensions.geography);
insert into auth.users(id,email,email_confirmed_at)
 select ('00000000-0000-0000-0000-0000009400' || lpad(n::text, 2, '0'))::uuid, 'demo-' || n || '@example.org', now()
 from generate_series(1, 5) n;
-- 01: demo professional, 02: demo client, 03: administrator, 04: real owner of P2, 05: real client.
insert into private.administrators(user_id) values ('00000000-0000-0000-0000-000000940003');
insert into private.professional_profiles(id,owner_id,review_status) values
 ('10000000-0000-0000-0000-000000940001',null,'approved'),
 ('10000000-0000-0000-0000-000000940002','00000000-0000-0000-0000-000000940004','approved');
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone) values
 ('10000000-0000-0000-0000-000000940001','Demo Uno','Ficticio',array['plumbing'],array['Fugas'],
  '[{"code":"33940","name":"Prueba Demo"}]',array['es'],'+34 000 000 941'),
 ('10000000-0000-0000-0000-000000940002','Demo Dos','Ficticio',array['plumbing'],array['Fugas'],
  '[{"code":"33940","name":"Prueba Demo"}]',array['es'],'+34 000 000 942');

create temporary table demo_plan(body jsonb) on commit drop;
grant select on demo_plan to service_role, authenticated, anon;
insert into demo_plan values ($json${
 "administrator_placeholder": "00000000-0000-4000-8000-00000000ad00",
 "owners": [{"profile_id": "10000000-0000-0000-0000-000000940001", "owner_id": "00000000-0000-0000-0000-000000940001"}],
 "plans": [{"profile_id": "10000000-0000-0000-0000-000000940001", "plan": "assistant"}],
 "rows": {
  "public.conversations": [{"id": "20000000-0000-0000-0000-000000940001", "profile_id": "10000000-0000-0000-0000-000000940001",
     "client_id": "00000000-0000-0000-0000-000000940002", "professional_id": "00000000-0000-0000-0000-000000940001",
     "name": "Demo Uno", "created_at": "2026-10-01T10:00:00+02:00"}],
  "public.chat_messages": [{"id": "21000000-0000-0000-0000-000000940001", "conversation_id": "20000000-0000-0000-0000-000000940001",
     "author_id": "00000000-0000-0000-0000-000000940002", "request_id": "21000000-0000-0000-0000-0000009400aa",
     "body": "Tengo una fuga", "created_at": "2026-10-01T10:00:00+02:00"}],
  "public.appointments": [{"id": "30000000-0000-0000-0000-000000940001", "conversation_id": "20000000-0000-0000-0000-000000940001",
     "profile_id": "10000000-0000-0000-0000-000000940001", "client_id": "00000000-0000-0000-0000-000000940002",
     "professional_id": "00000000-0000-0000-0000-000000940001", "request_id": "30000000-0000-0000-0000-0000009400aa",
     "problem": "Fuga", "requested_start": "2026-10-03T10:00:00+02:00", "requested_end": "2026-10-03T11:00:00+02:00",
     "address": "Calle Prueba 1", "latitude": 43.05, "longitude": -5.95, "version": 5, "stage": "completed",
     "created_at": "2026-10-01T10:30:00+02:00", "location_shared_at": "2026-10-01T11:00:00+02:00",
     "started_at": "2026-10-03T10:00:00+02:00", "done_at": "2026-10-03T11:00:00+02:00",
     "reminder_due_at": "2026-10-04T11:00:00+02:00", "close_due_at": "2026-10-05T11:00:00+02:00",
     "completed_at": "2026-10-03T13:00:00+02:00", "completion": "client_confirmed"}],
  "public.appointment_proposals": [{"id": "31000000-0000-0000-0000-000000940001", "appointment_id": "30000000-0000-0000-0000-000000940001",
     "author_id": "00000000-0000-0000-0000-000000940001", "version": 2, "request_id": "31000000-0000-0000-0000-0000009400aa",
     "scope": "Cambio de sifón", "start_at": "2026-10-03T10:00:00+02:00", "end_at": "2026-10-03T11:00:00+02:00",
     "duration_minutes": 60, "amount_cents": 6000, "status": "accepted", "created_at": "2026-10-01T10:40:00+02:00",
     "decided_at": "2026-10-01T11:00:00+02:00"}],
  "public.appointment_payments": [{"appointment_id": "30000000-0000-0000-0000-000000940001", "proposal_id": "31000000-0000-0000-0000-000000940001",
     "client_id": "00000000-0000-0000-0000-000000940002", "professional_id": "00000000-0000-0000-0000-000000940001",
     "request_id": "32000000-0000-0000-0000-0000009400aa", "mode": "integrated", "agreed_cents": 6000, "paid_cents": 6000,
     "pending_cents": 0, "refunded_cents": 0, "delivered_cents": 6000, "protection_paid_cents": 300,
     "created_at": "2026-10-01T11:00:00+02:00"}],
  "public.payment_movements": [{"id": "33000000-0000-0000-0000-000000940001", "appointment_id": "30000000-0000-0000-0000-000000940001",
     "kind": "paid", "amount_cents": 300, "actor_id": "00000000-0000-0000-0000-000000940002", "concept": "protection",
     "created_at": "2026-10-01T11:00:00+02:00"}],
  "public.reviews": [{"id": "34000000-0000-0000-0000-000000940001", "profile_id": "10000000-0000-0000-0000-000000940001",
     "stars": 4, "comment": "Muy bien", "created_at": "2026-10-04T10:00:00+02:00"}],
  "private.review_sources": [{"review_id": "34000000-0000-0000-0000-000000940001", "appointment_id": "30000000-0000-0000-0000-000000940001",
     "author_id": "00000000-0000-0000-0000-000000940002", "request_id": "34000000-0000-0000-0000-0000009400aa"}],
  "public.warranty_claims": [{"id": "35000000-0000-0000-0000-000000940001", "appointment_id": "30000000-0000-0000-0000-000000940001",
     "client_id": "00000000-0000-0000-0000-000000940002", "professional_id": "00000000-0000-0000-0000-000000940001",
     "request_id": "35000000-0000-0000-0000-0000009400aa", "description": "Vuelve a gotear", "status": "resolved",
     "amount_cents": 0, "reason": "Ajeno al trabajo", "resolved_by": "00000000-0000-4000-8000-00000000ad00",
     "resolved_at": "2026-10-10T10:00:00+02:00", "created_at": "2026-10-08T10:00:00+02:00"}],
  "private.search_appearances": [{"profile_id": "10000000-0000-0000-0000-000000940001", "day": "2026-10-02", "trade": "", "appearances": 7}]
 }}$json$);

create temporary table demo_selection(body jsonb) on commit drop;
grant select on demo_selection to service_role;
insert into demo_selection select jsonb_build_object(
  'accounts', '[{"id": "00000000-0000-0000-0000-000000940001"}, {"id": "00000000-0000-0000-0000-000000940002"}]'::jsonb,
  'owners', body->'owners',
  'search_appearances', '[{"profile_id": "10000000-0000-0000-0000-000000940001", "day": "2026-10-02", "trade": ""}]'::jsonb)
 from demo_plan;

-- Only the service role (the script, with the key from .env) reaches the loader.
set local role authenticated;
select throws_ok($$select public.demo_data_load((select body from demo_plan))$$, '42501', null, 'app accounts cannot load demo data');
reset role;
set local role anon;
select throws_ok($$select public.demo_data_load((select body from demo_plan))$$, '42501', null, 'visitors cannot load demo data');
reset role;

-- A profile with a real owner is never claimed, and nothing of the plan is written.
set local role service_role;
select throws_ok($$select public.demo_data_load(jsonb_set((select body from demo_plan), '{owners,0,profile_id}',
  '"10000000-0000-0000-0000-000000940002"'))$$, 'PT409', 'profile_unavailable', 'a profile that already has an owner is refused');
select throws_ok($$select public.demo_data_load(jsonb_set((select body from demo_plan), '{rows,public.approved_profiles}', '[]'))$$,
  '22023', 'table_not_allowed', 'only the history tables can be loaded');
reset role;
select is((select count(*)::int from public.conversations where id = '20000000-0000-0000-0000-000000940001'), 0,
  'a refused load writes nothing');

-- The load.
create temporary table fund_before on commit drop as select (private.protection_fund()->>'charged_cents')::int as charged;
set local role service_role;
select is((public.demo_data_load((select body from demo_plan))->>'public.appointments')::int, 1, 'the load reports what it inserted');
reset role;
select is((select owner_id from private.professional_profiles where id = '10000000-0000-0000-0000-000000940001'),
  '00000000-0000-0000-0000-000000940001'::uuid, 'the ownerless profile now belongs to its demo account');
select is(private.profile_plan('10000000-0000-0000-0000-000000940001'), 'assistant', 'the plan is set');
select is((select count(*)::int from private.notices where recipient_id in
  ('00000000-0000-0000-0000-000000940001','00000000-0000-0000-0000-000000940002')), 0, 'past history creates no notices');
select is((select location_shared_at from public.appointments where id = '30000000-0000-0000-0000-000000940001'),
  '2026-10-01T11:00:00+02:00'::timestamptz, 'the appointment keeps when its address was shared');
select is((select area_ine_code from public.appointments where id = '30000000-0000-0000-0000-000000940001'), '33940',
  'the server still derives the approximate area');
select ok((select resolved_by in (select user_id from private.administrators) from public.warranty_claims
  where id = '35000000-0000-0000-0000-000000940001'), 'resolutions are attributed to an administrator of the project');
select is((select (rating, review_count)::text from public.approved_profiles where profile_id = '10000000-0000-0000-0000-000000940001'),
  '(4.00,1)', 'the rating follows the loaded reviews');
select is((private.protection_fund()->>'charged_cents')::int - (select charged from fund_before), 300,
  'the fund counts the loaded Protección');

-- Loading again inserts nothing and changes nothing.
set local role service_role;
select is((select sum(value::int)::int from jsonb_each_text(public.demo_data_load((select body from demo_plan)))), 0,
  'a second load inserts nothing');
reset role;
select is((select count(*)::int from public.reviews where profile_id = '10000000-0000-0000-0000-000000940001'), 1, 'no duplicates');

-- Rows that are not in the selection (a real review of the same profile, another profile) survive a reset, and so
-- does a conversation of a demo profile with a real account; what a demo account added during the presentation goes.
insert into public.reviews(id, profile_id, stars, comment) values
 ('34000000-0000-0000-0000-000000940099', '10000000-0000-0000-0000-000000940001', 2, 'Reseña ajena a la demo');
insert into public.conversations(id, profile_id, client_id, professional_id, name) values
 ('20000000-0000-0000-0000-000000940002', '10000000-0000-0000-0000-000000940001', '00000000-0000-0000-0000-000000940005',
  '00000000-0000-0000-0000-000000940001', 'Demo Uno');
insert into public.chat_messages(conversation_id, author_id, request_id, body) values
 ('20000000-0000-0000-0000-000000940001', '00000000-0000-0000-0000-000000940001', gen_random_uuid(), 'Escrito en la presentación');
insert into public.appointment_events(appointment_id, kind, actor_id, recipient_id) values
 ('30000000-0000-0000-0000-000000940001', 'review_published', '00000000-0000-0000-0000-000000940002', '00000000-0000-0000-0000-000000940001');

-- An upcoming confirmed visit of the Pro Asistente demo profile (as the plan brings for the next days) is asked about
-- two hours before; the reset removes it with its confirmation and its notices.
insert into public.appointments(id, conversation_id, profile_id, client_id, professional_id, request_id, problem,
  requested_start, requested_end, address, latitude, longitude, version, stage) values
 ('30000000-0000-0000-0000-000000940002', '20000000-0000-0000-0000-000000940001', '10000000-0000-0000-0000-000000940001',
  '00000000-0000-0000-0000-000000940002', '00000000-0000-0000-0000-000000940001', '30000000-0000-0000-0000-0000009400ab',
  'Grifo', now() + interval '100 minutes', now() + interval '160 minutes', 'Calle Prueba 1', 43.05, -5.95, 2, 'confirmed');
insert into public.appointment_proposals(id, appointment_id, author_id, version, request_id, scope, start_at, end_at,
  duration_minutes, amount_cents, status, decided_at) values
 ('31000000-0000-0000-0000-000000940002', '30000000-0000-0000-0000-000000940002', '00000000-0000-0000-0000-000000940001', 1,
  '31000000-0000-0000-0000-0000009400ab', 'Cambio de grifo', now() + interval '100 minutes', now() + interval '160 minutes',
  60, 5000, 'accepted', now());
insert into public.agenda_reservations(profile_id, professional_id, kind, during, appointment_id, proposal_id) values
 ('10000000-0000-0000-0000-000000940001', '00000000-0000-0000-0000-000000940001', 'appointment',
  tstzrange(now() + interval '100 minutes', now() + interval '160 minutes', '[)'),
  '30000000-0000-0000-0000-000000940002', '31000000-0000-0000-0000-000000940002');
select private.run_call_notices();

set local role authenticated;
select throws_ok($$select public.demo_data_reset((select body from demo_plan))$$, '42501', null, 'app accounts cannot reset');
reset role;
set local role service_role;
select lives_ok($$select public.demo_data_reset((select body from demo_selection))$$, 'the reset deletes locked rows too');
reset role;
select is((select count(*)::int from public.conversations where id = '20000000-0000-0000-0000-000000940001')
        + (select count(*)::int from public.warranty_claims where id = '35000000-0000-0000-0000-000000940001')
        + (select count(*)::int from private.review_sources where review_id = '34000000-0000-0000-0000-000000940001')
        + (select count(*)::int from private.search_appearances where profile_id = '10000000-0000-0000-0000-000000940001'), 0,
  'every listed row is gone');
select is((select count(*)::int from public.appointments where id = '30000000-0000-0000-0000-000000940002')
        + (select count(*)::int from public.visit_confirmations where appointment_id = '30000000-0000-0000-0000-000000940002')
        + (select count(*)::int from private.notices where source_id = '30000000-0000-0000-0000-000000940002'
             or payload->>'appointment_id' = '30000000-0000-0000-0000-000000940002'), 0,
  'an upcoming visit goes with its confirmation and notices');
select is((select count(*)::int from public.conversations where id = '20000000-0000-0000-0000-000000940002'), 1,
  'a conversation with a real account is never deleted');
select is((select owner_id from private.professional_profiles where id = '10000000-0000-0000-0000-000000940001'), null,
  'the profile goes back to the catalogue without an owner');
select is(private.profile_plan('10000000-0000-0000-0000-000000940001'), 'free', 'and without a plan');
select is((select (rating, review_count)::text from public.approved_profiles where profile_id = '10000000-0000-0000-0000-000000940001'),
  '(2.00,1)', 'the real review stays and the rating is recomputed');
select is((select owner_id from private.professional_profiles where id = '10000000-0000-0000-0000-000000940002'),
  '00000000-0000-0000-0000-000000940004'::uuid, 'other profiles are untouched');

select * from finish();
rollback;
