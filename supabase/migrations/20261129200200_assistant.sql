-- Asistente (#92, spec #90): drafts of chat replies and proposals for Pro Asistente, prepared by the Edge Function
-- `assistant-draft` with Claude. It never sends anything: the app puts the draft in the editable box or form.
--   * Plan and limit live here, on the server: only the professional of the conversation, on Pro Asistente
--     (private.plan_at_least), and 30 drafts per professional per day (Europe/Madrid). A draft counts when claimed, even
--     if Claude fails and the function returns a simulated one.
--   * assistant_context builds what may reach Claude: messages (author role, text, photo path), services and prices of
--     the profile, the requested job and the free agenda of the next 7 days. It never selects the address, the contact
--     phone or the client's name, and scrubs them (and anything that looks like a phone number) from the free text the
--     client typed (messages, problem) here, so they never leave the database to the caller.

create table private.assistant_drafts (
    id uuid primary key default gen_random_uuid(),
    profile_id uuid not null references private.professional_profiles(id) on delete cascade,
    conversation_id uuid not null references public.conversations(id),
    kind text not null check (kind in ('message', 'proposal')),
    created_at timestamptz not null default clock_timestamp()
);
create index assistant_drafts_profile_day on private.assistant_drafts(profile_id, created_at);
alter table private.assistant_drafts enable row level security;
revoke all on private.assistant_drafts from public, anon, authenticated;

create function private.assistant_daily_limit()
returns integer language sql immutable set search_path = '' as $$ select 30 $$;
revoke all on function private.assistant_daily_limit() from public, anon, authenticated;

create function private.assistant_used_today(p_profile uuid)
returns integer language sql stable security definer set search_path = '' as $$
    select count(*)::int from private.assistant_drafts d
     where d.profile_id = p_profile
       and d.created_at >= date_trunc('day', now() at time zone 'Europe/Madrid') at time zone 'Europe/Madrid';
$$;
revoke all on function private.assistant_used_today(uuid) from public, anon, authenticated;

-- The professional's profile for this conversation on Pro Asistente, or the matching error.
create function private.assistant_profile(p_conversation_id uuid)
returns uuid language plpgsql stable security definer set search_path = '' as $$
declare profile uuid;
begin
    if auth.uid() is null then raise exception using errcode = '42501', message = 'permission_denied'; end if;
    select c.profile_id into profile from public.conversations c
     where c.id = p_conversation_id and c.professional_id = auth.uid();
    if profile is null then raise exception using errcode = '42501', message = 'permission_denied'; end if;
    if not private.plan_at_least(profile, 'assistant') then
        raise exception using errcode = '42501', message = 'assistant_plan_required';
    end if;
    return profile;
end;
$$;
revoke all on function private.assistant_profile(uuid) from public, anon, authenticated;

-- For the «Borrador» button: whether the plan includes the Asistente and how many drafts remain today.
create function public.assistant_quota()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare profile uuid := private.own_profile(); used integer; available boolean;
begin
    available := private.plan_at_least(profile, 'assistant');
    used := private.assistant_used_today(profile);
    return jsonb_build_object('available', available, 'used', used, 'limit', private.assistant_daily_limit(),
        'remaining', case when available then greatest(private.assistant_daily_limit() - used, 0) else 0 end);
end;
$$;
revoke all on function public.assistant_quota() from public, anon, authenticated;
grant execute on function public.assistant_quota() to authenticated;

-- Called by the Edge Function with the professional's session before asking Claude.
create function public.claim_assistant_draft(p_conversation_id uuid, p_kind text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare profile uuid := private.assistant_profile(p_conversation_id); used integer;
begin
    if p_kind is null or p_kind not in ('message', 'proposal') then
        raise exception using errcode = '22023', message = 'invalid_choice';
    end if;
    -- Serialises the drafts of one professional so two at once cannot both take the last one.
    perform pg_advisory_xact_lock(hashtextextended('assistant_drafts:' || profile::text, 0));
    used := private.assistant_used_today(profile);
    if used >= private.assistant_daily_limit() then
        raise exception using errcode = 'PT429', message = 'assistant_daily_limit';
    end if;
    insert into private.assistant_drafts(profile_id, conversation_id, kind) values (profile, p_conversation_id, p_kind);
    return jsonb_build_object('used', used + 1, 'limit', private.assistant_daily_limit(),
        'remaining', private.assistant_daily_limit() - used - 1);
end;
$$;
revoke all on function public.claim_assistant_draft(uuid, text) from public, anon, authenticated;
grant execute on function public.claim_assistant_draft(uuid, text) to authenticated;

-- Free intervals of the agenda in the next 7 days: availability windows (09:00–19:00 when none is configured)
-- minus every reservation, from now on.
create function private.assistant_free_agenda(p_profile uuid)
returns jsonb language sql stable security definer set search_path = '' as $$
    with days as (
        select d::date as day from generate_series((now() at time zone 'Europe/Madrid')::date,
            (now() at time zone 'Europe/Madrid')::date + 6, interval '1 day') d
    ), windows as (
        select tstzrange((d.day + w.start_time) at time zone 'Europe/Madrid', (d.day + w.end_time) at time zone 'Europe/Madrid') as span
          from days d join public.availability_windows w
            on w.profile_id = p_profile and w.weekday = extract(isodow from d.day)
        union all
        select tstzrange((d.day + time '09:00') at time zone 'Europe/Madrid', (d.day + time '19:00') at time zone 'Europe/Madrid')
          from days d where not exists (select 1 from public.availability_windows w where w.profile_id = p_profile)
    ), open as (
        select coalesce(range_agg(span), '{}'::tstzmultirange) * tstzmultirange(tstzrange(now(), null)) as free from windows
    ), busy as (
        select coalesce(range_agg(r.during), '{}'::tstzmultirange) as taken
          from public.agenda_reservations r where r.profile_id = p_profile and upper(r.during) > now()
    )
    select coalesce(jsonb_agg(jsonb_build_object('start', lower(f), 'end', upper(f)) order by lower(f)), '[]'::jsonb)
      from open, busy, unnest(open.free - busy.taken) f
     where upper(f) - lower(f) >= interval '15 minutes';
$$;
revoke all on function private.assistant_free_agenda(uuid) from public, anon, authenticated;

-- Private terms of the client of a conversation (appointment and home address, its street, contact phone, account
-- name and its words), longest first, for private.assistant_scrub. Never returned to a caller.
create function private.assistant_private_terms(p_conversation_id uuid)
returns text[] language sql stable security definer set search_path = '' as $$
    with conv as (select c.client_id as client from public.conversations c where c.id = p_conversation_id)
    select coalesce(array_agg(t.term order by length(t.term) desc, t.term), '{}')
      from (select distinct btrim(term) as term from (
            select a.address as term from public.appointments a where a.conversation_id = p_conversation_id
            union all select h.address from public.home_addresses h, conv where h.user_id = conv.client
            union all select split_part(a.address, ',', 1) from public.appointments a where a.conversation_id = p_conversation_id
            union all select split_part(h.address, ',', 1) from public.home_addresses h, conv where h.user_id = conv.client
            union all select ph.phone from public.contact_phones ph, conv where ph.user_id = conv.client
            union all select right(ph.phone, 9) from public.contact_phones ph, conv where ph.user_id = conv.client
            union all select n.name from public.account_names n, conv where n.user_id = conv.client
            union all select part from public.account_names n, conv, regexp_split_to_table(n.name, '\s+') part
             where n.user_id = conv.client) raw) t
     where length(t.term) >= 3;
$$;
revoke all on function private.assistant_private_terms(uuid) from public, anon, authenticated;

-- Replaces every term (case-insensitive) by [teléfono], [dirección] or [nombre], then anything that looks like a phone
-- number (9 or more digits). Same rule as scrub() in the Edge Function, which applies it again as a second guard.
create function private.assistant_scrub(p_text text, p_terms text[])
returns text language plpgsql immutable set search_path = '' as $$
declare out text := p_text; term text;
begin
    if out is null then return null; end if;
    foreach term in array coalesce(p_terms, '{}') loop
        out := regexp_replace(out, regexp_replace(term, '([.*+?^${}()|\[\]\\])', '\\\1', 'g'),
            case when term ~ '^[+0-9[:space:]]+$' then '[teléfono]' when term ~ '[0-9]' then '[dirección]' else '[nombre]' end,
            'gi');
    end loop;
    return regexp_replace(out, '\+?[0-9]([[:space:].-]?[0-9]){8,}', '[teléfono]', 'g');
end;
$$;
revoke all on function private.assistant_scrub(text, text[]) from public, anon, authenticated;

create function public.assistant_context(p_conversation_id uuid)
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare profile uuid := private.assistant_profile(p_conversation_id); client uuid;
    terms text[] := private.assistant_private_terms(p_conversation_id);
begin
    select c.client_id into client from public.conversations c where c.id = p_conversation_id;
    return jsonb_build_object(
        'context', jsonb_build_object(
            'messages', coalesce((
                select jsonb_agg(jsonb_build_object(
                           'author', case when m.author_id = client then 'client' else 'professional' end,
                           'text', private.assistant_scrub(m.body, terms), 'at', m.created_at,
                           'photo', case when m.attachment_kind = 'photo' then m.attachment_path end)
                       order by m.created_at, m.id)
                  from (select * from public.chat_messages m where m.conversation_id = p_conversation_id
                         order by m.created_at desc, m.id desc limit 40) m), '[]'::jsonb),
            'profile', (
                select jsonb_build_object('name', a.name, 'trades', to_jsonb(a.trades),
                           'services', coalesce(to_jsonb(p.services), to_jsonb(a.services)),
                           'prices', coalesce(p.prices, a.prices))
                  from private.professional_profiles p join public.approved_profiles a on a.profile_id = p.id
                 where p.id = profile),
            'appointment', (
                select jsonb_build_object('problem', private.assistant_scrub(a.problem, terms),
                           'requested_start', a.requested_start, 'requested_end', a.requested_end, 'stage', a.stage)
                  from public.appointments a where a.conversation_id = p_conversation_id
                 order by a.created_at desc limit 1),
            'agenda', jsonb_build_object(
                'default_duration_minutes', (select s.default_duration_minutes from public.agenda_settings s where s.profile_id = profile),
                'free', private.assistant_free_agenda(profile))));
end;
$$;
revoke all on function public.assistant_context(uuid) from public, anon, authenticated;
grant execute on function public.assistant_context(uuid) to authenticated;
