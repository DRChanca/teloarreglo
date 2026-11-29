-- Cuadro de ingresos (#93): admin_revenue() returns the platform's simulated figures, only to administrators.
-- Every sum is compared with a reading taken before the test data, so rows already in the database do not matter.
-- Fixtures use the ...9301NN range. 2030-01-15 is a Tuesday; Madrid is UTC+1 then.
begin;
create extension if not exists pgtap with schema extensions;
select plan(6);

insert into auth.users(id,email,email_confirmed_at) values
 ('00000000-0000-0000-0000-000000930101','revenue-admin@example.org',now()),
 ('00000000-0000-0000-0000-000000930102','revenue-pro@example.org',now()),
 ('00000000-0000-0000-0000-000000930103','revenue-assistant@example.org',now()),
 ('00000000-0000-0000-0000-000000930104','revenue-free@example.org',now()),
 ('00000000-0000-0000-0000-000000930105','revenue-nobody@example.org',now()),
 ('00000000-0000-0000-0000-000000930106','revenue-pro2@example.org',now());
insert into private.administrators(user_id) values ('00000000-0000-0000-0000-000000930101');

-- The baseline, read as an administrator before the plans below exist.
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930101","role":"authenticated"}',true);
set local role authenticated;
create temp table base on commit drop as select public.admin_revenue() r;
reset role;

insert into private.professional_profiles(id,owner_id) values
 ('10000000-0000-0000-0000-000000930102','00000000-0000-0000-0000-000000930102'),
 ('10000000-0000-0000-0000-000000930103','00000000-0000-0000-0000-000000930103'),
 ('10000000-0000-0000-0000-000000930104','00000000-0000-0000-0000-000000930104'),
 ('10000000-0000-0000-0000-000000930106','00000000-0000-0000-0000-000000930106');
insert into private.subscription_simulations(profile_id, plan) values
 ('10000000-0000-0000-0000-000000930102','pro'), ('10000000-0000-0000-0000-000000930106','pro'),
 ('10000000-0000-0000-0000-000000930103','assistant'), ('10000000-0000-0000-0000-000000930104','free');

-- Only administrators read the figures.
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930105","role":"authenticated"}',true);
select throws_ok($$select public.admin_revenue()$$,'42501','permission_denied','a signed-in non-administrator is refused');
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930102","role":"authenticated"}',true);
select throws_ok($$select public.admin_revenue()$$,'42501','permission_denied','a professional is refused');
reset role;
set local role anon;
select throws_ok($$select public.admin_revenue()$$,'42501',null,'an anonymous visitor cannot call it');
reset role;

-- Plans: subscribers per plan and monthly recurring revenue (Pro 500, Pro Asistente 1500 cents).
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930101","role":"authenticated"}',true);
select is((select
   ((x.r->'plans'->'free'->>'subscribers')::int - (b.r->'plans'->'free'->>'subscribers')::int) || '/'
 || ((x.r->'plans'->'pro'->>'subscribers')::int - (b.r->'plans'->'pro'->>'subscribers')::int) || '/'
 || ((x.r->'plans'->'assistant'->>'subscribers')::int - (b.r->'plans'->'assistant'->>'subscribers')::int) || '/'
 || (x.r->'plans'->'pro'->>'price_cents') || '/' || (x.r->'plans'->'assistant'->>'price_cents') || '/'
 || ((x.r->>'mrr_cents')::int - (b.r->>'mrr_cents')::int)
 from (select public.admin_revenue() r) x, base b),
 '1/2/1/500/1500/2500', 'counts subscribers per plan and adds 2×500 + 1×1500 to the monthly recurring revenue');
reset role;

-- Payments: four jobs of 8500 cents for the Pro professional, client = revenue-nobody.
--   1 integrated, closed, warranty paid 3000    2 integrated, started, absence compensated
--   3 integrated, confirmed only                 4 direct, confirmed only
insert into public.concejos(ine_code, name, boundary) values
 ('33893', 'Prueba Ingresos', 'SRID=4326;MULTIPOLYGON(((-6.0 43.0,-5.9 43.0,-5.9 43.1,-6.0 43.1,-6.0 43.0)))'::extensions.geography);
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone)
 values ('10000000-0000-0000-0000-000000930102','Revenue plumber','Public',array['plumbing'],array['Repairs'],
  '[{"code":"33893","name":"Prueba Ingresos"}]',array['es'],'000');
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930105","role":"authenticated"}',true);
select public.request_appointment((public.open_conversation('10000000-0000-0000-0000-000000930102')->>'id')::uuid,
 ('30000000-0000-0000-0000-00000093010' || n)::uuid, 'Job ' || n, '2030-01-15 08:00Z', '2030-01-15 09:00Z',
 'Calle 3', 43.05, -5.95) from generate_series(1, 4) n;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930102","role":"authenticated"}',true);
