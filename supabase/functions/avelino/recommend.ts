// Recomendación (#98, ADR 0005): orders candidates by adjusted rating plus experience in the problem. Plan,
// «Destacado», response time, availability and work zone never score; distance only limits and breaks ties.

/** The adjusted rating is the mean the profile would have with PRIOR_REVIEWS extra reviews of PRIOR_RATING stars. */
export const PRIOR_REVIEWS = 3;
export const PRIOR_RATING = 4;
/** Each closed appointment of the same problem type adds this many stars, up to EXPERIENCE_CAP appointments. */
export const EXPERIENCE_WEIGHT = 0.2;
export const EXPERIENCE_CAP = 3;
export const MAX_RECOMMENDED = 3;

export interface Scorable {
  profile_id: string;
  distance_m: number;
  rating: number | null;
  review_count: number;
  experience: number;
}

export function adjustedRating(rating: number | null, reviewCount: number): number {
  return (PRIOR_REVIEWS * PRIOR_RATING + (rating ?? 0) * reviewCount) / (PRIOR_REVIEWS + reviewCount);
}

/** Score rounded to 2 decimals (the epsilon keeps 4.325 from becoming 4.32 in binary floating point). */
export function score(c: Scorable): number {
  const raw = adjustedRating(c.rating, c.review_count) + EXPERIENCE_WEIGHT * Math.min(c.experience, EXPERIENCE_CAP);
  return Math.round(raw * 100 + 1e-9) / 100;
}

/** Highest score first; ties by distance (closest first), then by profile id. Returns at most `limit`. */
export function recommend<T extends Scorable>(candidates: T[], limit = MAX_RECOMMENDED): (T & { score: number })[] {
  return candidates
    .map((c) => ({ ...c, score: score(c) }))
    .sort((a, b) =>
      b.score - a.score || a.distance_m - b.distance_m ||
      (a.profile_id < b.profile_id ? -1 : a.profile_id > b.profile_id ? 1 : 0)
    )
    .slice(0, limit);
}
