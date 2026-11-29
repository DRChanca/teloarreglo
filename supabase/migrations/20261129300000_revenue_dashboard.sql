-- Cuadro de ingresos (#93, spec #90): the platform's simulated figures, read only by administrators.
-- Plans: subscribers per plan (a professional profile without a simulation row is on Gratis) and the monthly
-- recurring revenue at the catalogue prices. Protección: private.protection_fund (#91). Payments: appointments with a
-- payment record by mode and the volume clients paid through the app (work + Protección, gross of refunds).
create function public.admin_revenue()
returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare
    v_plans jsonb;
begin
    perform private.require_administrator();
    select jsonb_object_agg(c.p->>'id', jsonb_build_object('price_cents', (c.p->>'price_cents')::integer,
               'subscribers', coalesce(n.subscribers, 0)))
    into v_plans
    from jsonb_array_elements(private.plan_catalogue()) c(p)
    left join (select private.profile_plan(pp.id) as plan, count(*)::integer as subscribers
               from private.professional_profiles pp group by 1) n on n.plan = c.p->>'id';
    return jsonb_build_object(
        'plans', v_plans,
        'mrr_cents', (select coalesce(sum((v.value->>'price_cents')::integer * (v.value->>'subscribers')::integer), 0)
                      from jsonb_each(v_plans) v),
        'protection', private.protection_fund(),
        'payments', (select jsonb_build_object(
            'integrated_count', count(*) filter (where p.mode = 'integrated'),
            'direct_count', count(*) filter (where p.mode = 'direct'),
            'app_volume_cents', (select coalesce(sum(m.amount_cents), 0)::integer from public.payment_movements m
                                 where m.kind = 'paid'))
            from public.appointment_payments p));
end;
$$;
revoke all on function public.admin_revenue() from public, anon;
grant execute on function public.admin_revenue() to authenticated;
