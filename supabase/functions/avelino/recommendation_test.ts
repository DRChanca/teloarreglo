import { assertEquals, assertRejects } from "jsr:@std/assert@1.0.13";
import type { ZoneCandidate } from "../_shared/catalogue.ts";
import { type Facts, type RecommendationStore, recommendProfessionals } from "./recommendation.ts";

const HOME = { lat: 43.3614, lng: -5.8494, ine_code: "33044" }; // Oviedo

interface Profile {
  id: string; km: number; rating?: number | null; reviews?: number; experience?: number;
  featured?: boolean; in_zone?: boolean; response_band?: string | null;
}

/** In-memory store: profiles north of HOME at `km`; records every call it receives. */
function fakeStore(profiles: Profile[]) {
  const calls = { candidates: [] as unknown[], facts: [] as unknown[], appearances: [] as unknown[] };
  const store: RecommendationStore = {
    candidates(ineCode, trade) {
      calls.candidates.push([ineCode, trade]);
      return Promise.resolve(profiles.map((p): ZoneCandidate => ({
        profile_id: p.id, lat: HOME.lat + p.km / 111.2, lng: HOME.lng, in_zone: p.in_zone ?? true,
        featured: p.featured ?? false, response_band: p.response_band ?? null,
      })));
    },
    facts(ids, problemType) {
      calls.facts.push([[...ids].sort(), problemType]);
      return Promise.resolve(profiles.filter((p) => ids.includes(p.id)).map((p): Facts => ({
        profile_id: p.id, rating: p.rating === undefined ? 4.0 : p.rating, review_count: p.reviews ?? (p.rating === null ? 0 : 5),
        experience: problemType ? p.experience ?? 0 : 0,
      })));
    },
    names(ids) {
      return Promise.resolve(new Map(ids.map((id) => [id, `Nombre ${id}`])));
    },
    recordAppearances(ids, trade) {
      calls.appearances.push([ids, trade]);
      return Promise.resolve();
    },
  };
  return { store, calls };
}

const request = (over: Partial<Parameters<typeof recommendProfessionals>[1]> = {}) =>
  ({ home: HOME, trade: "electrical", problemType: null, minRating: null, shown: [], ...over });

Deno.test("only the 10 closest compete, «Destacado» gets no priority, and each recommended carries its motive data", async () => {
  const profiles: Profile[] = Array.from({ length: 10 }, (_, i) => ({ id: `near-${i}`, km: i + 1, rating: 4.0 }));
  profiles.push({ id: "best-but-11th", km: 11, rating: 5.0, reviews: 50 });
  profiles.push({ id: "featured-far", km: 12, rating: 4.9, reviews: 40, featured: true });
  profiles[4] = { id: "near-4", km: 5, rating: 4.8, reviews: 10, in_zone: false, response_band: "within_hour" };
  const { store, calls } = fakeStore(profiles);

  const result = await recommendProfessionals(store, request());

  assertEquals(calls.candidates, [["33044", "electrical"]]);
  assertEquals(result.relaxed_min_rating, false);
  assertEquals(result.problem_type, null);
  assertEquals(result.recommended[0], {
    profile_id: "near-4", name: "Nombre near-4", rating: 4.8, review_count: 10, experience: 0,
    distance_band_m: 5000, in_zone: false, response_band: "within_hour",
  });
  // The rest tie at 4.0: closest first.
  assertEquals(result.recommended.map((r) => r.profile_id), ["near-4", "near-0", "near-1"]);
});

Deno.test("the minimum rating applies before taking the 10 closest; profiles without reviews do not meet it", async () => {
  const profiles: Profile[] = Array.from({ length: 10 }, (_, i) => ({ id: `low-${i}`, km: i + 1, rating: 3.5 }));
  profiles.push({ id: "new-near", km: 0.5, rating: null });
  profiles.push({ id: "good-a", km: 20, rating: 4.2 }, { id: "good-b", km: 30, rating: 4.0 }, { id: "good-c", km: 40, rating: 4.5 });
  const { store } = fakeStore(profiles);

  const result = await recommendProfessionals(store, request({ minRating: 4 }));

  assertEquals(result.relaxed_min_rating, false);
  assertEquals(result.recommended.map((r) => r.profile_id), ["good-c", "good-a", "good-b"]);
});

