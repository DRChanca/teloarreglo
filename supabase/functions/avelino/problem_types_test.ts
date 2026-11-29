import { assertEquals } from "jsr:@std/assert@1.0.13";
import { PROBLEM_TYPES } from "./problem_types.ts";

const DEFINITION = /create (or replace )?function private\.problem_types\(\)/g;
const MIGRATIONS = new URL("../../migrations/", import.meta.url);

Deno.test("PROBLEM_TYPES is the catalogue of the latest migration that defines private.problem_types()", async () => {
  const files: string[] = [];
  for await (const entry of Deno.readDir(MIGRATIONS)) if (entry.name.endsWith(".sql")) files.push(entry.name);
  let latest = "";
  for (const name of files.sort()) {
    const sql = await Deno.readTextFile(new URL(name, MIGRATIONS));
    const definitions = [...sql.matchAll(DEFINITION)];
    if (definitions.length > 0) latest = sql.slice(definitions.at(-1)!.index);
  }
  const body = latest;
  const array = body.slice(body.indexOf("array["), body.indexOf("]::text[]"));
  const codes = [...array.replace(/--[^\n]*/g, "").matchAll(/'([a-z_]+\.[a-z_]+)'/g)].map((m) => m[1]);
  assertEquals(codes.length > 0, true);
  assertEquals([...PROBLEM_TYPES], codes);
});
