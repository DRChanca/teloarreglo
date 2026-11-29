-- Confirmación de visita (#92): two hours before a confirmed appointment of a Pro Asistente professional (or on the
-- next run if confirmed with less margin) the client gets «¿Estarás en casa?»; a change of time asks again for the
-- new start. «Sí» before T−1 h replaces the call notice with «El cliente confirmó»; otherwise the call notice goes as
-- always. Gratis and Pro keep the call notice unchanged. Same clock as the call notice (private.run_call_notices).
-- Fixtures use the ...9204NN range; as in call_notices, time is simulated by moving each reservation relative to now().
begin;
create extension if not exists pgtap with schema extensions;
select plan(31);

insert into public.concejos(ine_code, name, boundary) values
 ('33931', 'Prueba Visita', 'SRID=4326;MULTIPOLYGON(((-6.0 43.0,-5.9 43.0,-5.9 43.1,-6.0 43.1,-6.0 43.0)))'::extensions.geography);
insert into auth.users(id,email,email_confirmed_at) values
 ('00000000-0000-0000-0000-000000920401','visit-client@example.org',now()),
 ('00000000-0000-0000-0000-000000920402','visit-assistant@example.org',now()),
 ('00000000-0000-0000-0000-000000920403','visit-pro@example.org',now()),
 ('00000000-0000-0000-0000-000000920404','visit-outsider@example.org',now());
insert into private.professional_profiles(id,owner_id) values
 ('10000000-0000-0000-0000-000000920402','00000000-0000-0000-0000-000000920402'),
 ('10000000-0000-0000-0000-000000920403','00000000-0000-0000-0000-000000920403');
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone) values
 ('10000000-0000-0000-0000-000000920402','Visit assistant','Public',array['plumbing'],array['Repairs'],
  '[{"code":"33931","name":"Prueba Visita"}]',array['es'],'+34600000000'),
 ('10000000-0000-0000-0000-000000920403','Visit pro','Public',array['plumbing'],array['Repairs'],
  '[{"code":"33931","name":"Prueba Visita"}]',array['es'],'+34600000001');
insert into private.subscription_simulations(profile_id, plan) values
 ('10000000-0000-0000-0000-000000920402','assistant'), ('10000000-0000-0000-0000-000000920403','pro');

-- Appointments 1..7 with the Pro Asistente professional, 8 with the Pro one. All confirmed.
set local role authenticated;
create function pg_temp.pro_of(n int) returns text language sql as $$
 select case when n = 8 then '03' else '02' end $$;
grant execute on function pg_temp.pro_of(int) to authenticated;
create function pg_temp.as_user(p text) returns void language sql as $$
 select set_config('request.jwt.claims', json_build_object('sub', '00000000-0000-0000-0000-0000009204' || p, 'role', 'authenticated')::text, true) $$;
grant execute on function pg_temp.as_user(text) to authenticated;
create function pg_temp.book(n int) returns void language plpgsql as $$
declare conv uuid; appt uuid;
begin
    perform pg_temp.as_user('01');
    conv := (public.open_conversation(('10000000-0000-0000-0000-0000009204' || pg_temp.pro_of(n))::uuid)->>'id')::uuid;
    appt := (public.request_appointment(conv, ('30000000-0000-0000-0000-00000092040' || n)::uuid, 'Job ' || n,
        '2030-01-15 08:00Z', '2030-01-15 09:00Z', 'Calle A 1', 43.05, -5.95)->>'id')::uuid;
    perform pg_temp.as_user(pg_temp.pro_of(n));
    perform public.propose_appointment(appt, 1, ('40000000-0000-0000-0000-00000092040' || n)::uuid, 'Scope ' || n,
        '2030-01-15 08:00Z'::timestamptz + (n - 1) * interval '30 minutes', 30, 8500, null, true, true);
    perform pg_temp.as_user('01');
    perform public.confirm_proposal((select id from public.appointment_proposals where scope = 'Scope ' || n),
        ('50000000-0000-0000-0000-00000092040' || n)::uuid, 'direct');
end $$;
grant execute on function pg_temp.book(int) to authenticated;
select pg_temp.book(n) from generate_series(1, 8) n;
reset role;

create temp table ids on commit drop as select n, a.id from generate_series(1, 8) n
 join public.appointments a on a.request_id = ('30000000-0000-0000-0000-00000092040' || n)::uuid;
