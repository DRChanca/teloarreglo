-- Plans Gratis / Pro / Pro Asistente (#92): immediate simulated change, active subscribers migrated to Pro, Destacado
-- with any paid plan and the single plan rule (private.plan_at_least) used by Estadísticas, Analíticas, Asistente and
-- confirmación de visita. Fixtures use the ...9201NN range.
begin;
create extension if not exists pgtap with schema extensions;
select plan(25);

insert into auth.users(id,email,email_confirmed_at) values
 ('00000000-0000-0000-0000-000000920101','plans-pro@example.org',now()),
 ('00000000-0000-0000-0000-000000920102','plans-client@example.org',now());
insert into private.professional_profiles(id,owner_id,review_status) values
 ('10000000-0000-0000-0000-000000920101','00000000-0000-0000-0000-000000920101','approved');
insert into public.approved_profiles(profile_id,name,description,trades,services,coverage,languages,phone) values
 ('10000000-0000-0000-0000-000000920101','Planes','Ficticio',array['plumbing'],array['Fugas'],
  '[{"code":"33044","name":"Oviedo"}]',array['es'],'+34 000 000 092');

-- The plan is stored instead of the old active flag; there is still no place for payment data.
select columns_are('private','subscription_simulations',array['profile_id','plan','updated_at'],
 'the simulation stores the plan and no bank, card, invoice or renewal data');
select throws_ok($$insert into private.subscription_simulations(profile_id, plan)
 values ('10000000-0000-0000-0000-000000920101', 'gold')$$, '23514', null, 'only free, pro and assistant exist');

set local role authenticated;
select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920101","role":"authenticated"}',true);
select is(public.my_subscription()->>'plan','free','a professional starts on Gratis');
select is(public.my_subscription()->'plans',
 '[{"id":"free","price_cents":0,"benefits":[]},
   {"id":"pro","price_cents":500,"benefits":["featured","statistics"]},
   {"id":"assistant","price_cents":1500,"benefits":["featured","statistics","analytics","assistant","visit_confirmation"]}]'::jsonb,
 'the reading lists every plan with its price in cents and its benefits');
select is((public.my_subscription()->>'price_cents')::int, 0, 'Gratis costs nothing');
select is(public.my_subscription()->>'charged','false','nothing is ever charged');
select is(public.is_featured('10000000-0000-0000-0000-000000920101'), false, 'Gratis is not Destacado');

select is(public.set_my_plan('pro')->>'plan','pro','the professional moves to Pro at once');
select is((public.my_subscription()->>'price_cents')::int, 500, 'Pro costs 5 € a month');
select is(public.is_featured('10000000-0000-0000-0000-000000920101'), true, 'Pro is Destacado');
select is(public.set_my_plan('assistant')->>'plan','assistant','and up to Pro Asistente at once');
select is((public.my_subscription()->>'price_cents')::int, 1500, 'Pro Asistente costs 15 € a month');
select is(public.is_featured('10000000-0000-0000-0000-000000920101'), true, 'Pro Asistente is Destacado');
select is(public.set_my_plan('assistant')->>'plan','assistant','choosing the same plan again is idempotent');
select is(public.set_my_plan('free')->>'plan','free','back to Gratis at once');
select is(public.is_featured('10000000-0000-0000-0000-000000920101'), false, 'back on Gratis the badge goes');
select throws_ok($$select public.set_my_plan('gold')$$,'22023','invalid_choice','an unknown plan is rejected');
select throws_ok($$select public.set_my_plan(null)$$,'22023','invalid_choice','a missing plan is rejected');

-- The older switch keeps working for older apps: on = Pro (a paid plan is kept), off = Gratis.
select is(public.simulate_subscription(true)->>'plan','pro','the old switch turns Pro on');
select public.set_my_plan('assistant');
select is(public.simulate_subscription(true)->>'plan','assistant','the old switch keeps a paid plan');

select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-000000920102","role":"authenticated"}',true);
select throws_ok($$select public.set_my_plan('pro')$$,'42501','professional_profile_required',
 'only professionals choose a plan');
reset role;

-- Single plan rule, each plan includes the previous one.
select is(array[private.plan_at_least('10000000-0000-0000-0000-000000920101','free'),
                private.plan_at_least('10000000-0000-0000-0000-000000920101','pro'),
                private.plan_at_least('10000000-0000-0000-0000-000000920101','assistant')],
 array[true,true,true], 'Pro Asistente includes Pro and Gratis');
update private.subscription_simulations set plan = 'pro' where profile_id = '10000000-0000-0000-0000-000000920101';
select is(array[private.plan_at_least('10000000-0000-0000-0000-000000920101','pro'),
                private.plan_at_least('10000000-0000-0000-0000-000000920101','assistant')],
 array[true,false], 'Pro does not include Pro Asistente');
select is(private.plan_at_least('10000000-0000-0000-0000-000000920199','pro'), false,
 'a profile without simulation is on Gratis');
select is(private.plan_at_least('10000000-0000-0000-0000-000000920101','gold'), false, 'an unknown plan is never reached');

select * from finish();
rollback;
