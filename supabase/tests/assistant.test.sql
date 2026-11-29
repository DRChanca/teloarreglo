-- Asistente (#92): the server checks the plan and the limit of 30 drafts a day per professional before the Edge
-- Function asks Claude, and builds a context that never carries the client's address, contact phone or full name:
-- they are scrubbed from free text inside the database and never returned. Fixtures use the ...9203NN range.
begin;
create extension if not exists pgtap with schema extensions;
select plan(25);

insert into public.concejos(ine_code, name, boundary) values
 ('33930', 'Prueba Asistente', 'SRID=4326;MULTIPOLYGON(((-6.0 43.0,-5.9 43.0,-5.9 43.1,-6.0 43.1,-6.0 43.0)))'::extensions.geography);
insert into auth.users(id,email,email_confirmed_at) values
 ('00000000-0000-0000-0000-000000920301','assistant-pro@example.org',now()),
 ('00000000-0000-0000-0000-000000920302','assistant-client@example.org',now()),
 ('00000000-0000-0000-0000-000000920303','assistant-other@example.org',now());
insert into private.professional_profiles(id,owner_id,review_status,services,prices) values
 ('10000000-0000-0000-0000-000000920301','00000000-0000-0000-0000-000000920301','approved',
  array['Fugas y grifos'], '[{"service":"Cambio de grifo","price_cents":4500}]');
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone) values
 ('10000000-0000-0000-0000-000000920301','Fontanería Asistente','Ficticio',array['plumbing'],array['Fugas y grifos'],
  '[{"code":"33930","name":"Prueba Asistente"}]',array['es'],'+34 000 000 923');
insert into public.account_names(user_id, name) values ('00000000-0000-0000-0000-000000920302', 'Lucía Fernández Prieto');
insert into public.contact_phones(user_id, phone) values ('00000000-0000-0000-0000-000000920302', '+34611222333');
insert into public.home_addresses(user_id, address, lat, lng, source) values
 ('00000000-0000-0000-0000-000000920302', 'Calle Uría 12, 3ºB, Oviedo', 43.05, -5.95, 'pin');

set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920302","role":"authenticated"}',true);
create temp table conv on commit drop as
 select (public.open_conversation('10000000-0000-0000-0000-000000920301')->>'id')::uuid as id;
grant select on conv to authenticated;
select public.send_text((select id from conv), gen_random_uuid(), 'Hola, gotea el grifo de la cocina');
select public.request_appointment((select id from conv), '30000000-0000-0000-0000-000000920301', 'Grifo que gotea',
 '2030-01-15 08:00Z', '2030-01-15 09:00Z', 'Calle Uría 12, 3ºB, Oviedo', 43.05, -5.95);
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920301","role":"authenticated"}',true);
select public.send_text((select id from conv), gen_random_uuid(), '¿Me mandas una foto?');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920302","role":"authenticated"}',true);
select public.send_text((select id from conv), gen_random_uuid(),
 'Soy lucía, vivo en Calle Uría 12 y mi móvil es el 611 22 23 33');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920301","role":"authenticated"}',true);
select public.save_agenda(60, '[{"weekday":1,"start":"09:00","end":"14:00"},{"weekday":2,"start":"09:00","end":"14:00"},
 {"weekday":3,"start":"09:00","end":"14:00"},{"weekday":4,"start":"09:00","end":"14:00"},{"weekday":5,"start":"09:00","end":"14:00"},
 {"weekday":6,"start":"09:00","end":"14:00"},{"weekday":7,"start":"09:00","end":"14:00"}]');

-- Plan: Gratis and Pro have no Asistente.
select is(public.assistant_quota(), '{"available":false,"used":0,"limit":30,"remaining":0}'::jsonb,
 'Gratis: the quota says the Asistente is not available');
select throws_ok(format($$select public.claim_assistant_draft(%L, 'message')$$, (select id from conv)),
 '42501', 'assistant_plan_required', 'Gratis cannot ask for a draft');
select public.set_my_plan('pro');
select throws_ok(format($$select public.claim_assistant_draft(%L, 'message')$$, (select id from conv)),
 '42501', 'assistant_plan_required', 'Pro cannot ask for a draft');
select throws_ok(format($$select public.assistant_context(%L)$$, (select id from conv)),
 '42501', 'assistant_plan_required', 'Pro cannot read the Asistente context');
