import { describe, expect, it } from "vitest";
import { project, protectionCents, type ScenarioInput } from "./scenario";

const base: ScenarioInput = {
  professionals: 100, proPercent: 20, assistantPercent: 10, appointmentsPerProfessional: 10,
  integratedPercent: 70, averageCents: 8000, claimPercent: 2,
};

describe("Protección rule", () => {
  it("is 5 % of the work with a minimum of 1,50 € and a maximum of 50 €", () => {
    expect(protectionCents(8000)).toBe(400);
    expect(protectionCents(2000)).toBe(150);
    expect(protectionCents(200000)).toBe(5000);
    expect(protectionCents(0)).toBe(0);
  });
});

describe("revenue scenario", () => {
  it("projects a month: 20 Pro + 10 Pro Asistente, 700 integrated jobs of 80 € and 14 warranty claims", () => {
    expect(project(base)).toEqual({
      proSubscribers: 20, assistantSubscribers: 10,
      appointments: 1000, integratedAppointments: 700, claims: 14,
      subscriptionsCents: 25000,   // 20 × 5 € + 10 × 15 €
      protectionCents: 280000,     // 700 × 4 €
      claimsCents: 112000,         // 14 × 80 € (each claim pays back the whole average job)
      fundBalanceCents: 168000,
      revenueCents: 305000,        // plans + Protección
    });
  });

  it("leaves the fondo negative when claims outweigh Protección", () => {
    const r = project({ ...base, claimPercent: 10 });
    expect(r.claimsCents).toBe(560000);
    expect(r.fundBalanceCents).toBe(-280000);
  });

  it("applies the Protección minimum and maximum to the average job", () => {
    expect(project({ ...base, averageCents: 2000, claimPercent: 0 }).protectionCents).toBe(700 * 150);
    expect(project({ ...base, averageCents: 200000, claimPercent: 0 }).protectionCents).toBe(700 * 5000);
  });
});
