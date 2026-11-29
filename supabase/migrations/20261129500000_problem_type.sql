-- Tipo de problema de una cita y experiencia en el problema (#104; decisiones #97 y #98).
-- 1. Fixed catalogue of oficio.tipo codes. This function is the only SQL list; the Avelino Edge Function and
--    Android (labels) keep a copy of the same codes. No "other" value.
-- 2. appointments.problem_type: optional, checked against the catalogue. Only Avelino fills it; manual and older
--    appointments stay null and never count.
-- 3. request_appointment takes an optional p_problem_type; refused (invalid_problem_type) when it is not in the
--    catalogue or its trade is not one of the profile's. Without it everything works as before.
-- 4. public.recommendation_facts (service role only): rating, reviews and experience of a list of profiles for a type.

-- 1. Catalogue ----------------------------------------------------------------------------------------------------
create function private.problem_types()
returns text[] language sql immutable set search_path = '' as $$
    select array[
        -- Fontanería
        'plumbing.leak',            -- Fugas y tuberías
        'plumbing.toilet',          -- Cisternas y sanitarios
        'plumbing.water_heater',    -- Calentador y agua caliente
        'plumbing.drain',           -- Atascos y desagües
        -- Electricidad
        'electrical.fault',         -- Averías y saltos del diferencial
        'electrical.lighting',      -- Iluminación
        'electrical.panel',         -- Cuadro e instalación
        -- Carpintería
        'carpentry.doors',          -- Puertas y ajustes
        'carpentry.furniture',      -- Armarios y muebles a medida
        'carpentry.wood_floor',     -- Suelos de madera
        -- Pintura
        'painting.rooms',           -- Pintar estancias
        'painting.damp',            -- Humedades y manchas
        'painting.textured_walls',  -- Gotelé y alisado
        'painting.varnish',         -- Barnizado
        -- Albañilería
        'masonry.bathroom',         -- Reforma de baño
        'masonry.tiles',            -- Azulejos
        'masonry.cracks',           -- Grietas y paredes
        'masonry.small_works',      -- Pequeños trabajos de obra
        -- Mantenimiento general
        'general.assembly',         -- Montaje y colgado
        'general.blinds',           -- Persianas
        'general.sealing',          -- Sellados y grifería
        -- Limpieza
        'cleaning.post_construction', -- Fin de obra
        'cleaning.windows',         -- Cristales y exteriores
        'cleaning.deep',            -- Vivienda a fondo
        'cleaning.upholstery'       -- Tapicerías y alfombras
    ]::text[];
$$;
revoke all on function private.problem_types() from public, anon, authenticated;

-- 2. Column -------------------------------------------------------------------------------------------------------
alter table public.appointments add column problem_type text
    constraint appointments_problem_type_check
    check (problem_type is null or problem_type = any(private.problem_types()));
-- Readable by the participants like the problem text (request_appointment already returns it).
grant select (problem_type) on public.appointments to authenticated;

-- 3. Request with an optional type --------------------------------------------------------------------------------
-- Same body as 20261125000100_work_zone_informs.sql plus the type. The old 8-argument signature is dropped so that
-- PostgREST resolves both calls (with and without p_problem_type) to this one.
drop function public.request_appointment(uuid, uuid, text, timestamptz, timestamptz, text,
    double precision, double precision);
create function public.request_appointment(
    p_conversation_id uuid, p_request_id uuid, p_problem text,
    p_start timestamptz, p_end timestamptz, p_address text,
    p_lat double precision, p_lng double precision, p_problem_type text default null)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    conv public.conversations;
    result public.appointments;
begin
    perform public.current_account();
    select * into conv from public.conversations c where c.id = p_conversation_id;
    if conv.id is null or conv.client_id <> actor then
        raise exception using errcode = '42501', message = 'permission_denied';
    end if;
    if p_request_id is null or p_problem is null or length(btrim(p_problem)) not between 1 and 2000
       or p_address is null or length(btrim(p_address)) not between 1 and 300
       or p_start is null or p_end is null or p_end <= p_start or p_end - p_start > interval '24 hours'
       or p_lat is null or p_lng is null or p_lat not between -90 and 90 or p_lng not between -180 and 180 then
        raise exception using errcode = '22023', message = 'invalid_appointment';
    end if;
    if p_problem_type is not null and (p_problem_type <> all (private.problem_types())
       or not exists (select 1 from public.approved_profiles p
                      where p.profile_id = conv.profile_id and split_part(p_problem_type, '.', 1) = any(p.trades))) then
        raise exception using errcode = '22023', message = 'invalid_problem_type';
    end if;
    select * into result from public.appointments a where a.client_id = actor and a.request_id = p_request_id;
    if result.id is not null then
        if result.conversation_id <> p_conversation_id or result.problem <> btrim(p_problem)
           or result.requested_start <> p_start or result.requested_end <> p_end
           or result.address <> btrim(p_address) or result.latitude <> p_lat or result.longitude <> p_lng
           or result.problem_type is distinct from p_problem_type then
            raise exception using errcode = '22023', message = 'retry_conflict';
        end if;
        return to_jsonb(result);
    end if;
    if p_start <= now() then
        raise exception using errcode = '22023', message = 'invalid_appointment';
    end if;
    -- Anywhere in Asturias (in or within 250 m of a concejo); the work zone only informs (ADR 0001).
    if not private.point_in_area(p_lat, p_lng) then
        raise exception using errcode = '22023', message = 'outside_area';
    end if;
    insert into public.appointments(conversation_id, profile_id, client_id, professional_id, request_id,
        problem, problem_type, requested_start, requested_end, address, latitude, longitude)
      values (conv.id, conv.profile_id, actor, conv.professional_id, p_request_id,
        btrim(p_problem), p_problem_type, p_start, p_end, btrim(p_address), p_lat, p_lng)
      returning * into result;
    insert into public.appointment_events(appointment_id, kind, actor_id, recipient_id)
      values (result.id, 'requested', actor, conv.professional_id);
    return to_jsonb(result);
end;
$$;
revoke all on function public.request_appointment(uuid, uuid, text, timestamptz, timestamptz, text,
    double precision, double precision, text) from public, anon;
grant execute on function public.request_appointment(uuid, uuid, text, timestamptz, timestamptz, text,
    double precision, double precision, text) to authenticated;

-- 4. Recommendation facts -------------------------------------------------------------------------------------------
-- One row per approved profile in p_profile_ids (repeated or unknown ids add nothing). Experiencia en el problema =
-- appointments of the profile with that type, completed and with review eligibility 'enabled'; no time window.
-- With a null type the experience is 0 for everyone. The score is computed by recommend() in the Edge Function.
create function public.recommendation_facts(p_profile_ids uuid[], p_problem_type text)
returns table (profile_id uuid, rating numeric, review_count integer, experience integer)
language plpgsql stable security definer set search_path = ''
as $$
begin
    if p_problem_type is not null and p_problem_type <> all (private.problem_types()) then
        raise exception using errcode = '22023', message = 'invalid_problem_type';
    end if;
    return query
    select p.profile_id, p.rating, p.review_count,
           (select count(*)::integer from public.appointments a
             where a.profile_id = p.profile_id and a.problem_type = p_problem_type and a.stage = 'completed'
               and private.review_eligibility(a.id) = 'enabled')
    from public.approved_profiles p
    where p.profile_id = any(p_profile_ids)
    order by p.profile_id;
end;
$$;
revoke all on function public.recommendation_facts(uuid[], text) from public, anon, authenticated;
grant execute on function public.recommendation_facts(uuid[], text) to service_role;