select public.save_agenda(30, '[{"weekday":2,"start":"09:00","end":"14:00"}]');
select public.propose_appointment((select id from public.appointments where request_id = ('30000000-0000-0000-0000-00000093010' || n)::uuid),
 1, ('40000000-0000-0000-0000-00000093010' || n)::uuid, 'Revenue scope ' || n,
 '2030-01-15 08:00Z'::timestamptz + (n - 1) * interval '30 minutes', 30, 8500, null, true, true) from generate_series(1, 4) n;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930105","role":"authenticated"}',true);
select public.confirm_proposal((select id from public.appointment_proposals where scope = 'Revenue scope ' || n),
 ('50000000-0000-0000-0000-00000093010' || n)::uuid, case when n = 4 then 'direct' else 'integrated' end)
 from generate_series(1, 4) n;
reset role;
create temp table ids on commit drop as select
 (select id from public.appointments where request_id = '30000000-0000-0000-0000-000000930101') as warranty,
 (select id from public.appointments where request_id = '30000000-0000-0000-0000-000000930102') as absent;
grant select on ids to authenticated;
set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930102","role":"authenticated"}',true);
select public.start_work((select warranty from ids)), public.start_work((select absent from ids));
select public.mark_done((select warranty from ids));
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930105","role":"authenticated"}',true);
select public.confirm_done((select warranty from ids));
select public.open_warranty_claim((select warranty from ids), '80000000-0000-0000-0000-000000930101', 'Vuelve a gotear', '{}', true);
select public.open_incident((select absent from ids), '70000000-0000-0000-0000-000000930102', 'not_performed', 'No vino', true);
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000930101","role":"authenticated"}',true);
select public.admin_resolve_warranty_claim((select id from public.warranty_claims where appointment_id = (select warranty from ids)),
 3000, 'Arreglo parcial');
select public.admin_decide_incident_performance((select id from public.incidents where appointment_id = (select absent from ids)),
 'not_performed', 'No se presentó');

-- Protección 425 per integrated job: 3×425 charged, 425 returned for the absence, 3000 warranty, 1000 compensation.
select is((select string_agg(((x.r->'protection'->>k)::int - (b.r->'protection'->>k)::int)::text, '/' order by o)
 from (select public.admin_revenue() r) x, base b,
 unnest(array['charged_cents','refunded_cents','warranty_cents','compensation_cents','balance_cents']) with ordinality u(k, o)),
 '1275/425/3000/1000/-3150', 'adds Protección charged and returned, fondo payouts and the balance, which may be negative');
select is((select ((x.r->'payments'->>'integrated_count')::int - (b.r->'payments'->>'integrated_count')::int) || '/'
 || ((x.r->'payments'->>'direct_count')::int - (b.r->'payments'->>'direct_count')::int) || '/'
 || ((x.r->'payments'->>'app_volume_cents')::int - (b.r->'payments'->>'app_volume_cents')::int)
 from (select public.admin_revenue() r) x, base b),
 '3/1/26775', 'counts appointments by payment type and the volume paid through the app (3×8500 work + 3×425 Protección)');

select * from finish();
rollback;
