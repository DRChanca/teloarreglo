import { assertEquals } from "jsr:@std/assert@1.0.13";
import { dangerIn, SAFETY_ADVICE, safetyAdvice } from "./safety.ts";

Deno.test("palabras de peligro: gas, chispas o quemado, agua que no para", () => {
  assertEquals(dangerIn("Huele a gas en la cocina"), "gas");
  assertEquals(dangerIn("la bombona de butano"), "gas");
  assertEquals(dangerIn("Saltaron chispas del enchufe"), "electrical");
  assertEquals(dangerIn("huele a quemado"), "electrical");
  assertEquals(dangerIn("no para de salir agua del techo"), "water");
  assertEquals(dangerIn("gotea el grifo"), null);
  assertEquals(dangerIn("Gasolinera"), null);
});

Deno.test("el consejo del modelo manda; sin él, el consejo fijo", () => {
  assertEquals(safetyAdvice("saltan chispas", "Baja el general."), "Baja el general.");
  assertEquals(safetyAdvice("saltan chispas", null), SAFETY_ADVICE.electrical);
  assertEquals(safetyAdvice("gotea el grifo", null), null);
});
