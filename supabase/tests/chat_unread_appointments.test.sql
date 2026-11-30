begin;
create extension if not exists pgtap with schema extensions;
select plan(6);
insert into auth.users(id,email,email_confirmed_at,raw_user_meta_data) values
 ('00000000-0000-0000-0000-000000004101','ua-client@example.org',now(),'{}'),
 ('00000000-0000-0000-0000-000000004102','ua-pro@example.org',now(),'{}');
insert into private.professional_profiles(id,owner_id) values
 ('10000000-0000-0000-0000-000000004101','00000000-0000-0000-0000-000000004102');
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone)
 values ('10000000-0000-0000-0000-000000004101','Fontanería UA','Public',array['plumbing'],array['Repairs'],'[]',array['es'],'000');
create function pg_temp.act(p uuid) returns void language sql as
 $$ select set_config('request.jwt.claims', json_build_object('sub',p,'role','authenticated')::text, true) $$;
create function pg_temp.count_for(p_client uuid) returns int language sql as
 $$ select (e->>'unread_count')::int from jsonb_array_elements(public.conversation_inbox()) e
     where e->>'client_id' = p_client::text $$;
grant execute on function pg_temp.act(uuid), pg_temp.count_for(uuid) to authenticated;
create temp table ids(conv uuid);
grant all on ids to authenticated;

set local role authenticated;
select pg_temp.act('00000000-0000-0000-0000-000000004101');
insert into ids select (public.open_conversation('10000000-0000-0000-0000-000000004101')->>'id')::uuid;
reset role;
-- Two appointment changes for the professional in that conversation, one for the client.
insert into private.notices(recipient_id, kind, source_id, payload) select '00000000-0000-0000-0000-000000004102',
 'appointment', gen_random_uuid(), jsonb_build_object('conversation_id', conv, 'event', 'rescheduled') from ids;
insert into private.notices(recipient_id, kind, source_id, payload) select '00000000-0000-0000-0000-000000004102',
 'appointment', gen_random_uuid(), jsonb_build_object('conversation_id', conv, 'event', 'cancelled') from ids;
insert into private.notices(recipient_id, kind, source_id, payload) select '00000000-0000-0000-0000-000000004101',
 'appointment', gen_random_uuid(), jsonb_build_object('conversation_id', conv, 'event', 'confirmed') from ids;

set local role authenticated;
select pg_temp.act('00000000-0000-0000-0000-000000004102');
select is(pg_temp.count_for('00000000-0000-0000-0000-000000004101'), 2, 'unseen appointment changes count in the chat');
select pg_temp.act('00000000-0000-0000-0000-000000004101');
select is(pg_temp.count_for('00000000-0000-0000-0000-000000004101'), 1, 'each account counts only its own changes');
select public.send_text((select conv from ids), '20000000-0000-0000-0000-000000004101', 'Hola');
select pg_temp.act('00000000-0000-0000-0000-000000004102');
select is(pg_temp.count_for('00000000-0000-0000-0000-000000004101'), 3, 'messages and changes add up');
select lives_ok($$select public.mark_conversation_read((select conv from ids))$$, 'opening the chat attends everything');
select is(pg_temp.count_for('00000000-0000-0000-0000-000000004101'), 0, 'the chat count drops to zero');
select pg_temp.act('00000000-0000-0000-0000-000000004101');
select is(pg_temp.count_for('00000000-0000-0000-0000-000000004101'), 1, 'the other account keeps its own change unseen');
reset role;
select * from finish();
rollback;
