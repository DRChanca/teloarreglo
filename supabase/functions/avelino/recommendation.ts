// Recomendación (#98, #106): up to 3 approved profiles of a trade near the client's home, ordered by recommend(),
// each with the data of its motive. The database stays behind RecommendationStore; serviceStore() is the real one,
// built on a service-role client, and tests use an in-memory store.
import { compareByDistance, distanceBand, distanceM, TRADES, type ZoneCandidate } from "../_shared/catalogue.ts";
import { isProblemType, type ProblemType, tradeOf } from "./problem_types.ts";
import { recommend } from "./recommend.ts";

/** Candidates: the closest profiles of the trade, by pure distance, after the minimum rating. */
export const CANDIDATE_POOL = 10;
export const MIN_RATINGS = [3, 4] as const;
export type MinRating = typeof MIN_RATINGS[number];

/** The client's home, read on the server (readHome); its coordinates never leave the function. */
export interface Home { lat: number; lng: number; ine_code: string | null }

/** `public.recommendation_facts`: rating and reviews as on the card; experience in the given problem type. */
export interface Facts { profile_id: string; rating: number | null; review_count: number; experience: number }

export interface RecommendationStore {
  /** Every approved profile of the trade with its location; in_zone refers to the home's concejo. */
  candidates(ineCode: string | null, trade: string): Promise<ZoneCandidate[]>;
  facts(profileIds: string[], problemType: ProblemType | null): Promise<Facts[]>;
  names(profileIds: string[]): Promise<Map<string, string>>;
  /** «Aparición en búsquedas»; must not throw. */
  recordAppearances(profileIds: string[], trade: string): Promise<void>;
}

export interface RecommendationRequest {
  home: Home;
  trade: string;
  problemType: ProblemType | null;
  minRating: MinRating | null;
  /** Profiles already shown in this Consulta: never recommended again. */
  shown: string[];
}

/** Data of the motive. Neither plan nor «Destacado» is here: they do not count (ADR 0005). */
export interface Recommended {
  profile_id: string;
  name: string;
  rating: number | null;
  review_count: number;
  experience: number;
  distance_band_m: number;
  in_zone: boolean;
  response_band: string | null;
}

export interface Recommendation {
  problem_type: ProblemType | null;
  recommended: Recommended[];
  /** True when fewer than 3 met the minimum rating and dropping it brought in more profiles. */
  relaxed_min_rating: boolean;
}

export class InvalidRecommendationRequest extends Error {
  constructor() {
    super("invalid_recommendation_request");
  }
}

export async function recommendProfessionals(store: RecommendationStore, req: RecommendationRequest): Promise<Recommendation> {
  if (!TRADES.includes(req.trade) || (req.problemType !== null &&
      (!isProblemType(req.problemType) || tradeOf(req.problemType) !== req.trade)) ||
      (req.minRating !== null && !MIN_RATINGS.includes(req.minRating))) {
    throw new InvalidRecommendationRequest();
  }
  const shown = new Set(req.shown);
  const located = (await store.candidates(req.home.ine_code, req.trade))
    .filter((c) => !shown.has(c.profile_id))
    .map((c) => ({ ...c, distance_m: distanceM(req.home.lat, req.home.lng, c.lat, c.lng) }))
    .sort(compareByDistance);
  if (located.length === 0) return { problem_type: req.problemType, recommended: [], relaxed_min_rating: false };

  const facts = new Map((await store.facts(located.map((c) => c.profile_id), req.problemType))
    .map((f) => [f.profile_id, f]));
  const known = located.flatMap((c) => {
    const f = facts.get(c.profile_id);
    return f ? [{ ...c, rating: f.rating === null ? null : Number(f.rating), review_count: f.review_count, experience: f.experience }] : [];
  });
  const pool = (min: number | null) =>
    known.filter((c) => min === null || (c.rating !== null && c.rating >= min)).slice(0, CANDIDATE_POOL);

  let candidates = pool(req.minRating);
  let relaxed = false;
  if (req.minRating !== null && candidates.length < 3) {
    const all = pool(null);
    relaxed = all.length > candidates.length;
    candidates = all;
  }

  const ranked = recommend(candidates);
  const names = await store.names(ranked.map((r) => r.profile_id));
  const recommended = ranked.map((r): Recommended => ({
    profile_id: r.profile_id,
    name: names.get(r.profile_id) ?? "",
    rating: r.rating,
    review_count: r.review_count,
    experience: r.experience,
    distance_band_m: distanceBand(r.distance_m),
    in_zone: r.in_zone,
    response_band: r.response_band,
  }));
  if (recommended.length > 0) await store.recordAppearances(recommended.map((r) => r.profile_id), req.trade);
  return { problem_type: req.problemType, recommended, relaxed_min_rating: relaxed };
}
