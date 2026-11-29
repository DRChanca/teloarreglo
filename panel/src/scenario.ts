// Revenue model constants and the simulated scenario of the Cuadro de ingresos (#93, spec #90). Pure: no server.
// The plan prices and the Protección rule are copies: the source of truth is private.plan_catalogue
// (supabase/migrations/20261129200000_subscription_plans.sql) and private.protection_cents
// (supabase/migrations/20261129100000_protection.sql). Change them there first, then here.

/** Monthly price of each plan, in cents. */
export const PLAN_PRICES_CENTS = { free: 0, pro: 500, assistant: 1500 } as const;
export type PlanId = keyof typeof PLAN_PRICES_CENTS;

export const PROTECTION_RATE = 0.05;
export const PROTECTION_MIN_CENTS = 150;
export const PROTECTION_MAX_CENTS = 5000;

/** Protección charged on top of the work: 5 % rounded, between 1,50 € and 50 €; nothing without work. */
export function protectionCents(workCents: number): number {
  if (workCents <= 0) return 0;
  return Math.min(PROTECTION_MAX_CENTS, Math.max(PROTECTION_MIN_CENTS, Math.round(workCents * PROTECTION_RATE)));
}

export interface ScenarioInput {
  professionals: number;
  proPercent: number;
  assistantPercent: number;
  /** Appointments per professional and month. */
  appointmentsPerProfessional: number;
  integratedPercent: number;
  averageCents: number;
  /** Share of integrated appointments that end in a paid warranty claim. */
  claimPercent: number;
}

export interface ScenarioResult {
  proSubscribers: number;
  assistantSubscribers: number;
  appointments: number;
  integratedAppointments: number;
  claims: number;
  subscriptionsCents: number;
  protectionCents: number;
  claimsCents: number;
  fundBalanceCents: number;
  /** Plans + Protección. */
  revenueCents: number;
}

/**
 * One simulated month. Assumption (worst case): every warranty claim pays back the whole average job from the fondo.
 */
export function project(s: ScenarioInput): ScenarioResult {
  const proSubscribers = Math.round(s.professionals * s.proPercent / 100);
  const assistantSubscribers = Math.round(s.professionals * s.assistantPercent / 100);
  const appointments = Math.round(s.professionals * s.appointmentsPerProfessional);
  const integratedAppointments = Math.round(appointments * s.integratedPercent / 100);
  const claims = Math.round(integratedAppointments * s.claimPercent / 100);
  const subscriptionsCents = proSubscribers * PLAN_PRICES_CENTS.pro + assistantSubscribers * PLAN_PRICES_CENTS.assistant;
  const protection = integratedAppointments * protectionCents(s.averageCents);
  const claimsCents = claims * s.averageCents;
  return {
    proSubscribers, assistantSubscribers, appointments, integratedAppointments, claims,
    subscriptionsCents, protectionCents: protection, claimsCents,
    fundBalanceCents: protection - claimsCents,
    revenueCents: subscriptionsCents + protection,
  };
}
