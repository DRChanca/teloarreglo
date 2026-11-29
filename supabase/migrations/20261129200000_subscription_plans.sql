-- Plans Gratis / Pro / Pro Asistente (#92, spec #90; docs/especificacion.md «modelo de ingresos»).
-- The simulated subscription goes from on/off to a plan ('free', 'pro', 'assistant'), changed at once and never
-- charged. Active subscribers move to Pro. Destacado: any paid plan, with the rest of the rule unchanged (approved
-- version with a work zone). private.plan_at_least is the single plan rule that Estadísticas, Analíticas, Asistente
-- and confirmación de visita call.

alter table private.subscription_simulations
    add column plan text not null default 'free'
        constraint subscription_simulations_plan_check check (plan in ('free', 'pro', 'assistant'));
update private.subscription_simulations set plan = 'pro' where active;
alter table private.subscription_simulations drop column active;

-- Plans, prices and benefits in one place, in order; each plan includes everything of the previous one.
create function private.plan_catalogue()
returns jsonb language sql immutable set search_path = '' as $$
    select '[{"id":"free","price_cents":0,"benefits":[]},
             {"id":"pro","price_cents":500,"benefits":["featured","statistics"]},
             {"id":"assistant","price_cents":1500,
              "benefits":["featured","statistics","analytics","assistant","visit_confirmation"]}]'::jsonb;
$$;
revoke all on function private.plan_catalogue() from public, anon, authenticated;

create function private.profile_plan(p_profile uuid)
returns text language sql stable security definer set search_path = '' as $$
    select coalesce((select s.plan from private.subscription_simulations s where s.profile_id = p_profile), 'free');
$$;
revoke all on function private.profile_plan(uuid) from public, anon, authenticated;

-- Position of a plan in the catalogue (1 = Gratis), the only source of the plan order; null for an unknown plan.
create function private.plan_rank(p_plan text)
returns integer language sql immutable set search_path = '' as $$
    select e.position::integer from jsonb_array_elements(private.plan_catalogue()) with ordinality e(plan, position)
     where e.plan->>'id' = p_plan;
$$;
revoke all on function private.plan_rank(text) from public, anon, authenticated;

-- Single plan rule: is the profile's current plan p_needed or a higher one? Never true for an unknown plan.
create function private.plan_at_least(p_profile uuid, p_needed text)
returns boolean language sql stable security definer set search_path = '' as $$
    select coalesce(private.plan_rank(private.profile_plan(p_profile)) >= private.plan_rank(p_needed), false);
$$;
revoke all on function private.plan_at_least(uuid, text) from public, anon, authenticated;

create or replace function private.subscription_result(p_profile uuid)
returns jsonb language sql stable set search_path = '' as $$
    with current_plan as (select private.profile_plan(p_profile) as plan)
    select jsonb_build_object(
        'profile_id', p_profile,
        'plan', c.plan,
        'price_cents', (select (p->>'price_cents')::int from jsonb_array_elements(private.plan_catalogue()) p
                         where p->>'id' = c.plan),
        'currency', 'EUR', 'period', 'month',
        'simulated', c.plan <> 'free',
        'charged', false,
        'plans', private.plan_catalogue(),
        'featured_zones', coalesce((select a.coverage from public.approved_profiles a where a.profile_id = p_profile), '[]'::jsonb))
    from current_plan c;
$$;
revoke all on function private.subscription_result(uuid) from public, anon, authenticated;

create or replace function private.is_featured(p_profile_id uuid)
returns boolean language sql stable security definer set search_path = ''
as $$
    select exists (select 1 from private.subscription_simulations s
        join public.approved_profiles a on a.profile_id = s.profile_id
        where s.profile_id = p_profile_id and s.plan <> 'free' and jsonb_array_length(a.coverage) > 0);
$$;
revoke all on function private.is_featured(uuid) from public, anon, authenticated;

create function private.save_plan(p_plan text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare profile uuid;
begin
    if auth.uid() is null then raise exception using errcode = '42501', message = 'permission_denied'; end if;
    select p.id into profile from private.professional_profiles p where p.owner_id = auth.uid();
    if profile is null then raise exception using errcode = '42501', message = 'professional_profile_required'; end if;
    if private.plan_rank(p_plan) is null then
        raise exception using errcode = '22023', message = 'invalid_choice';
    end if;
    insert into private.subscription_simulations(profile_id, plan) values (profile, p_plan)
        on conflict (profile_id) do update set plan = excluded.plan, updated_at = clock_timestamp()
        where private.subscription_simulations.plan is distinct from excluded.plan;
    return private.subscription_result(profile);
end;
$$;
revoke all on function private.save_plan(text) from public, anon, authenticated;

-- Immediate, idempotent and never charged.
create function public.set_my_plan(p_plan text)
returns jsonb language sql security definer set search_path = '' as $$ select private.save_plan(p_plan); $$;
revoke all on function public.set_my_plan(text) from public, anon, authenticated;
grant execute on function public.set_my_plan(text) to authenticated;

-- Older apps: on = Pro (a paid plan already chosen is kept), off = Gratis.
create or replace function public.simulate_subscription(p_active boolean)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare profile uuid;
begin
    if auth.uid() is null then raise exception using errcode = '42501', message = 'permission_denied'; end if;
    select p.id into profile from private.professional_profiles p where p.owner_id = auth.uid();
    if profile is null then raise exception using errcode = '42501', message = 'professional_profile_required'; end if;
    if p_active is null then raise exception using errcode = '22023', message = 'invalid_choice'; end if;
    return private.save_plan(case when not p_active then 'free'
                                  when private.profile_plan(profile) = 'free' then 'pro'
                                  else private.profile_plan(profile) end);
end;
$$;
revoke all on function public.simulate_subscription(boolean) from public, anon, authenticated;
grant execute on function public.simulate_subscription(boolean) to authenticated;