grant select on ids to authenticated;
create function pg_temp.id(p int) returns uuid language sql as $$ select id from ids where n = p $$;
grant execute on function pg_temp.id(int) to authenticated;
create function pg_temp.starts_in(p int, p_minutes int) returns void language sql as $$
 update public.agenda_reservations set during = tstzrange(now() + make_interval(mins => p_minutes),
   now() + make_interval(mins => p_minutes + 1), '[)') where appointment_id = pg_temp.id(p) $$;
-- Lets p_minutes pass for one appointment: its start and everything recorded about it come p_minutes closer.
create function pg_temp.elapse(p int, p_minutes int) returns void language sql as $$
 update public.agenda_reservations set during = tstzrange(lower(during) - make_interval(mins => p_minutes),
   upper(during) - make_interval(mins => p_minutes), '[)') where appointment_id = pg_temp.id(p);
 update public.visit_confirmations set starts_at = starts_at - make_interval(mins => p_minutes),
   asked_at = asked_at - make_interval(mins => p_minutes), answered_at = answered_at - make_interval(mins => p_minutes)
  where appointment_id = pg_temp.id(p);
 update private.notices set payload = jsonb_set(payload, '{starts_at}',
   to_jsonb((payload->>'starts_at')::timestamptz - make_interval(mins => p_minutes)))
  where source_id = pg_temp.id(p) and payload ? 'starts_at' $$;
create function pg_temp.notices(p int, p_kind text) returns integer language sql as $$
 select count(*)::integer from private.notices where kind = p_kind and source_id = pg_temp.id(p) $$;
create function pg_temp.answer(p int, p_answer text) returns jsonb language sql as $$
 select pg_temp.as_user('01'); select public.answer_visit_confirmation(pg_temp.id(p), p_answer) $$;
grant execute on function pg_temp.answer(int, text) to authenticated;

-- Two hours before, not earlier.
select pg_temp.starts_in(1, 121);
select private.run_call_notices();
select is(pg_temp.notices(1, 'visit_confirmation'), 0, 'nothing more than two hours before the start');
select pg_temp.starts_in(1, 120);
select pg_temp.starts_in(8, 100);
select private.run_call_notices();
select is((select recipient_id::text from private.notices where kind = 'visit_confirmation' and source_id = pg_temp.id(1)),
 '00000000-0000-0000-0000-000000920401', 'at two hours the client is asked «¿Estarás en casa?»');
select is((select payload from private.notices where kind = 'visit_confirmation' and source_id = pg_temp.id(1)),
 jsonb_build_object('appointment_id', pg_temp.id(1),
   'conversation_id', (select conversation_id from public.appointments where id = pg_temp.id(1)),
   'starts_at', now() + interval '120 minutes'), 'the payload holds identifiers and the start it asks about');
select is((select answer from public.visit_confirmations where appointment_id = pg_temp.id(1)), null,
 'the confirmation waits for an answer');
select is(pg_temp.notices(8, 'visit_confirmation'), 0, 'a Pro professional has no visit confirmation');
select private.run_call_notices();
select is(pg_temp.notices(1, 'visit_confirmation'), 1, 'a repeated run does not ask twice');

-- Answers: only the client, only the three choices, only while asked.
select throws_ok(format($$select pg_temp.answer(%s, 'maybe')$$, 1), '22023', 'invalid_choice', 'only yes, late or reschedule');
set local role authenticated;
select pg_temp.as_user('02');
select throws_ok(format($$select public.answer_visit_confirmation(%L, 'yes')$$, pg_temp.id(1)), '42501', null,
 'the professional cannot answer for the client');
reset role;
select throws_ok(format($$select pg_temp.answer(%s, 'yes')$$, 2), 'PT409', 'visit_confirmation_unavailable',
 'nothing to answer before being asked');
select is(pg_temp.answer(1, 'yes')->>'answer', 'yes', 'the client answers «Sí»');

-- «Sí» before T−1 h: «El cliente confirmó» instead of the call notice.
select pg_temp.elapse(1, 60);
select pg_temp.starts_in(8, 60);
select private.run_call_notices();
select is(pg_temp.notices(1, 'call_client'), 0, '«Sí» in time: no call notice');
select is((select recipient_id::text from private.notices where kind = 'client_confirmed' and source_id = pg_temp.id(1)),
 '00000000-0000-0000-0000-000000920402', '«Sí» in time: the professional gets «El cliente confirmó»');
select is(pg_temp.notices(8, 'call_client'), 1, 'Pro: the call notice goes as always');
select is(pg_temp.notices(8, 'client_confirmed'), 0, 'Pro: never «El cliente confirmó»');
select private.run_call_notices();
select is(pg_temp.notices(1, 'client_confirmed'), 1, 'a repeated run does not duplicate «El cliente confirmó»');

