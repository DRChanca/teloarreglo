-- Tipo de problema de una cita y experiencia en el problema (#104, decisiones #97 y #98).
-- request_appointment accepts an optional type from the fixed catalogue whose trade must be one of the profile's;
-- public.recommendation_facts (service role only) returns rating, reviews and experience for a list of profiles.
-- Fixtures use the ...1040NN range.
begin;
create extension if not exists pgtap with schema extensions;
select plan(19);

insert into public.concejos(ine_code, name, boundary) values
 ('33904', 'Prueba Tipo', 'SRID=4326;MULTIPOLYGON(((-6.0 43.0,-5.9 43.0,-5.9 43.1,-6.0 43.1,-6.0 43.0)))'::extensions.geography);
insert into auth.users(id,email,email_confirmed_at) values
 ('00000000-0000-0000-0000-000000104001','type-client@example.org',now()),
 ('00000000-0000-0000-0000-000000104002','type-pro-one@example.org',now()),
 ('00000000-0000-0000-0000-000000104003','type-pro-two@example.org',now());
insert into private.professional_profiles(id,owner_id) values
 ('10000000-0000-0000-0000-000000104001','00000000-0000-0000-0000-000000104002'),
 ('10000000-0000-0000-0000-000000104002','00000000-0000-0000-0000-000000104003'),
 ('10000000-0000-0000-0000-000000104003',null);
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone,rating,review_count) values
 ('10000000-0000-0000-0000-000000104001','Tipo Uno','Public',array['plumbing','electrical'],array['Repairs'],
  '[{"code":"33904","name":"Prueba Tipo"}]',array['es'],'000',4.00,9),
 ('10000000-0000-0000-0000-000000104002','Tipo Dos','Public',array['plumbing'],array['Repairs'],
  '[{"code":"33904","name":"Prueba Tipo"}]',array['es'],'000',4.20,5),
 ('10000000-0000-0000-0000-000000104003','Tipo Tres','Public',array['plumbing'],array['Repairs'],
  '[{"code":"33904","name":"Prueba Tipo"}]',array['es'],'000',null,0);

select ok('plumbing.leak' = any(private.problem_types()) and 'cleaning.upholstery' = any(private.problem_types()),
 'the catalogue holds oficio.tipo codes');
select is(cardinality(private.problem_types()), 25, 'the catalogue has the 25 types of the decision');
select is((select count(*)::int from unnest(private.problem_types()) t
           where split_part(t, '.', 1) <> all (array['plumbing','electrical','carpentry','painting','masonry','general','cleaning'])),
 0, 'every type belongs to a catalogue trade');

-- Request with a type -----------------------------------------------------------------------------------------
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000104001","role":"authenticated"}',true);
select ok(public.open_conversation('10000000-0000-0000-0000-000000104001') is not null, 'the client opens the chat');

select is(public.request_appointment((select id from public.conversations where name = 'Tipo Uno'), '30000000-0000-0000-0000-000000104001',
 'Gotea el sifón', '2030-01-15 10:00Z', '2030-01-15 12:00Z', 'Calle Uría 1', 43.05, -5.95)->>'problem_type',
 null, 'without a type the request works as before and stores no type');
select is(public.request_appointment((select id from public.conversations where name = 'Tipo Uno'), '30000000-0000-0000-0000-000000104002',
 'Gotea el sifón', '2030-01-16 10:00Z', '2030-01-16 12:00Z', 'Calle Uría 1', 43.05, -5.95, 'plumbing.leak')->>'problem_type',
 'plumbing.leak', 'a request may carry a type of one of the profile trades');
select is((select problem_type from public.appointments where request_id = '30000000-0000-0000-0000-000000104002'),
 'plumbing.leak', 'participants read the stored type');
select lives_ok($$select public.request_appointment((select id from public.conversations where name = 'Tipo Uno'), '30000000-0000-0000-0000-000000104003',
 'Salta el diferencial', '2030-01-17 10:00Z', '2030-01-17 12:00Z', 'Calle Uría 1', 43.05, -5.95, 'electrical.fault')$$,
 'any of the profile trades is accepted');
select throws_ok($$select public.request_appointment((select id from public.conversations where name = 'Tipo Uno'), '30000000-0000-0000-0000-000000104004',
 'Algo', '2030-01-18 10:00Z', '2030-01-18 12:00Z', 'Calle Uría 1', 43.05, -5.95, 'plumbing.unknown')$$,
 '22023', 'invalid_problem_type', 'a code outside the catalogue is refused');
select throws_ok($$select public.request_appointment((select id from public.conversations where name = 'Tipo Uno'), '30000000-0000-0000-0000-000000104005',
 'Pintar', '2030-01-18 10:00Z', '2030-01-18 12:00Z', 'Calle Uría 1', 43.05, -5.95, 'painting.rooms')$$,
 '22023', 'invalid_problem_type', 'a type whose trade the profile does not offer is refused');
select throws_ok($$select public.request_appointment((select id from public.conversations where name = 'Tipo Uno'), '30000000-0000-0000-0000-000000104002',
 'Gotea el sifón', '2030-01-16 10:00Z', '2030-01-16 12:00Z', 'Calle Uría 1', 43.05, -5.95, 'plumbing.drain')$$,
 '22023', 'retry_conflict', 'a retry with another type is a different request');
