// Tipo de problema (#97): copy of private.problem_types() in supabase/migrations/20261129500000_problem_type.sql.
// problem_types_test.ts fails if the two lists drift apart. Codes are `trade.type`.
export const PROBLEM_TYPES = [
  // Fontanería
  "plumbing.leak", // Fugas y tuberías
  "plumbing.toilet", // Cisternas y sanitarios
  "plumbing.water_heater", // Calentador y agua caliente
  "plumbing.drain", // Atascos y desagües
  // Electricidad
  "electrical.fault", // Averías y saltos del diferencial
  "electrical.lighting", // Iluminación
  "electrical.panel", // Cuadro e instalación
  // Carpintería
  "carpentry.doors", // Puertas y ajustes
  "carpentry.furniture", // Armarios y muebles a medida
  "carpentry.wood_floor", // Suelos de madera
  // Pintura
  "painting.rooms", // Pintar estancias
  "painting.damp", // Humedades y manchas
  "painting.textured_walls", // Gotelé y alisado
  "painting.varnish", // Barnizado
  // Albañilería
  "masonry.bathroom", // Reforma de baño
  "masonry.tiles", // Azulejos
  "masonry.cracks", // Grietas y paredes
  "masonry.small_works", // Pequeños trabajos de obra
  // Mantenimiento general
  "general.assembly", // Montaje y colgado
  "general.blinds", // Persianas
  "general.sealing", // Sellados y grifería
  // Limpieza
  "cleaning.post_construction", // Fin de obra
  "cleaning.windows", // Cristales y exteriores
  "cleaning.deep", // Vivienda a fondo
  "cleaning.upholstery", // Tapicerías y alfombras
] as const;

export type ProblemType = typeof PROBLEM_TYPES[number];

export function isProblemType(value: unknown): value is ProblemType {
  return typeof value === "string" && (PROBLEM_TYPES as readonly string[]).includes(value);
}

/** The trade a problem type belongs to (the part before the dot). */
export function tradeOf(type: ProblemType): string {
  return type.slice(0, type.indexOf("."));
}
