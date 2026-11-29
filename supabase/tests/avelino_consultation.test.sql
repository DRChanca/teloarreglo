-- Avelino (#105, decision #102): the database keeps the client's Consulta (one open at a time), its turns and the
-- daily limit of 20 messages. Claiming a message validates text, photos and limits and scrubs the client's private
-- data before the Edge Function sees it; only service_role saves a turn. Fixtures use the ...1050NN range.
begin;
create extension if not exists pgtap with schema extensions;
select plan(72);

insert into public.concejos(ine_code, name, boundary) values
 ('33950', 'Prueba Avelino', 'SRID=4326;MULTIPOLYGON(((-6.0 43.0,-5.9 43.0,-5.9 43.1,-6.0 43.1,-6.0 43.0)))'::extensions.geography);
insert into auth.users(id,email,email_confirmed_at) values
 ('00000000-0000-0000-0000-000000105001','avelino-client@example.org',now()),
 ('00000000-0000-0000-0000-000000105002','avelino-other@example.org',now()),
 ('00000000-0000-0000-0000-000000105003','avelino-homeless@example.org',now());
insert into public.account_names(user_id, name) values ('00000000-0000-0000-0000-000000105001', 'Lucía Fernández Prieto');
insert into public.contact_phones(user_id, phone) values ('00000000-0000-0000-0000-000000105001', '+34611222333');
insert into public.home_addresses(user_id, address, lat, lng, ine_code, source) values
 ('00000000-0000-0000-0000-000000105001', 'Calle Uría 12, 3ºB, Oviedo', 43.05, -5.95, '33950', 'pin'),
 ('00000000-0000-0000-0000-000000105002', 'Calle Mayor 1, Gijón', 43.05, -5.95, '33950', 'pin');

set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);

-- Claiming the first message opens the Consulta.
create temp table c1 on commit drop as
 select public.claim_avelino_message('20000000-0000-0000-0000-000000105001', 'Gotea el grifo de la cocina', '{}', 'v1') as r;
grant select on c1 to authenticated, service_role;
select is((select r->>'consultation_id' from c1), '20000000-0000-0000-0000-000000105001',
 'the first message opens the Consulta with the id the app chose');
select is((select (r->>'seq')::int from c1), 1, 'the first message is turn 1');
select is((select r->>'text' from c1), 'Gotea el grifo de la cocina', 'the text comes back');

select is((select (r->>'created')::boolean and (r->>'counted')::boolean from c1), true, 'the claim says it opened the Consulta and counted');
select is((select r->>'remaining' from c1), '19', 'one of the 20 messages of the day is used');
select is((select r->>'messages_remaining' from c1), '19', 'one of the 20 messages of the Consulta is used');
select is((select r->'context' from c1),
 jsonb_build_object('ine_code', '33950', 'concejo', 'Prueba Avelino', 'today', (now() at time zone 'Europe/Madrid')::date),
 'the context carries the concejo and today''s date in Madrid');
select is((select r->'history' from c1), '[]'::jsonb, 'a new Consulta has no history');
select ok((select r->'state' = 'null'::jsonb from c1), 'a new Consulta has no state');

-- Private tables: no direct access for clients.
select throws_ok($$select * from private.avelino_consultations$$, '42501', null, 'clients cannot read Consultas directly');
reset role;
select ok(not has_table_privilege('authenticated', 'private.avelino_turns', 'select,insert,update,delete')
 and not has_table_privilege('authenticated', 'private.avelino_claims', 'select,insert,update,delete')
 and not has_table_privilege('authenticated', 'private.avelino_consultations', 'select,insert,update,delete'),
 'clients have no privilege on the three private tables');
set local role authenticated;

-- Only service_role saves a turn.
select throws_ok($$select public.save_avelino_turn('20000000-0000-0000-0000-000000105001', 1, 'x', '{}', 'y', 'aclarando',
 null, null, '[]', true, null, '{}')$$, '42501', null, 'the client cannot save a turn');
reset role;
set local role service_role;
select is(public.save_avelino_turn('20000000-0000-0000-0000-000000105001', 1, 'Gotea el grifo de la cocina', '{}',
 '¿Desde cuándo gotea?', 'aclarando', null, null,
 '[{"role":"user","content":"Gotea el grifo"},{"role":"assistant","content":[{"type":"thinking","thinking":"secreto"},{"type":"text","text":"¿Desde cuándo?"}]}]',
 true, '{"input_tokens":10}', '{"phase":"aclarando","questions":1,"searches":0}')->>'seq', '1',
 'the Edge Function saves the whole exchange of turn 1');
