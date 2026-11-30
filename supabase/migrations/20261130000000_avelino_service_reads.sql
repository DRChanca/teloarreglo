-- The avelino Edge Function reads, with the server key (service_role), the client's home and the names of the
-- recommended profiles (recommendation_store.ts). On the hosted project new tables give service_role no SELECT, so
-- every turn failed with 42501 "permission denied for table home_addresses". Only the columns it reads.
grant select (user_id, lat, lng, ine_code) on public.home_addresses to service_role;
grant select (profile_id, name) on public.approved_profiles to service_role;