Deno.test("profiles already shown are excluded before taking the 10 closest", async () => {
  const profiles: Profile[] = Array.from({ length: 10 }, (_, i) => ({ id: `shown-${i}`, km: i + 1, rating: 5.0, reviews: 20 }));
  profiles.push({ id: "fresh-a", km: 50, rating: 3.0 }, { id: "fresh-b", km: 60, rating: 3.5 });
  const { store } = fakeStore(profiles);

  const result = await recommendProfessionals(store, request({ shown: profiles.slice(0, 10).map((p) => p.id) }));

  assertEquals(result.recommended.map((r) => r.profile_id), ["fresh-b", "fresh-a"]);
});

Deno.test("fewer than 3 above the minimum: the minimum is dropped and the result says so", async () => {
  const { store } = fakeStore([
    { id: "good", km: 9, rating: 4.6 },
    { id: "ok-near", km: 1, rating: 3.8 },
    { id: "new", km: 2, rating: null },
    { id: "bad", km: 3, rating: 2.0 },
  ]);

  const result = await recommendProfessionals(store, request({ minRating: 4 }));

  assertEquals(result.relaxed_min_rating, true);
  assertEquals(result.recommended.map((r) => r.profile_id), ["good", "new", "ok-near"]);
});

Deno.test("when dropping the minimum adds nobody, fewer are shown and nothing is reported as relaxed", async () => {
  const { store } = fakeStore([{ id: "only-a", km: 1, rating: 4.5 }, { id: "only-b", km: 2, rating: 4.1 }]);

  const result = await recommendProfessionals(store, request({ minRating: 4 }));

  assertEquals(result.relaxed_min_rating, false);
  assertEquals(result.recommended.map((r) => r.profile_id), ["only-a", "only-b"]);
});

Deno.test("experience in the problem type reorders the recommended (#98 example) and the type is returned", async () => {
  const { store, calls } = fakeStore([
    { id: "pablo", km: 1, rating: 4.0, reviews: 2 },
    { id: "andres", km: 2, rating: 4.2, reviews: 5, experience: 1 },
    { id: "javier", km: 3, rating: 4.0, reviews: 9, experience: 7 },
  ]);

  const result = await recommendProfessionals(store, request({ problemType: "electrical.panel" }));

  assertEquals(calls.facts, [[["andres", "javier", "pablo"], "electrical.panel"]]);
  assertEquals(result.problem_type, "electrical.panel");
  assertEquals(result.recommended.map((r) => [r.profile_id, r.experience]), [["javier", 7], ["andres", 1], ["pablo", 0]]);
});

Deno.test("the recommended are recorded as appearances in searches for the trade; nobody recommended, nothing recorded", async () => {
  const { store, calls } = fakeStore([{ id: "a", km: 1 }, { id: "b", km: 2 }, { id: "c", km: 3 }, { id: "d", km: 4 }]);
  const result = await recommendProfessionals(store, request());
  assertEquals(calls.appearances, [[result.recommended.map((r) => r.profile_id), "electrical"]]);
  assertEquals(result.recommended.length, 3);

  const empty = fakeStore([]);
  assertEquals((await recommendProfessionals(empty.store, request())).recommended, []);
  assertEquals(empty.calls.appearances, []);
});

Deno.test("an unknown trade, a type of another trade or an unsupported minimum is rejected before reading anything", async () => {
  for (const bad of [
    request({ trade: "gardening" }),
    request({ problemType: "plumbing.leak" }),
    request({ minRating: 5 as unknown as 4 }),
  ]) {
    const { store, calls } = fakeStore([{ id: "a", km: 1 }]);
    await assertRejects(() => recommendProfessionals(store, bad), Error, "invalid_recommendation_request");
    assertEquals(calls.candidates, []);
  }
});

Deno.test("relaxing keeps the profiles that met the minimum even when 10 closer ones fall below it", async () => {
  const profiles: Profile[] = Array.from({ length: 10 }, (_, i) => ({ id: `low-${i}`, km: i + 1, rating: 3.0 }));
  profiles.push({ id: "good-far", km: 40, rating: 4.1 });
  const { store } = fakeStore(profiles);

  const result = await recommendProfessionals(store, request({ minRating: 4 }));

  assertEquals(result.relaxed_min_rating, true);
  assertEquals(result.recommended.map((r) => r.profile_id), ["good-far", "low-0", "low-1"]);
});
