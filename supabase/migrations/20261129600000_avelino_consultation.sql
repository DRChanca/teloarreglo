-- Avelino (#105, decision #102, spec #103): the client's Consulta with Avelino lives on the server. The Edge Function
-- `avelino` claims each message with the client's session, asks Claude and saves the whole exchange (as Claude returned
-- it) with service_role; the history is resent unchanged on the next turn. Same pattern as the Asistente drafts.
--   * Tables in private, no grants to clients: only the security definer RPCs below touch them. Neither the
--     professional nor the administrator sees Consultas.
--   * One open Consulta per client; it closes with «Nueva consulta» (or when the Edge Function finds an older prompt
--     version) and is kept. It takes 20 messages at most.
--   * 20 messages a day per client (Europe/Madrid), counted when claimed even if Claude fails. Button actions that do
--     not call Claude (choose, date, second rejection) claim with p_counts = false: they get a turn number and the
--     history but count nothing.
--   * The server's state between turns (phase, questions and searches used, profiles shown and their p1…pN map,
--     chosen ones, date and slot) is a jsonb saved with each turn; the last turn's state is the current one.
--   * Photos: private bucket avelino-photos, path {uid}/{consultation_id}/{uuid}.jpg|png, JPEG/PNG up to 2 MiB,
--     3 per Consulta, written and read only by their owner, never updated or deleted.

create table private.avelino_consultations (
    id uuid primary key default gen_random_uuid(),
    client_id uuid not null references auth.users(id) on delete cascade,
    ine_code text references public.concejos(ine_code),
    prompt_version text not null check (length(prompt_version) between 1 and 100),
    created_at timestamptz not null default clock_timestamp(),
    closed_at timestamptz
);
create unique index avelino_consultations_one_open on private.avelino_consultations(client_id) where closed_at is null;
alter table private.avelino_consultations enable row level security;
revoke all on private.avelino_consultations from public, anon, authenticated;

create table private.avelino_turns (
    consultation_id uuid not null references private.avelino_consultations(id) on delete cascade,
    seq integer not null check (seq >= 1),
    client_text text check (length(client_text) <= 2000),
    photo_paths text[] not null default '{}' check (cardinality(photo_paths) <= 3),
    reply text not null check (length(reply) <= 4000),
    phase text not null check (phase in
        ('saludo', 'aclarando', 'recomendando', 'fecha', 'preparada', 'sin_resultados', 'fuera_de_oficio', 'derivada')),
    recommendations jsonb check (recommendations is null or jsonb_typeof(recommendations) = 'array'),
    request jsonb check (request is null or jsonb_typeof(request) = 'object'),
    api_messages jsonb not null check (jsonb_typeof(api_messages) = 'array'),
    simulated boolean not null,
    usage jsonb check (usage is null or jsonb_typeof(usage) = 'object'),
    state jsonb not null check (jsonb_typeof(state) = 'object'),
    created_at timestamptz not null default clock_timestamp(),
    primary key (consultation_id, seq)
);
alter table private.avelino_turns enable row level security;
revoke all on private.avelino_turns from public, anon, authenticated;

create table private.avelino_claims (
    id uuid primary key default gen_random_uuid(),
    client_id uuid not null references auth.users(id) on delete cascade,
    consultation_id uuid not null references private.avelino_consultations(id) on delete cascade,
    created_at timestamptz not null default clock_timestamp()
);
create index avelino_claims_client_day on private.avelino_claims(client_id, created_at);
create index avelino_claims_consultation on private.avelino_claims(consultation_id);
alter table private.avelino_claims enable row level security;
revoke all on private.avelino_claims from public, anon, authenticated;

create function private.avelino_daily_limit()
returns integer language sql immutable set search_path = '' as $$ select 20 $$;
create function private.avelino_consultation_limit()
returns integer language sql immutable set search_path = '' as $$ select 20 $$;
create function private.avelino_photo_limit()
returns integer language sql immutable set search_path = '' as $$ select 3 $$;
revoke all on function private.avelino_daily_limit(), private.avelino_consultation_limit(),
    private.avelino_photo_limit() from public, anon, authenticated;

create function private.avelino_used_today(p_client uuid)
returns integer language sql stable security definer set search_path = '' as $$
    select count(*)::int from private.avelino_claims c
     where c.client_id = p_client
       and c.created_at >= date_trunc('day', now() at time zone 'Europe/Madrid') at time zone 'Europe/Madrid';
$$;
revoke all on function private.avelino_used_today(uuid) from public, anon, authenticated;