select public.set_my_plan('assistant');
select is(public.assistant_quota(), '{"available":true,"used":0,"limit":30,"remaining":30}'::jsonb,
 'Pro Asistente starts the day with 30 drafts');
select throws_ok(format($$select public.claim_assistant_draft(%L, 'letter')$$, (select id from conv)),
 '22023', 'invalid_choice', 'only message and proposal drafts exist');

-- Limit of 30 a day, counted on the server.
select is(public.claim_assistant_draft((select id from conv), 'message'), '{"used":1,"limit":30,"remaining":29}'::jsonb,
 'a draft counts against the day');
select public.claim_assistant_draft((select id from conv), case when n % 2 = 0 then 'message' else 'proposal' end)
 from generate_series(2, 30) n;
select is(public.assistant_quota()->>'remaining', '0', 'after 30 drafts none remain');
select throws_ok(format($$select public.claim_assistant_draft(%L, 'message')$$, (select id from conv)),
 'PT429', 'assistant_daily_limit', 'the 31st draft of the day is refused');
reset role;
update private.assistant_drafts set created_at = created_at - interval '1 day';
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920301","role":"authenticated"}',true);
select is(public.claim_assistant_draft((select id from conv), 'proposal')->>'remaining', '29',
 'yesterday''s drafts do not count today');

-- Only the professional of the conversation.
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920302","role":"authenticated"}',true);
select throws_ok(format($$select public.claim_assistant_draft(%L, 'message')$$, (select id from conv)),
 '42501', null, 'the client cannot ask for drafts');
select throws_ok(format($$select public.assistant_context(%L)$$, (select id from conv)),
 '42501', null, 'the client cannot read the Asistente context');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920303","role":"authenticated"}',true);
select throws_ok(format($$select public.assistant_context(%L)$$, (select id from conv)),
 '42501', null, 'an outsider cannot read the Asistente context');
reset role;
set local role anon;
select throws_ok(format($$select public.assistant_quota()$$), '42501', null, 'visitors have no Asistente');

-- Context: conversation, profile services and prices, 7 days of free agenda; no private data of the client.
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920301","role":"authenticated"}',true);
create temp table ctx on commit drop as select public.assistant_context((select id from conv)) as c;
select is((select jsonb_path_query_array(c, '$.context.messages[*].author') from ctx), '["client","professional","client"]'::jsonb,
 'the messages say who wrote them, not their names');
select is((select c->'context'->'messages'->0->>'text' from ctx), 'Hola, gotea el grifo de la cocina',
 'the messages carry their text');
select is((select c->'context'->'profile'->'prices' from ctx), '[{"service":"Cambio de grifo","price_cents":4500}]'::jsonb,
 'the profile prices are included');
select is((select c->'context'->'profile'->'services' from ctx), '["Fugas y grifos"]'::jsonb, 'the profile services are included');
select is((select c->'context'->'appointment'->>'problem' from ctx), 'Grifo que gotea', 'the requested job is included');
select ok((select jsonb_array_length(c->'context'->'agenda'->'free') between 1 and 7 from ctx),
 'free agenda slots within the next 7 days');
select ok((select bool_and((s->>'start')::timestamptz >= now() and (s->>'end')::timestamptz <= now() + interval '8 days')
  from ctx, jsonb_array_elements(c->'context'->'agenda'->'free') s), 'every free slot is in the coming week');
select ok((select (c->'context')::text not like '%Uría%' and (c->'context')::text not like '%611222333%'
  and (c->'context')::text not like '%Fernández%' and (c->'context')::text not like '%Lucía%' from ctx),
 'the context has no address, contact phone or client name');
select is((select c->'context'->'messages'->2->>'text' from ctx),
 'Soy [nombre], vivo en [dirección] y mi móvil es el [teléfono]',
 'what the client typed reaches the function already scrubbed of name, address and phone');
select ok((select not (c ? 'redact') from ctx), 'the private terms themselves never leave the database');
select ok((select c::text not like '%Uría%' and c::text not like '%611222333%' and c::text not like '%Fernández%'
  and c::text not like '%Prieto%' from ctx),
 'a Pro Asistente professional gets no address, contact phone or account name of the client anywhere in the answer');

select * from finish();
rollback;