-- No answer, «Llego tarde» or «Sí» after T−1 h: the call notice goes.
select pg_temp.starts_in(3, 110);
select pg_temp.starts_in(4, 105);
select pg_temp.starts_in(5, 100);
select private.run_call_notices();
select pg_temp.answer(4, 'late');
select pg_temp.answer(5, 'yes');
reset role;
update public.visit_confirmations set answered_at = starts_at - interval '30 minutes' where appointment_id = pg_temp.id(5);
select pg_temp.elapse(3, 51);
select pg_temp.elapse(4, 47);
select pg_temp.elapse(5, 43);
select private.run_call_notices();
select is(pg_temp.notices(3, 'call_client'), 1, 'no answer: the call notice goes');
select is(pg_temp.notices(4, 'call_client'), 1, '«Llego tarde»: the call notice goes');
select is(pg_temp.notices(5, 'call_client'), 1, '«Sí» after T−1 h: the call notice goes');
select is(pg_temp.notices(3, 'client_confirmed') + pg_temp.notices(4, 'client_confirmed') + pg_temp.notices(5, 'client_confirmed'),
 0, 'only a «Sí» in time replaces the call notice');

-- The professional sees the answer in the appointment; outsiders see nothing.
set local role authenticated;
select pg_temp.as_user('02');
select is((select answer from public.visit_confirmations where appointment_id = pg_temp.id(4)), 'late',
 'the professional sees «Llego tarde» in the appointment');
select pg_temp.as_user('04');
select is((select count(*)::int from public.visit_confirmations where appointment_id = pg_temp.id(4)), 0,
 'an outsider sees no confirmation');
reset role;

-- Confirmed with less than two hours left: asked on the next run.
select pg_temp.starts_in(2, 90);
select private.run_call_notices();
select is(pg_temp.notices(2, 'visit_confirmation'), 1, 'confirmed within two hours: asked on the next run');

-- A change of time clears the answer and asks again for the new start.
select pg_temp.starts_in(6, 100);
select private.run_call_notices();
select pg_temp.answer(6, 'yes');
reset role;
select pg_temp.starts_in(6, 115);
set local role authenticated;
select pg_temp.as_user('02');
select is((select count(*)::int from public.visit_confirmations where appointment_id = pg_temp.id(6)), 0,
 'after a new start the professional no longer sees the old answer');
reset role;
select throws_ok(format($$select pg_temp.answer(%s, 'yes')$$, 6), 'PT409', 'visit_confirmation_unavailable',
 'the question about the old start can no longer be answered');
select private.run_call_notices();
select is((select (payload->>'starts_at')::timestamptz from private.notices where kind = 'visit_confirmation' and source_id = pg_temp.id(6)),
 now() + interval '115 minutes', 'the client is asked again for the new start');
select is((select answer from public.visit_confirmations where appointment_id = pg_temp.id(6)), null,
 'the new question waits for a new answer');
select is(pg_temp.answer(6, 'reschedule')->>'answer', 'reschedule', '«Cambiar hora» is kept for the professional to see');

-- A professional who leaves Pro Asistente (story 29): the confirmation stops at once. A pending question can no longer
-- be answered, a «Sí» already given no longer replaces the call notice, and no new question is asked.
select pg_temp.starts_in(7, 100);
select private.run_call_notices();
select pg_temp.answer(2, 'yes');
reset role;
update private.subscription_simulations set plan = 'pro' where profile_id = '10000000-0000-0000-0000-000000920402';
select throws_ok(format($$select pg_temp.answer(%s, 'yes')$$, 7), 'PT409', 'visit_confirmation_unavailable',
 'after leaving Pro Asistente the pending question can no longer be answered');
reset role;
select pg_temp.elapse(2, 40);
select private.run_call_notices();
select is(pg_temp.notices(2, 'call_client'), 1, 'after leaving Pro Asistente an earlier «Sí» no longer stops the call notice');
select is(pg_temp.notices(2, 'client_confirmed'), 0, 'after leaving Pro Asistente no «El cliente confirmó»');
select pg_temp.starts_in(7, 110);
select private.run_call_notices();
select is((select (payload->>'starts_at')::timestamptz from private.notices where kind = 'visit_confirmation' and source_id = pg_temp.id(7)),
 now() + interval '100 minutes', 'without Pro Asistente when it is due, no new confirmation');

select * from finish();
rollback;