-- Private terms of a client (home address, its street, contact phone, account name and its words), longest first, for
-- private.assistant_scrub. Never returned to a caller.
create function private.avelino_private_terms(p_client uuid)
returns text[] language sql stable security definer set search_path = '' as $$
    select coalesce(array_agg(t.term order by length(t.term) desc, t.term), '{}')
      from (select distinct btrim(term) as term from (
            select h.address as term from public.home_addresses h where h.user_id = p_client
            union all select split_part(h.address, ',', 1) from public.home_addresses h where h.user_id = p_client
            union all select ph.phone from public.contact_phones ph where ph.user_id = p_client
            union all select right(ph.phone, 9) from public.contact_phones ph where ph.user_id = p_client
            union all select n.name from public.account_names n where n.user_id = p_client
            union all select part from public.account_names n, regexp_split_to_table(n.name, '\s+') part
             where n.user_id = p_client) raw) t
     where length(t.term) >= 3;
$$;
revoke all on function private.avelino_private_terms(uuid) from public, anon, authenticated;

create function private.avelino_photos_used(p_consultation_id uuid)
returns integer language sql stable security definer set search_path = '' as $$
    select coalesce(sum(cardinality(t.photo_paths)), 0)::int from private.avelino_turns t
     where t.consultation_id = p_consultation_id;
$$;
create function private.avelino_messages_used(p_consultation_id uuid)
returns integer language sql stable security definer set search_path = '' as $$
    select count(*)::int from private.avelino_claims c where c.consultation_id = p_consultation_id;
$$;
revoke all on function private.avelino_photos_used(uuid), private.avelino_messages_used(uuid)
    from public, anon, authenticated;

-- For the counter on the screen: messages left today and when the day restarts.
create function public.avelino_quota()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare used integer;
begin
    perform public.current_account();
    used := private.avelino_used_today(auth.uid());
    return jsonb_build_object('used', used, 'limit', private.avelino_daily_limit(),
        'remaining', greatest(private.avelino_daily_limit() - used, 0),
        'resets_at', (date_trunc('day', now() at time zone 'Europe/Madrid') + interval '1 day') at time zone 'Europe/Madrid');
end;
$$;

