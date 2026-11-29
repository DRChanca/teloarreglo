// deno test supabase/functions/avelino/
import { assertEquals } from "jsr:@std/assert@1.0.13";
import { recommend } from "./recommend.ts";

const scorable = (profile_id: string, rating: number | null, review_count: number, experience: number, distance_m = 1000) =>
  ({ profile_id, rating, review_count, experience, distance_m });

Deno.test("#98 example (electrical.panel): experience puts Javier ahead of Andrés, who leads on rating alone", () => {
  const ranked = recommend([
    scorable("pablo", 4.0, 2, 0),
    scorable("andres", 4.2, 5, 1),
    scorable("javier", 4.0, 9, 7),
  ]);
  assertEquals(ranked.map((r) => [r.profile_id, r.score]), [["javier", 4.6], ["andres", 4.33], ["pablo", 4.0]]);
});

Deno.test("a profile without reviews scores 4.0, ahead of one with a single 3★ review", () => {
  const ranked = recommend([scorable("one-low", 3.0, 1, 0), scorable("new", null, 0, 0)]);
  assertEquals(ranked.map((r) => [r.profile_id, r.score]), [["new", 4.0], ["one-low", 3.75]]);
});

Deno.test("experience counts 0.2★ per appointment up to 3: seven weigh the same as three", () => {
  const ranked = recommend([scorable("b-seven", 4.0, 9, 7), scorable("a-three", 4.0, 9, 3), scorable("c-two", 4.0, 9, 2)]);
  assertEquals(ranked.map((r) => [r.profile_id, r.score]), [["a-three", 4.6], ["b-seven", 4.6], ["c-two", 4.4]]);
});

Deno.test("scores equal at 2 decimals tie: the closest goes first, then the profile id", () => {
  const ranked = recommend([
    scorable("far-raw-higher", 4.26, 100, 0, 9000), // (12 + 426) / 103 = 4.2524 → 4.25
    scorable("b-near", 4.5, 3, 0, 1000), // (12 + 13.5) / 6 = 4.25
    scorable("a-near", 5.0, 1, 0, 1000), // (12 + 5) / 4 = 4.25
    scorable("closest-lower", 4.2, 100, 0, 100), // (12 + 420) / 103 = 4.1942 → 4.19
  ]);
  assertEquals(ranked.map((r) => r.profile_id), ["a-near", "b-near", "far-raw-higher"]);
});