select throws_ok($$select public.request_appointment((select id from public.conversations where name = 'Tipo Uno'), '30000000-0000-0000-0000-000000104002',
 'Gotea el sifón', '2030-01-16 10:00Z', '2030-01-16 12:00Z', 'Calle Uría 1', 43.05, -5.95)$$,
 '22023', 'retry_conflict', 'a retry without the type is a different request');
select throws_ok($$select * from public.recommendation_facts(array['10000000-0000-0000-0000-000000104001'::uuid], 'plumbing.leak')$$,
 '42501', null, 'a client cannot read the recommendation facts');
reset role;

-- Experience: past history written as rows, as the demo loader does ---------------------------------------------
insert into public.conversations(id, profile_id, client_id, professional_id, name) values
 ('20000000-0000-0000-0000-000000104002','10000000-0000-0000-0000-000000104002','00000000-0000-0000-0000-000000104001',
  '00000000-0000-0000-0000-000000104003','Tipo Dos');
-- Profile one: 2 completed leaks count; another type, a done (unconfirmed) leak, a completed leak disputed as not
-- performed and a completed job without type do not. Profile two: 1 completed leak.
insert into public.appointments(id, conversation_id, profile_id, client_id, professional_id, request_id, problem,
    problem_type, requested_start, requested_end, address, latitude, longitude, version, stage,
    started_at, done_at, reminder_due_at, close_due_at, completed_at, completion)
select ('30000000-0000-0000-0000-0000001040' || k)::uuid, c.id, c.profile_id, c.client_id, c.professional_id,
       ('31000000-0000-0000-0000-0000001040' || k)::uuid, 'Trabajo pasado', t, '2026-10-03 10:00+02', '2026-10-03 11:00+02',
       'Calle Prueba 1', 43.05, -5.95, 5, s, '2026-10-03 10:00+02', '2026-10-03 11:00+02', '2026-10-04 11:00+02',
       '2026-10-05 11:00+02', case when s = 'completed' then timestamptz '2026-10-03 13:00+02' end,
       case when s = 'completed' then 'client_confirmed' end
from (values ('a1', '10000000-0000-0000-0000-000000104001', 'plumbing.leak', 'completed'),
             ('a2', '10000000-0000-0000-0000-000000104001', 'plumbing.leak', 'completed'),
             ('a3', '10000000-0000-0000-0000-000000104001', 'plumbing.drain', 'completed'),
             ('a4', '10000000-0000-0000-0000-000000104001', 'plumbing.leak', 'done'),
             ('a5', '10000000-0000-0000-0000-000000104001', 'plumbing.leak', 'completed'),
             ('a6', '10000000-0000-0000-0000-000000104001', null, 'completed'),
             ('b1', '10000000-0000-0000-0000-000000104002', 'plumbing.leak', 'completed')) v(k, p, t, s)
join public.conversations c on c.profile_id = v.p::uuid and c.client_id = '00000000-0000-0000-0000-000000104001';
insert into public.incidents(appointment_id, opened_by, request_id, kind, description, appointment_stage, blocks_delivery)
 values ('30000000-0000-0000-0000-0000001040a5', '00000000-0000-0000-0000-000000104001',
  '50000000-0000-0000-0000-0000001040a5', 'not_performed', 'No vino', 'completed', false);

select throws_ok($$insert into public.appointments(id, conversation_id, profile_id, client_id, professional_id, request_id,
    problem, problem_type, requested_start, requested_end, address, latitude, longitude)
  select '30000000-0000-0000-0000-0000001040ff', id, profile_id, client_id, professional_id,
    '31000000-0000-0000-0000-0000001040ff', 'x', 'plumbing.other', '2030-02-01 10:00Z', '2030-02-01 11:00Z', 'c', 43.05, -5.95
  from public.conversations where id = '20000000-0000-0000-0000-000000104002'$$,
 '23514', null, 'the column only admits catalogue codes');

set local role service_role;
create temporary table facts on commit drop as
 select * from public.recommendation_facts(array['10000000-0000-0000-0000-000000104001',
   '10000000-0000-0000-0000-000000104002', '10000000-0000-0000-0000-000000104003']::uuid[], 'plumbing.leak');
select results_eq($$select profile_id::text, rating, review_count, experience from facts order by profile_id$$,
 $$values ('10000000-0000-0000-0000-000000104001', 4.00::numeric, 9, 2),
          ('10000000-0000-0000-0000-000000104002', 4.20::numeric, 5, 1),
          ('10000000-0000-0000-0000-000000104003', null::numeric, 0, 0)$$,
 'experience counts only completed jobs of that type whose review eligibility is enabled');
select is((select experience from public.recommendation_facts(array['10000000-0000-0000-0000-000000104001'::uuid],
 'plumbing.drain')), 1, 'each type counts on its own');
select is((select sum(experience)::int from public.recommendation_facts(array['10000000-0000-0000-0000-000000104001',
 '10000000-0000-0000-0000-000000104002']::uuid[], null)), 0, 'with a null type the experience is 0');
select is((select count(*)::int from public.recommendation_facts(array['10000000-0000-0000-0000-000000104001',
 '10000000-0000-0000-0000-000000104001', '10000000-0000-0000-0000-0000001040ee']::uuid[], 'plumbing.leak')), 1,
 'one row per approved profile asked for; repeated or unknown ids add nothing');
select throws_ok($$select * from public.recommendation_facts(array['10000000-0000-0000-0000-000000104001'::uuid], 'plumbing.other')$$,
 '22023', 'invalid_problem_type', 'an unknown type is refused');
reset role;

select * from finish();
rollback;