-- Called by the Edge Function with the client's session before each turn.
--   p_consultation_id: the open Consulta, or the id the app chose for a new one (its photos are already uploaded under
--   that id); null uses the open one or opens a new one. p_counts = false is for button actions that do not call
--   Claude: no text needed, no photos, nothing counted, and it never opens a Consulta.
-- Returns the turn number to save, what remains, the scrubbed text, the raw history (`history`: every saved api_messages, in
-- order), the state saved with the last turn and the context (concejo and today's date in Europe/Madrid).
create function public.claim_avelino_message(
    p_consultation_id uuid, p_text text, p_photos text[], p_prompt_version text, p_counts boolean default true)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    actor uuid;
    counts boolean := coalesce(p_counts, true);
    version text := btrim(p_prompt_version);
    clean text := nullif(btrim(p_text), '');
    photos text[] := coalesce(p_photos, '{}');
    consultation private.avelino_consultations;
    created boolean := false;
    used integer;
    messages_used integer;
    photos_used integer;
    photo text;
    next_seq integer;
begin
    perform public.current_account();
    actor := auth.uid();
    if not exists (select 1 from public.home_addresses h where h.user_id = actor) then
        raise exception using errcode = '22023', message = 'home_required';
    end if;
    if version is null or length(version) not between 1 and 100 then
        raise exception using errcode = '22023', message = 'invalid_prompt_version';
    end if;
    if (counts and clean is null) or length(clean) > 2000 then
        raise exception using errcode = '22023', message = 'invalid_message';
    end if;
    if not counts and cardinality(photos) > 0 then
        raise exception using errcode = '22023', message = 'invalid_photo';
    end if;

    -- Serialises the claims of one client: opening the Consulta and taking the last message of the day.
    perform pg_advisory_xact_lock(hashtextextended('avelino:' || actor::text, 0));
    if p_consultation_id is not null then
        select * into consultation from private.avelino_consultations c where c.id = p_consultation_id;
        if consultation.client_id <> actor then
            raise exception using errcode = '42501', message = 'permission_denied';
        elsif consultation.closed_at is not null then
            raise exception using errcode = '22023', message = 'avelino_consultation_closed';
        end if;
    end if;
    if consultation.id is null then
        select * into consultation from private.avelino_consultations c where c.client_id = actor and c.closed_at is null;
        if consultation.id is not null and p_consultation_id is not null then
            raise exception using errcode = '22023', message = 'avelino_consultation_open';
        elsif consultation.id is null and not counts then
            raise exception using errcode = '22023', message = 'avelino_consultation_required';
        elsif consultation.id is null then
            insert into private.avelino_consultations(id, client_id, ine_code, prompt_version)
                select coalesce(p_consultation_id, gen_random_uuid()), actor, h.ine_code, version
                  from public.home_addresses h where h.user_id = actor
                returning * into consultation;
            created := true;
        end if;
    end if;
    if consultation.prompt_version <> version then
        raise exception using errcode = '22023', message = 'avelino_prompt_changed';
    end if;

    messages_used := private.avelino_messages_used(consultation.id);
    if counts and messages_used >= private.avelino_consultation_limit() then
        raise exception using errcode = '22023', message = 'avelino_consultation_full';
    end if;

    photos_used := private.avelino_photos_used(consultation.id);
    if (select count(distinct p) from unnest(photos) p) <> cardinality(photos) then
        raise exception using errcode = '22023', message = 'invalid_photo';
    end if;
    foreach photo in array photos loop
        if photo is null or photo !~ ('^' || actor::text || '/' || consultation.id::text
                || '/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.(jpg|png)$')
            or not exists (select 1 from storage.objects o
                where o.bucket_id = 'avelino-photos' and o.name = photo
                  and o.metadata->>'mimetype' = case when photo like '%.png' then 'image/png' else 'image/jpeg' end
                  and case when o.metadata->>'size' ~ '^[0-9]+$' then (o.metadata->>'size')::bigint end
                      between 1 and 2097152) then
            raise exception using errcode = '22023', message = 'invalid_photo';
        end if;
        if exists (select 1 from private.avelino_turns t
                    where t.consultation_id = consultation.id and photo = any(t.photo_paths)) then
            raise exception using errcode = '22023', message = 'avelino_photo_reused';
        end if;
    end loop;
    if photos_used + cardinality(photos) > private.avelino_photo_limit() then
        raise exception using errcode = '22023', message = 'avelino_photo_limit';
    end if;

    used := private.avelino_used_today(actor);
    if counts then
        if used >= private.avelino_daily_limit() then
            raise exception using errcode = 'PT429', message = 'avelino_daily_limit';
        end if;
        insert into private.avelino_claims(client_id, consultation_id) values (actor, consultation.id);
        used := used + 1;
        messages_used := messages_used + 1;
    end if;

    select coalesce(max(t.seq), 0) + 1 into next_seq from private.avelino_turns t where t.consultation_id = consultation.id;
    return jsonb_build_object(
        'consultation_id', consultation.id, 'created', created, 'seq', next_seq, 'counted', counts,
        'text', private.assistant_scrub(clean, private.avelino_private_terms(actor)), 'photos', to_jsonb(photos),
        'used', used, 'limit', private.avelino_daily_limit(),
        'remaining', greatest(private.avelino_daily_limit() - used, 0),
        'messages_remaining', greatest(private.avelino_consultation_limit() - messages_used, 0),
        'photos_remaining', private.avelino_photo_limit() - photos_used - cardinality(photos),
        'prompt_version', consultation.prompt_version,
        'state', (select t.state from private.avelino_turns t where t.consultation_id = consultation.id
                   order by t.seq desc limit 1),
        'history', coalesce((select jsonb_agg(m.message order by t.seq, m.ord)
                                from private.avelino_turns t,
                                     jsonb_array_elements(t.api_messages) with ordinality m(message, ord)
                               where t.consultation_id = consultation.id), '[]'::jsonb),
        'context', jsonb_build_object('ine_code', consultation.ine_code,
            'concejo', (select c.name from public.concejos c where c.ine_code = consultation.ine_code),
            'today', (now() at time zone 'Europe/Madrid')::date));
end;
$$;

-- Saves a whole exchange, only from the Edge Function (service_role). The turn number must be the next one: a turn
-- that lost the race against another one of the same Consulta is refused as busy.
create function public.save_avelino_turn(
    p_consultation_id uuid, p_seq integer, p_client_text text, p_photo_paths text[], p_reply text, p_phase text,
    p_recommendations jsonb, p_request jsonb, p_api_messages jsonb, p_simulated boolean, p_usage jsonb, p_state jsonb)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare consultation private.avelino_consultations; next_seq integer; saved private.avelino_turns;
begin
    select * into consultation from private.avelino_consultations c where c.id = p_consultation_id for update;
    if consultation.id is null then
        raise exception using errcode = '22023', message = 'avelino_consultation_required';
    elsif consultation.closed_at is not null then
        raise exception using errcode = '22023', message = 'avelino_consultation_closed';
    end if;
    select coalesce(max(t.seq), 0) + 1 into next_seq from private.avelino_turns t where t.consultation_id = p_consultation_id;
    if p_seq is distinct from next_seq then
        raise exception using errcode = 'PT409', message = 'avelino_busy';
    end if;
    begin
        insert into private.avelino_turns(consultation_id, seq, client_text, photo_paths, reply, phase,
                recommendations, request, api_messages, simulated, usage, state)
            values (p_consultation_id, p_seq, p_client_text, coalesce(p_photo_paths, '{}'), p_reply, p_phase,
                p_recommendations, p_request, p_api_messages, p_simulated, p_usage, p_state)
            returning * into saved;
    exception
        when unique_violation then raise exception using errcode = 'PT409', message = 'avelino_busy';
        when check_violation or not_null_violation then
            raise exception using errcode = '22023', message = 'invalid_turn';
    end;
    return jsonb_build_object('consultation_id', saved.consultation_id, 'seq', saved.seq, 'created_at', saved.created_at);
end;
$$;

-- The open Consulta as the client sees it: visible turns, never api_messages, usage or the server state. Null when the
-- client has none open.
create function public.avelino_consultation()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare consultation private.avelino_consultations;
begin
    perform public.current_account();
    select * into consultation from private.avelino_consultations c where c.client_id = auth.uid() and c.closed_at is null;
    if consultation.id is null then return null; end if;
    return jsonb_build_object('id', consultation.id, 'created_at', consultation.created_at,
        'messages_remaining', greatest(private.avelino_consultation_limit()
            - private.avelino_messages_used(consultation.id), 0),
        'photos_remaining', private.avelino_photo_limit() - private.avelino_photos_used(consultation.id),
        'turns', coalesce((select jsonb_agg(jsonb_build_object('seq', t.seq, 'client_text', t.client_text,
                    'photo_paths', to_jsonb(t.photo_paths), 'reply', t.reply, 'phase', t.phase,
                    'recommendations', t.recommendations, 'request', t.request, 'simulated', t.simulated,
                    'created_at', t.created_at) order by t.seq)
              from private.avelino_turns t where t.consultation_id = consultation.id), '[]'::jsonb));
end;
$$;

-- «Nueva consulta», and what the Edge Function calls when the prompt version changed. Returns the closed id, or null.
create function public.close_avelino_consultation()
returns uuid language plpgsql security definer set search_path = '' as $$
declare closed uuid;
begin
    perform public.current_account();
    update private.avelino_consultations c set closed_at = clock_timestamp()
     where c.client_id = auth.uid() and c.closed_at is null
    returning c.id into closed;
    return closed;
end;
$$;

-- Storage: the owner uploads into {uid}/{consultation_id}/{uuid}.jpg|png of his open Consulta or, when he has none
-- open, of the one the app is about to open; 3 objects per Consulta at most.
create function public.can_write_avelino_photo(p_path text)
returns boolean language sql stable security definer set search_path = '' as $$
    select auth.uid() is not null
       and p_path ~ ('^' || auth.uid()::text
           || '/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}'
           || '/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.(jpg|png)$')
       and (exists (select 1 from private.avelino_consultations c
                     where c.id::text = split_part(p_path, '/', 2) and c.client_id = auth.uid() and c.closed_at is null)
            or not exists (select 1 from private.avelino_consultations c
                     where c.id::text = split_part(p_path, '/', 2)
                        or (c.client_id = auth.uid() and c.closed_at is null)))
       and (select count(*) from storage.objects o where o.bucket_id = 'avelino-photos'
            and o.name like split_part(p_path, '/', 1) || '/' || split_part(p_path, '/', 2) || '/%')
           < private.avelino_photo_limit();
$$;

revoke all on function public.avelino_quota(), public.claim_avelino_message(uuid, text, text[], text, boolean),
    public.avelino_consultation(), public.close_avelino_consultation(), public.can_write_avelino_photo(text),
    public.save_avelino_turn(uuid, integer, text, text[], text, text, jsonb, jsonb, jsonb, boolean, jsonb, jsonb)
    from public, anon, authenticated;
grant execute on function public.avelino_quota(), public.claim_avelino_message(uuid, text, text[], text, boolean),
    public.avelino_consultation(), public.close_avelino_consultation(), public.can_write_avelino_photo(text)
    to authenticated;
grant execute on function
    public.save_avelino_turn(uuid, integer, text, text[], text, text, jsonb, jsonb, jsonb, boolean, jsonb, jsonb)
    to service_role;

insert into storage.buckets(id, name, public, file_size_limit, allowed_mime_types)
    values ('avelino-photos', 'avelino-photos', false, 2097152, array['image/jpeg', 'image/png']);
create policy avelino_photo_insert on storage.objects for insert to authenticated
    with check (bucket_id = 'avelino-photos' and public.can_write_avelino_photo(name));
create policy avelino_photo_read on storage.objects for select to authenticated
    using (bucket_id = 'avelino-photos' and (storage.foldername(name))[1] = auth.uid()::text);
-- No update/delete policy: the photos of a Consulta stay as they were sent.