select throws_ok($$select public.save_avelino_turn('20000000-0000-0000-0000-000000105001', 1, 'otra', '{}', 'y',
 'aclarando', null, null, '[]', true, null, '{}')$$, 'PT409', 'avelino_busy', 'a repeated turn number is refused as busy');
select throws_ok($$select public.save_avelino_turn('20000000-0000-0000-0000-000000105001', 2, 'otra', '{}', 'y',
 'pensando', null, null, '[]', true, null, '{}')$$, '22023', 'invalid_turn', 'an unknown phase is refused');
reset role;
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);

-- The next claim gets the raw history and the saved state; null uses the open Consulta.
create temp table c2 on commit drop as
 select public.claim_avelino_message(null, 'Soy lucía, vivo en Calle Uría 12 y mi móvil es el 611 22 23 33', null, 'v1') as r;
select is((select r->>'consultation_id' from c2), '20000000-0000-0000-0000-000000105001', 'without an id the open Consulta is used');
select is((select (r->>'seq')::int from c2), 2, 'the second message is turn 2');
select is((select jsonb_array_length(r->'history') from c2), 2, 'the raw history comes back as Claude returned it');
select is((select r->'history'->1->'content'->0->>'thinking' from c2), 'secreto', 'thinking blocks are resent unchanged');
select is((select r->'state' from c2), '{"phase":"aclarando","questions":1,"searches":0}'::jsonb,
 'the state saved with the last turn comes back');
select is((select r->>'text' from c2), 'Soy [nombre], vivo en [dirección] y mi móvil es el [teléfono]',
 'the text is scrubbed of the client''s name, address and phone');

-- Reading the open Consulta: visible turns, never the raw API messages.
create temp table seen on commit drop as select public.avelino_consultation() as r;
select is((select jsonb_array_length(r->'turns') from seen), 1, 'the open Consulta shows its saved turns');
select is((select r->'turns'->0->>'reply' from seen), '¿Desde cuándo gotea?', 'a turn shows Avelino''s reply');
select ok((select r::text not like '%api_messages%' and r::text not like '%secreto%' and r::text not like '%input_tokens%'
 and r::text not like '%questions%' from seen), 'the raw API messages, usage and server state never reach the app');
select is((select r->>'messages_remaining' from seen), '18', 'the Consulta says how many messages it has left');
select is((select jsonb_build_object('safety', t->'safety', 'trade', t->'trade', 'problem_type', t->'problem_type',
 'relaxed_min_rating', t->'relaxed_min_rating') from seen, jsonb_extract_path(r, 'turns', '0') t),
 '{"safety":null,"trade":null,"problem_type":null,"relaxed_min_rating":false}'::jsonb,
 'a turn saved without its view extras shows no safety box, trade or type and the minimum rating not relaxed');

-- Validation of the message.
select throws_ok($$select public.claim_avelino_message(null, '   ', '{}', 'v1')$$, '22023', 'invalid_message',
 'an empty message is refused');
select throws_ok(format($$select public.claim_avelino_message(null, %L, '{}', 'v1')$$, repeat('a', 2001)),
 '22023', 'invalid_message', 'a message over 2000 characters is refused');
select throws_ok($$select public.claim_avelino_message('20000000-0000-0000-0000-000000105002', 'Otro', '{}', 'v1')$$,
 '22023', 'avelino_consultation_open', 'a new Consulta cannot be opened while another is open');
select throws_ok($$select public.claim_avelino_message(null, 'Hola', '{}', 'v2')$$, '22023', 'avelino_prompt_changed',
 'a Consulta started with another prompt version must be closed first');
select is(public.avelino_quota()->>'remaining', '18', 'refused claims count nothing');

-- Button actions: a turn number and the history without counting.
create temp table b1 on commit drop as
 select public.claim_avelino_message('20000000-0000-0000-0000-000000105001', null, null, 'v1', false) as r;
select is((select (r->>'seq')::int from b1), 2, 'a button action gets the next turn number');
select is((select r->>'remaining' from b1), '18', 'a button action does not count against the day');
select throws_ok($$select public.claim_avelino_message(null, 'Hola', '{"x"}', 'v1', false)$$, '22023', 'invalid_photo',
 'a button action carries no photos');

-- Owner and home.
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105002","role":"authenticated"}',true);
select throws_ok($$select public.claim_avelino_message('20000000-0000-0000-0000-000000105001', 'Hola', '{}', 'v1')$$,
 '42501', 'permission_denied', 'another client cannot write in someone''s Consulta');
select ok(public.avelino_consultation() is null, 'another client sees no Consulta');
select throws_ok($$select public.claim_avelino_message(null, null, null, 'v1', false)$$, '22023',
 'avelino_consultation_required', 'a button action never opens a Consulta');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105003","role":"authenticated"}',true);
