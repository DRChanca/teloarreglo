// The real RecommendationStore and the home lookup, on a service-role client (never the client's session):
// private locations, recommendation_facts and the appearance counter are service_role only.
import type { SupabaseClient } from "@supabase/supabase-js";
import { recordSearchAppearances, searchAllCandidates } from "../_shared/catalogue.ts";
import type { Facts, Home, RecommendationStore } from "./recommendation.ts";

export function serviceStore(db: SupabaseClient): RecommendationStore {
  return {
    candidates: (ineCode, trade) => searchAllCandidates(db, ineCode, trade),
    async facts(profileIds, problemType) {
      const { data, error } = await db.rpc("recommendation_facts",
        { p_profile_ids: profileIds, p_problem_type: problemType });
      if (error) throw error;
      return ((data ?? []) as Facts[]).map((f) => ({
        profile_id: f.profile_id,
        rating: f.rating === null ? null : Number(f.rating),
        review_count: f.review_count,
        experience: f.experience,
      }));
    },
    async names(profileIds) {
      if (profileIds.length === 0) return new Map();
      const { data, error } = await db.from("approved_profiles").select("profile_id, name").in("profile_id", profileIds);
      if (error) throw error;
      return new Map(((data ?? []) as { profile_id: string; name: string }[]).map((p) => [p.profile_id, p.name]));
    },
    recordAppearances: (profileIds, trade) => recordSearchAppearances(db, profileIds, trade),
  };
}

/** The client's home from public.home_addresses (server side only); null when the client has none. */
export async function readHome(db: SupabaseClient, clientId: string): Promise<Home | null> {
  const { data, error } = await db.from("home_addresses").select("lat, lng, ine_code").eq("user_id", clientId)
    .maybeSingle();
  if (error) throw error;
  return data ? { lat: data.lat, lng: data.lng, ine_code: data.ine_code } : null;
}
