-- Demo data loader (#94, spec #90): writes and removes the reviewed plan printed by scripts/demo_data.py.
-- Only the service role (the script, with the key from .env) can call it; the app and visitors cannot.
-- The plan is past history: it is inserted as rows (the RPCs only accept future times), claims only profiles that
-- have no owner, never duplicates (fixed ids, on conflict do nothing) and creates no notices. The reset deletes the
-- conversations between demo accounts with all that hangs from them (notices included), and frees the claimed
-- profiles. The plan also brings a few confirmed visits in the next days (Pro Asistente, for the confirmación de
-- visita); the reset removes them like the rest.

-- Allowed tables, in insertion order. Anything else is refused.
create function private.demo_tables()
returns text[] language sql immutable set search_path = '' as $$
    select array['public.conversations', 'public.chat_messages', 'public.conversation_reads', 'public.appointments',
        'public.appointment_proposals', 'public.agenda_reservations', 'public.appointment_payments',
        'public.reviews', 'private.review_sources', 'public.incidents', 'public.warranty_claims',
        'public.warranty_claim_evidence', 'public.payment_movements', 'private.search_appearances'];
$$;
revoke all on function private.demo_tables() from public, anon, authenticated;

create function private.demo_check_tables(p_rows jsonb)
returns void language plpgsql immutable set search_path = '' as $$
begin
    if p_rows is null or jsonb_typeof(p_rows) <> 'object'
       or exists (select 1 from jsonb_object_keys(p_rows) k where k <> all (private.demo_tables())) then
        raise exception using errcode = '22023', message = 'table_not_allowed';
    end if;
end;
$$;
revoke all on function private.demo_check_tables(jsonb) from public, anon, authenticated;

create function private.demo_refresh_ratings(p_profiles uuid[])
returns void language sql security definer set search_path = '' as $$
    update public.approved_profiles p
       set rating = (select round(avg(r.stars), 2) from public.reviews r where r.profile_id = p.profile_id),
           review_count = (select count(*)::integer from public.reviews r where r.profile_id = p.profile_id)
     where p.profile_id = any(p_profiles);
$$;
revoke all on function private.demo_refresh_ratings(uuid[]) from public, anon, authenticated;

create function public.demo_data_load(p_plan jsonb)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    administrator uuid;
    plan jsonb := p_plan;
    owner jsonb;
    t text;
    rows jsonb;
    columns text;
    inserted integer;
    result jsonb := '{}'::jsonb;
    profiles uuid[];
begin
    perform private.demo_check_tables(plan->'rows');
    if coalesce(plan->>'administrator_placeholder', '') <> ''
       and strpos((plan->'rows')::text, plan->>'administrator_placeholder') > 0 then
        select a.user_id into administrator from private.administrators a join auth.users u on u.id = a.user_id
         order by u.created_at, a.user_id limit 1;
        if administrator is null then
            raise exception using errcode = 'PT409', message = 'administrator_required';
        end if;
        plan := replace((plan - 'administrator_placeholder')::text, plan->>'administrator_placeholder', administrator::text)::jsonb;
    end if;

    -- Claim only ownerless profiles (or the ones this plan already claimed). Profile 0 has an owner: never touched.
    for owner in select * from jsonb_array_elements(coalesce(plan->'owners', '[]')) loop
        update private.professional_profiles p set owner_id = (owner->>'owner_id')::uuid
         where p.id = (owner->>'profile_id')::uuid
           and (p.owner_id is null or p.owner_id = (owner->>'owner_id')::uuid)
           and exists (select 1 from auth.users u where u.id = (owner->>'owner_id')::uuid);
        if not found then
            raise exception using errcode = 'PT409', message = 'profile_unavailable';
        end if;
        profiles := profiles || (owner->>'profile_id')::uuid;
    end loop;
    if exists (select 1 from jsonb_array_elements(coalesce(plan->'plans', '[]')) p
               where (p->>'profile_id')::uuid <> all (coalesce(profiles, '{}'))) then
        raise exception using errcode = '22023', message = 'plan_without_owner';
    end if;
    insert into private.subscription_simulations as s(profile_id, plan)
    select (p->>'profile_id')::uuid, p->>'plan' from jsonb_array_elements(coalesce(plan->'plans', '[]')) p
    on conflict (profile_id) do update set plan = excluded.plan, updated_at = clock_timestamp()
      where s.plan is distinct from excluded.plan;

    -- Past messages notify nobody.
    alter table public.chat_messages disable trigger chat_messages_notice;
    foreach t in array private.demo_tables() loop
        rows := plan->'rows'->t;
        if rows is null or jsonb_array_length(rows) = 0 then
            continue;
        end if;
        select string_agg(quote_ident(k), ',') into columns from jsonb_object_keys(rows->0) k;
        execute format('insert into %s (%s) select %s from jsonb_populate_recordset(null::%s, $1) on conflict do nothing',
                       t, columns, columns, t) using rows;
        get diagnostics inserted = row_count;
        result := result || jsonb_build_object(t, inserted);
    end loop;
    alter table public.chat_messages enable trigger chat_messages_notice;

    -- The area trigger stamps the sharing time as "now"; history keeps when the appointment was confirmed.
    alter table public.appointments disable trigger appointments_area;
    update public.appointments a set location_shared_at = r.location_shared_at
      from jsonb_populate_recordset(null::public.appointments, coalesce(plan->'rows'->'public.appointments', '[]')) r
     where a.id = r.id and r.location_shared_at is not null and a.location_shared_at is distinct from r.location_shared_at;
    alter table public.appointments enable trigger appointments_area;

    perform private.demo_refresh_ratings(profiles);
    return result;
end;
$$;
revoke all on function public.demo_data_load(jsonb) from public, anon, authenticated;
grant execute on function public.demo_data_load(jsonb) to service_role;

-- Reset: the conversations between two demo accounts and everything that hangs from them (the plan's history and
-- what the demo accounts added during a presentation), the plan's search counters, and the claimed profiles back to
-- the catalogue. A conversation with any other account is never selected.
create function public.demo_data_reset(p_selection jsonb)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    accounts uuid[] := array(select (a->>'id')::uuid from jsonb_array_elements(coalesce(p_selection->'accounts', '[]')) a);
    conversations uuid[];
    appointments uuid[];
    result jsonb := '{}'::jsonb;
    deleted integer;
    owner jsonb;
    profiles uuid[];
begin
    select array_agg(c.id) into conversations from public.conversations c
     where c.client_id = any(accounts) and c.professional_id = any(accounts);
    select array_agg(a.id) into appointments from public.appointments a where a.conversation_id = any(conversations);
    -- The app may never rewrite or remove these rows; the demo reset removes exactly the ones of its conversations.
    alter table public.reviews disable trigger reviews_locked;
    alter table private.review_sources disable trigger review_sources_locked;
    alter table public.incidents disable trigger incidents_keep_history;
    alter table public.incident_evidence disable trigger incident_evidence_append_only;
    alter table public.warranty_claims disable trigger warranty_claims_keep;
    alter table public.warranty_claim_evidence disable trigger warranty_claim_evidence_append_only;

    delete from public.warranty_claim_evidence e using public.warranty_claims w
     where e.claim_id = w.id and w.appointment_id = any(appointments);
    delete from public.warranty_claim_evidence e using public.chat_messages m
     where e.message_id = m.id and m.conversation_id = any(conversations);
    delete from public.incident_evidence e using public.chat_messages m
     where e.message_id = m.id and m.conversation_id = any(conversations);
    delete from public.payment_movements m where m.appointment_id = any(appointments);
    get diagnostics deleted = row_count; result := result || jsonb_build_object('public.payment_movements', deleted);
    delete from public.warranty_claims w where w.appointment_id = any(appointments);
    get diagnostics deleted = row_count; result := result || jsonb_build_object('public.warranty_claims', deleted);
    delete from public.incident_evidence e using public.incidents i
     where e.incident_id = i.id and i.appointment_id = any(appointments);
    delete from public.incidents i where i.appointment_id = any(appointments);
    get diagnostics deleted = row_count; result := result || jsonb_build_object('public.incidents', deleted);
    with sources as (delete from private.review_sources s where s.appointment_id = any(appointments) returning s.review_id)
    delete from public.reviews r using sources where r.id = sources.review_id;
    get diagnostics deleted = row_count; result := result || jsonb_build_object('public.reviews', deleted);
    -- Notices about these conversations and appointments (messages, events, call notice and confirmación de visita of
    -- an upcoming visit) go too; their push deliveries cascade.
    delete from private.notices n where n.source_id = any(appointments)
        or n.payload->>'conversation_id' = any(conversations::text[])
        or n.payload->>'appointment_id' = any(appointments::text[]);
    delete from public.visit_confirmations v where v.appointment_id = any(appointments);
    delete from public.appointment_events e where e.appointment_id = any(appointments);
    delete from public.appointment_payments p where p.appointment_id = any(appointments);
    delete from public.agenda_reservations r where r.appointment_id = any(appointments);
    delete from public.appointment_changes c where c.appointment_id = any(appointments);
    delete from public.appointment_proposals p where p.appointment_id = any(appointments);
    delete from public.appointments a where a.id = any(appointments);
    get diagnostics deleted = row_count; result := result || jsonb_build_object('public.appointments', deleted);
    delete from private.assistant_drafts d where d.conversation_id = any(conversations);
    delete from private.chat_uploads u where u.conversation_id = any(conversations);
    delete from public.chat_messages m where m.conversation_id = any(conversations);
    get diagnostics deleted = row_count; result := result || jsonb_build_object('public.chat_messages', deleted);
    delete from public.conversations c where c.id = any(conversations);
    get diagnostics deleted = row_count; result := result || jsonb_build_object('public.conversations', deleted);

    alter table public.reviews enable trigger reviews_locked;
    alter table private.review_sources enable trigger review_sources_locked;
    alter table public.incidents enable trigger incidents_keep_history;
    alter table public.incident_evidence enable trigger incident_evidence_append_only;
    alter table public.warranty_claims enable trigger warranty_claims_keep;
    alter table public.warranty_claim_evidence enable trigger warranty_claim_evidence_append_only;

    -- Give each claimed profile back to the catalogue: no owner, no plan, no agenda, no demo search counters.
    for owner in select * from jsonb_array_elements(coalesce(p_selection->'owners', '[]')) loop
        update private.professional_profiles p set owner_id = null
         where p.id = (owner->>'profile_id')::uuid and p.owner_id = (owner->>'owner_id')::uuid
           and p.owner_id = any(accounts);
        if found then
            delete from public.availability_windows w where w.profile_id = (owner->>'profile_id')::uuid;
            delete from public.agenda_settings s where s.profile_id = (owner->>'profile_id')::uuid;
            delete from private.subscription_simulations s where s.profile_id = (owner->>'profile_id')::uuid;
            profiles := profiles || (owner->>'profile_id')::uuid;
        end if;
    end loop;
    delete from private.search_appearances s
     using jsonb_populate_recordset(null::private.search_appearances, coalesce(p_selection->'search_appearances', '[]')) k
     where (s.profile_id, s.day, s.trade) = (k.profile_id, k.day, k.trade) and s.profile_id = any(profiles);
    get diagnostics deleted = row_count; result := result || jsonb_build_object('private.search_appearances', deleted);
    perform private.demo_refresh_ratings(profiles);
    return result || jsonb_build_object('profiles', coalesce(cardinality(profiles), 0));
end;
$$;
revoke all on function public.demo_data_reset(jsonb) from public, anon, authenticated;
grant execute on function public.demo_data_reset(jsonb) to service_role;