select throws_ok($$select public.claim_avelino_message(null, 'Hola', '{}', 'v1')$$, '22023', 'home_required',
 'without a home no message can be claimed');
reset role;
set local role anon;
select throws_ok($$select public.avelino_quota()$$, '42501', null, 'visitors have no Avelino');
reset role;

-- Photos: bucket and storage rules.
select is((select row(public, file_size_limit, allowed_mime_types)::text from storage.buckets where id = 'avelino-photos'),
 row(false, 2097152::bigint, array['image/jpeg', 'image/png'])::text, 'private bucket for JPEG/PNG up to 2 MiB');
select ok(not exists (select 1 from pg_policies where schemaname = 'storage' and tablename = 'objects'
 and policyname like 'avelino%' and cmd in ('UPDATE', 'DELETE')), 'photos can be neither modified nor deleted');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);
select ok(public.can_write_avelino_photo('00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105001.jpg'),
 'the owner uploads into his folder of the open Consulta');
select ok(not public.can_write_avelino_photo('00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105098/30000000-0000-0000-0000-000000105001.jpg'),
 'while a Consulta is open, no uploads into folders of other Consultas');
select ok(not public.can_write_avelino_photo('00000000-0000-0000-0000-000000105002/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105001.jpg'),
 'nobody uploads into another client''s folder');
select ok(not public.can_write_avelino_photo('00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/foto.gif'),
 'only {uid}/{consulta}/{uuid}.jpg|png paths');
reset role;
insert into storage.objects(bucket_id, name, metadata) values
 ('avelino-photos', '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105001.jpg', '{"mimetype":"image/jpeg","size":1000}'),
 ('avelino-photos', '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105002.png', '{"mimetype":"image/png","size":2000}'),
 ('avelino-photos', '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105003.png', '{"mimetype":"image/jpeg","size":2000}'),
 ('avelino-photos', '00000000-0000-0000-0000-000000105002/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105004.jpg', '{"mimetype":"image/jpeg","size":2000}');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);
select ok(not public.can_write_avelino_photo('00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105009.jpg'),
 'no more than 3 photos per Consulta reach the bucket');
select is((select count(*) from storage.objects where bucket_id = 'avelino-photos'), 3::bigint, 'the owner reads his photos');
select throws_ok($$select public.claim_avelino_message(null, 'Mira', array['00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105008.jpg'], 'v1')$$,
 '22023', 'invalid_photo', 'a photo that is not in the bucket is refused');
select throws_ok($$select public.claim_avelino_message(null, 'Mira', array['00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105003.png'], 'v1')$$,
 '22023', 'invalid_photo', 'a photo whose type does not match is refused');
select throws_ok($$select public.claim_avelino_message(null, 'Mira', array['00000000-0000-0000-0000-000000105002/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105004.jpg'], 'v1')$$,
 '22023', 'invalid_photo', 'a photo outside the owner''s folder is refused');
create temp table p1 on commit drop as
 select public.claim_avelino_message(null, 'Mira las fotos', array[
  '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105001.jpg',
  '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105002.png'], 'v1') as r;
select is((select r->>'photos_remaining' from p1), '1', 'two valid photos leave one for the Consulta');
reset role;
set local role service_role;
select lives_ok($$select public.save_avelino_turn('20000000-0000-0000-0000-000000105001', 2, 'Mira las fotos',
 array['00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105001.jpg',
  '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105002.png'],
 'Ya las veo', 'recomendando', '[{"profile_id":"10000000-0000-0000-0000-000000105001","position":1,"reason":"x"}]', null,
 '[]', true, null, '{"phase":"recomendando"}', p_safety => 'Cierra la llave de paso', p_trade => 'plumbing',
 p_problem_type => 'plumbing.leak', p_relaxed_min_rating => true)$$, 'a turn with photos and recommendations is saved');
select throws_ok($$select public.save_avelino_turn('20000000-0000-0000-0000-000000105001', 3, 'x', '{}', 'y',
 'recomendando', null, null, '[]', true, null, '{}', p_problem_type => 'plumbing.unknown')$$, '22023', 'invalid_turn',
 'a problem type outside the catalogue is refused');
reset role;
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);
select is((select jsonb_build_object('safety', t->'safety', 'trade', t->'trade', 'problem_type', t->'problem_type',
 'relaxed_min_rating', t->'relaxed_min_rating') from jsonb_extract_path(public.avelino_consultation(), 'turns', '1') t),
 '{"safety":"Cierra la llave de paso","trade":"plumbing","problem_type":"plumbing.leak","relaxed_min_rating":true}'::jsonb,
 'reloading the Consulta shows each turn''s safety box, trade, problem type and relaxed minimum rating');
