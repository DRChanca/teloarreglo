// Red de seguridad de Avelino (#100, #107): keywords in the client's text that call for fixed safety advice, shown
// before the message when the model gives none. Gas → advice and «fuera_de_oficio» (no search); sparks → advice
// and an immediate search without minimum rating (conversation.ts applies both).

export type Danger = "gas" | "electrical" | "water";

const DANGERS: { re: RegExp; danger: Danger }[] = [
  { re: /(\bgas\b|butano|propano)/i, danger: "gas" },
  { re: /(chisp|humo|quemad|calambre|descarga|cables? pelad)/i, danger: "electrical" },
  { re: /(no para de salir agua|inundad|revent)/i, danger: "water" },
];

export const SAFETY_ADVICE: Record<Danger, string> = {
  gas:
    "Si huele a gas: no enciendas ni apagues luces ni aparatos, abre las ventanas, cierra la llave del gas si puedes hacerlo sin riesgo, sal de casa y llama al 112 o a urgencias de tu distribuidora.",
  electrical:
    "No toques el enchufe ni el aparato. Si llegas sin riesgo, baja el interruptor general del cuadro. Si hay fuego o humo que no cesa, sal y llama al 112.",
  water:
    "Cierra la llave de paso general del agua y, si el agua llega a enchufes o aparatos, baja también el general de la luz.",
};

/** The first danger the text mentions, or null. */
export function dangerIn(text: string): Danger | null {
  return DANGERS.find((d) => d.re.test(text))?.danger ?? null;
}

/** The advice to show: the model's own if it gave one, otherwise the fixed one for a danger in the client's text. */
export function safetyAdvice(clientText: string, fromModel: string | null): string | null {
  if (fromModel && fromModel.trim()) return fromModel.trim();
  const danger = dangerIn(clientText);
  return danger ? SAFETY_ADVICE[danger] : null;
}
