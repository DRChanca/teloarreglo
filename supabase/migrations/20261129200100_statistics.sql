-- Estadísticas (Pro) and Analíticas del negocio (Pro Asistente) (#92, spec #90). Two reads of the caller's own profile;
-- each refuses with its own error when the plan does not reach (the app paints the skeleton from the plan, not from
-- the error). Figures only: never addresses, phones, names or client identities.
--   * Appearances in searches: a daily counter per profile and trade that the search Edge Function increments for
--     every profile it lists. It keeps no searcher, position, place or time beyond the day.
--   * The zone median of the response time uses the same calculation as «Tiempo de respuesta» (#76): the per-profile
--     median is factored out of private.response_band without changing its result.

create table private.search_appearances (
    profile_id uuid not null references private.professional_profiles(id) on delete cascade,
    day date not null,
    trade text not null default '',  -- '' when the search had no trade filter
    appearances integer not null default 0 check (appearances >= 0),
    primary key (profile_id, day, trade)
);
alter table private.search_appearances enable row level security;
revoke all on private.search_appearances from public, anon, authenticated;

-- Server-only, called by search-professionals after ranking. A profile listed twice in one search counts once.
create function public.record_search_appearances(p_profile_ids uuid[], p_trade text default null)
returns integer language plpgsql security definer set search_path = '' as $$
declare counted integer;
begin
    insert into private.search_appearances as s(profile_id, day, trade, appearances)
    select distinct p.id, (now() at time zone 'Europe/Madrid')::date, coalesce(p_trade, ''), 1
      from unnest(coalesce(p_profile_ids, '{}')) as ids(id)
      join private.professional_profiles p on p.id = ids.id
    on conflict (profile_id, day, trade) do update set appearances = s.appearances + 1;
    get diagnostics counted = row_count;
    return counted;
end;
$$;
revoke all on function public.record_search_appearances(uuid[], text) from public, anon, authenticated;
grant execute on function public.record_search_appearances(uuid[], text) to service_role;

-- Same rule as before (#76), now returning the median seconds; null without data.
create function private.response_median_seconds(p_profile_id uuid)
returns double precision language sql stable security definer set search_path = ''
as $$
    with waits as (
        select first_msg.created_at as asked_at,
            case
                when reply.created_at is not null
                    then least(extract(epoch from reply.created_at - first_msg.created_at), 86400)
                when now() - first_msg.created_at >= interval '24 hours' then 86401
            end as wait_s
        from public.conversations c
        cross join lateral (
            select m.author_id, m.created_at from public.chat_messages m
            where m.conversation_id = c.id order by m.created_at, m.id limit 1
        ) first_msg
        cross join lateral (
            select min(m.created_at) as created_at from public.chat_messages m
            where m.conversation_id = c.id and m.author_id = c.professional_id
        ) reply
        where c.profile_id = p_profile_id and first_msg.author_id = c.client_id
    ), recent as (
        select wait_s from waits where wait_s is not null order by asked_at desc limit 10
    )
    select percentile_cont(0.5) within group (order by wait_s) from recent;
$$;
revoke all on function private.response_median_seconds(uuid) from public, anon, authenticated;

create function private.response_band_of(p_median_s double precision)
returns text language sql immutable set search_path = '' as $$
    select case
        when p_median_s is null then null
        when p_median_s <= 300 then 'instant'
        when p_median_s <= 1800 then 'under_30m'
        when p_median_s <= 3600 then 'under_1h'
        when p_median_s <= 10800 then 'under_3h'
        when p_median_s <= 86400 then 'same_day'
        else 'over_day'
    end;
$$;
revoke all on function private.response_band_of(double precision) from public, anon, authenticated;

create or replace function private.response_band(p_profile_id uuid)
returns text language sql stable security definer set search_path = ''
as $$ select private.response_band_of(private.response_median_seconds(p_profile_id)); $$;
revoke all on function private.response_band(uuid) from public, anon, authenticated;

-- The caller's professional profile, or the usual errors.
create function private.own_profile()
returns uuid language plpgsql stable security definer set search_path = '' as $$
declare profile uuid;
begin
    if auth.uid() is null then raise exception using errcode = '42501', message = 'permission_denied'; end if;
    select p.id into profile from private.professional_profiles p where p.owner_id = auth.uid();
    if profile is null then raise exception using errcode = '42501', message = 'professional_profile_required'; end if;
    return profile;
end;
$$;
revoke all on function private.own_profile() from public, anon, authenticated;

-- Appointments that count as agreed: confirmed or later (never pending or cancelled), at their current start.
create function private.agreed_appointments(p_profile uuid)
returns table (appointment_id uuid, conversation_id uuid, starts_at timestamptz)
language sql stable security definer set search_path = '' as $$
    select a.id, a.conversation_id, lower(r.during)
      from public.appointments a join public.agenda_reservations r on r.appointment_id = a.id
     where a.profile_id = p_profile and a.stage in ('confirmed', 'started', 'done', 'completed');
$$;
revoke all on function private.agreed_appointments(uuid) from public, anon, authenticated;

create function public.my_statistics()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare
    profile uuid := private.own_profile();
    month_start timestamptz := date_trunc('month', now() at time zone 'Europe/Madrid') at time zone 'Europe/Madrid';
begin
    if not private.plan_at_least(profile, 'pro') then
        raise exception using errcode = '42501', message = 'statistics_plan_required';
    end if;
    return jsonb_build_object(
        'month', to_char(now() at time zone 'Europe/Madrid', 'YYYY-MM'),
        'search_appearances', (select coalesce(sum(s.appearances), 0)::int from private.search_appearances s
                                where s.profile_id = profile and s.day >= (month_start at time zone 'Europe/Madrid')::date),
        'new_conversations', (select count(*)::int from public.conversations c
                               where c.profile_id = profile and c.created_at >= month_start),
        'appointments', (select count(*)::int from private.agreed_appointments(profile) g
                          where g.starts_at >= month_start and g.starts_at < month_start + interval '1 month'));
end;
$$;
revoke all on function public.my_statistics() from public, anon, authenticated;
grant execute on function public.my_statistics() to authenticated;

-- Six calendar months ending with the current one (Europe/Madrid). Integrated payment counts the work actually paid
-- through the app net of refunds (paid - refunded, work only, never Protección); direct agreements count the agreed
-- amount, which the app never handles.
create function public.my_business_analytics()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare
    profile uuid := private.own_profile();
    local_month timestamp := date_trunc('month', now() at time zone 'Europe/Madrid');
    window_start timestamptz := (local_month - interval '5 months') at time zone 'Europe/Madrid';
    window_end timestamptz := (local_month + interval '1 month') at time zone 'Europe/Madrid';
    zone_codes text[];
begin
    if not private.plan_at_least(profile, 'assistant') then
        raise exception using errcode = '42501', message = 'analytics_plan_required';
    end if;
    select array_agg(z->>'code') into zone_codes
      from public.approved_profiles a, jsonb_array_elements(a.coverage) z where a.profile_id = profile;

    return jsonb_build_object(
        'months', (
            select jsonb_agg(jsonb_build_object('month', to_char(x.month, 'YYYY-MM'),
                       'integrated_cents', x.integrated, 'direct_cents', x.direct) order by x.month)
              from (select m.month,
                           coalesce(sum(g.paid_cents - g.refunded_cents) filter (where g.mode = 'integrated'), 0)::int as integrated,
                           coalesce(sum(g.agreed_cents) filter (where g.mode = 'direct'), 0)::int as direct
                      from generate_series(local_month - interval '5 months', local_month, interval '1 month') m(month)
                      left join (select a.starts_at, p.mode, p.agreed_cents, p.paid_cents, p.refunded_cents
                                   from private.agreed_appointments(profile) a
                                   join public.appointment_payments p on p.appointment_id = a.appointment_id) g
                        on date_trunc('month', g.starts_at at time zone 'Europe/Madrid') = m.month
                     group by m.month) x),
        'average_cents', (
            select round(avg(p.agreed_cents))::int
              from private.agreed_appointments(profile) g join public.appointment_payments p on p.appointment_id = g.appointment_id
             where g.starts_at >= window_start and g.starts_at < window_end),
        'conversion', (
            select jsonb_build_object('conversations', count(*)::int,
                       'with_appointment', count(*) filter (where agreed)::int,
                       'rate_percent', case when count(*) > 0 then round(100.0 * count(*) filter (where agreed) / count(*))::int end)
              from (select exists (select 1 from private.agreed_appointments(profile) g where g.conversation_id = c.id) as agreed
                      from public.conversations c
                     where c.profile_id = profile and c.created_at >= window_start and c.created_at < window_end) x),
        'response', jsonb_build_object(
            'own_band', private.response_band(profile),
            'zone_band', (
                select private.response_band_of(percentile_cont(0.5) within group (order by peer.median_s))
                  from (select private.response_median_seconds(a.profile_id) as median_s
                          from public.approved_profiles a
                         where a.profile_id <> profile
                           and exists (select 1 from jsonb_array_elements(a.coverage) z where z->>'code' = any(zone_codes))) peer
                 where peer.median_s is not null)),
        'top_trades', coalesce((
            select jsonb_agg(jsonb_build_object('trade', t.trade, 'count', t.total) order by t.total desc, t.trade)
              from (select s.trade, sum(s.appearances)::int as total from private.search_appearances s
                     where s.profile_id = profile and s.trade <> ''
                       and s.day >= (window_start at time zone 'Europe/Madrid')::date
                     group by s.trade order by total desc, s.trade limit 3) t), '[]'::jsonb),
        'top_concejos', coalesce((
            select jsonb_agg(jsonb_build_object('code', t.code, 'name', t.name, 'count', t.total) order by t.total desc, t.code)
              from (select c.ine_code as code, c.name, count(*)::int as total
                      from public.appointments a join public.concejos c on c.ine_code = a.area_ine_code
                     where a.profile_id = profile and a.created_at >= window_start and a.created_at < window_end
                     group by c.ine_code, c.name order by total desc, c.ine_code limit 3) t), '[]'::jsonb));
end;
$$;
revoke all on function public.my_business_analytics() from public, anon, authenticated;
grant execute on function public.my_business_analytics() to authenticated;