select throws_ok($$select public.claim_avelino_message(null, 'Otra vez', array['00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105001.jpg'], 'v1')$$,
 '22023', 'avelino_photo_reused', 'a photo already sent in the Consulta cannot be reused');
reset role;
update storage.objects set metadata = '{"mimetype":"image/png","size":2097153}'
 where name like '%30000000-0000-0000-0000-000000105003.png';
insert into storage.objects(bucket_id, name, metadata) values
 ('avelino-photos', '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105005.jpg', '{"mimetype":"image/jpeg","size":1000}');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);
select throws_ok($$select public.claim_avelino_message(null, 'Mira', array['00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105003.png'], 'v1')$$,
 '22023', 'invalid_photo', 'a photo over 2 MiB is refused');
select throws_ok($$select public.claim_avelino_message(null, 'Mira', array[
  '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105005.jpg',
  '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105006.jpg'], 'v1')$$,
 '22023', 'invalid_photo', 'every photo must be in the bucket');
reset role;
insert into storage.objects(bucket_id, name, metadata) values
 ('avelino-photos', '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105006.jpg', '{"mimetype":"image/jpeg","size":1000}');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);
select throws_ok($$select public.claim_avelino_message(null, 'Mira', array[
  '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105005.jpg',
  '00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105006.jpg'], 'v1')$$,
 '22023', 'avelino_photo_limit', 'no more than 3 photos per Consulta');

-- 20 messages per Consulta: button actions still work after them.
reset role;
insert into private.avelino_claims(client_id, consultation_id)
 select '00000000-0000-0000-0000-000000105001', '20000000-0000-0000-0000-000000105001' from generate_series(1, 17);
update private.avelino_claims set created_at = created_at - interval '1 day';
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);
select throws_ok($$select public.claim_avelino_message(null, 'Una más', '{}', 'v1')$$, '22023', 'avelino_consultation_full',
 'the 21st message of a Consulta is refused');
select is((public.claim_avelino_message(null, null, null, 'v1', false)->>'seq')::int, 3,
 'a full Consulta still takes button actions');

-- 20 messages a day, Europe/Madrid.
select is(public.close_avelino_consultation(), '20000000-0000-0000-0000-000000105001'::uuid, '«Nueva consulta» closes the open one');
select ok(public.avelino_consultation() is null, 'after closing there is no open Consulta');
select ok(public.close_avelino_consultation() is null, 'closing with none open does nothing');
select throws_ok($$select public.claim_avelino_message('20000000-0000-0000-0000-000000105001', 'Hola', '{}', 'v1')$$,
 '22023', 'avelino_consultation_closed', 'a closed Consulta takes no more messages');
select ok(not public.can_write_avelino_photo('00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105001/30000000-0000-0000-0000-000000105007.jpg'),
 'no uploads into a closed Consulta');
select ok(public.can_write_avelino_photo('00000000-0000-0000-0000-000000105001/20000000-0000-0000-0000-000000105099/30000000-0000-0000-0000-000000105001.png'),
 'with none open, the owner uploads into the folder of the Consulta the app is about to open');
reset role;
update private.avelino_claims set created_at = now() where created_at < now() - interval '12 hours';
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);
select is(public.avelino_quota()->>'remaining', '0', 'after 20 messages today none remain');
select ok((public.avelino_quota()->>'resets_at')::timestamptz
 = (date_trunc('day', now() at time zone 'Europe/Madrid') + interval '1 day') at time zone 'Europe/Madrid',
 'the quota says the day restarts at midnight in Madrid');
select throws_ok($$select public.claim_avelino_message(null, 'Nuevo problema', '{}', 'v2')$$, 'PT429', 'avelino_daily_limit',
 'the 21st message of the day is refused');
select ok(public.avelino_consultation() is null, 'a refused first message opens no Consulta');
reset role;
update private.avelino_claims set created_at = created_at - interval '1 day';
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000105001","role":"authenticated"}',true);
create temp table n1 on commit drop as select public.claim_avelino_message(null, 'Nuevo problema', '{}', 'v2') as r;
select is((select (r->>'remaining')::int * 100 + (r->>'seq')::int from n1), 1901,
 'yesterday''s messages do not count today and the new Consulta starts at turn 1');
reset role;
select throws_ok($$insert into private.avelino_consultations(client_id, prompt_version)
 values ('00000000-0000-0000-0000-000000105001', 'v2')$$, '23505', null, 'one open Consulta per client');

select * from finish();
rollback;
