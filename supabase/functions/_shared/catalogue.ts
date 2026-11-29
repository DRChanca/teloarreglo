// Shared by the Búsqueda (search-professionals) and Avelino's Recomendación (#106): trades, geographic distance
// and its public band, the candidates of a trade with their work zone, and the «aparición en búsquedas» counter.
// No dependencies, so any function can import it with its own import map.

export const TRADES = ["plumbing", "electrical", "carpentry", "painting", "masonry", "general", "cleaning"];

/** Shown distances are rounded up to this step so a home cannot be triangulated. */
export const DISTANCE_STEP_M = 500;

const EARTH_RADIUS_M = 6_371_008.8;

export function distanceM(aLat: number, aLng: number, bLat: number, bLng: number): number {
  const rad = Math.PI / 180;
  const h = Math.sin(((bLat - aLat) * rad) / 2) ** 2 +
    Math.cos(aLat * rad) * Math.cos(bLat * rad) * Math.sin(((bLng - aLng) * rad) / 2) ** 2;
  return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(h)));
}

/** Public distance band: ceil to DISTANCE_STEP_M, never below one step. */
export function distanceBand(distance: number): number {
  return Math.max(DISTANCE_STEP_M, Math.ceil(distance / DISTANCE_STEP_M) * DISTANCE_STEP_M);
}

/** Closest first, then by profile id. */
export function compareByDistance(a: { profile_id: string; distance_m: number },
  b: { profile_id: string; distance_m: number }): number {
  return a.distance_m - b.distance_m || (a.profile_id < b.profile_id ? -1 : a.profile_id > b.profile_id ? 1 : 0);
}

/** `response_band`: «Tiempo de respuesta» (#80), computed by Postgres; passed through, never used to rank. */
export interface ZoneCandidate {
  profile_id: string; lat: number; lng: number; in_zone: boolean; featured: boolean; response_band: string | null;
}

/** The part of a service-role Supabase client these helpers use. */
export interface RpcClient {
  // deno-lint-ignore no-explicit-any
  rpc(fn: string, args?: Record<string, unknown>): PromiseLike<{ data: any; error: { code?: string; message?: string } | null }>;
}

/** Every approved profile of the trade (all trades when null) with its location; in_zone refers to `ineCode` (false when null). */
export async function searchAllCandidates(db: RpcClient, ineCode: string | null, trade: string | null): Promise<ZoneCandidate[]> {
  const all = await db.rpc("search_all_candidates", { p_ine_code: ineCode, p_trade: trade });
  if (all.error) throw all.error;
  return (all.data ?? []) as ZoneCandidate[];
}

/**
 * Estadísticas (#92): aggregated daily counter per listed profile and trade, never who searched. A failure is only
 * logged: it never fails the search or the recommendation.
 */
export async function recordSearchAppearances(db: RpcClient, profileIds: string[], trade: string | null): Promise<void> {
  const counted = await db.rpc("record_search_appearances", { p_profile_ids: profileIds, p_trade: trade });
  if (counted.error) console.error("appearances_failed", counted.error.code ?? "", counted.error.message ?? "");
}
