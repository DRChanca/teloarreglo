import { afterEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App } from "./App";
import { AdminError, type AdminApi, type RevenueFigures } from "./api";
import { messages } from "./i18n";

afterEach(cleanup);
const es = messages.es;
const admin = { email: "admin@example.org", is_administrator: true };

const figures: RevenueFigures = {
  plans: { free: { price_cents: 0, subscribers: 11 }, pro: { price_cents: 500, subscribers: 6 },
    assistant: { price_cents: 1500, subscribers: 3 } },
  mrr_cents: 7500,
  protection: { charged_cents: 4250, refunded_cents: 425, warranty_cents: 8500, compensation_cents: 1000,
    balance_cents: -5675 },
  payments: { integrated_count: 7, direct_count: 3, app_volume_cents: 63425 },
};

function fakeApi(revenue: () => Promise<RevenueFigures>): AdminApi {
  return {
    account: vi.fn(async () => admin), signIn: vi.fn(async () => admin), signOut: vi.fn(async () => {}),
    submissions: vi.fn(async () => []), review: vi.fn(async () => ({ status: "approved" as const })),
    workZoneChanges: vi.fn(async () => []), incidents: vi.fn(async () => []),
    settleIncident: vi.fn(async () => ({ status: "open" as const })),
    decidePerformance: vi.fn(async () => ({ status: "resolved" as const })),
    evidenceUrl: vi.fn(async () => "https://example.org/signed"),
    warrantyClaims: vi.fn(async () => []),
    resolveWarrantyClaim: vi.fn(async () => ({ status: "resolved" as const })),
    revenue: vi.fn(revenue),
  };
}

async function openRevenue(api: AdminApi) {
  render(<App api={api} language="es" />);
  await userEvent.click(await screen.findByRole("button", { name: es.sectionRevenue }));
}

describe("revenue section", () => {
  it("shows the current simulated figures with the fondo balance in red when negative", async () => {
    const api = fakeApi(async () => figures);
    await openRevenue(api);
    const current = await screen.findByRole("region", { name: es.revenueCurrent });
    expect(within(current).getByText(/^75,00\s€$/)).toBeTruthy();                 // monthly recurring revenue
    expect(within(current).getByText(/Pro: 6 · Pro Asistente: 3 · Gratis: 11/)).toBeTruthy();
    expect(within(current).getByText(/^42,50\s€$/)).toBeTruthy();                 // Protección charged
    expect(within(current).getByText(/^95,00\s€$/)).toBeTruthy();                 // fondo payouts 85 € + 10 €
    const balance = within(current).getByText(/^-56,75\s€$/);
    expect(balance.classList.contains("negative")).toBe(true);
    expect(within(current).getByText(/70\s%.*30\s%/)).toBeTruthy();                // integrated vs direct
    expect(within(current).getByText(/^634,25\s€$/)).toBeTruthy();                // volume paid through the app
  });

  it("projects the scenario from the sliders and labels it as simulated", async () => {
    const api = fakeApi(async () => ({ ...figures, protection: { ...figures.protection, balance_cents: 100 } }));
    await openRevenue(api);
    expect(within(await screen.findByRole("region", { name: es.revenueCurrent }))
      .getByText(/^1,00\s€$/).classList.contains("negative")).toBe(false);
    const scenario = screen.getByRole("region", { name: es.revenueScenario });
    expect(within(scenario).getAllByText(/escenario simulado/i).length).toBeGreaterThan(0);
    const set = (label: string, value: number) =>
      fireEvent.change(within(scenario).getByLabelText(label, { exact: false }), { target: { value: String(value) } });
    set(es.scenarioProfessionals, 100); set(es.scenarioProPercent, 20); set(es.scenarioAssistantPercent, 10);
    set(es.scenarioAppointments, 10); set(es.scenarioIntegratedPercent, 70); set(es.scenarioAverage, 80);
    set(es.scenarioClaimPercent, 2);
    expect(within(scenario).getByText(/^250,00\s€$/)).toBeTruthy();    // plans
    expect(within(scenario).getByText(/^2800,00\s€$|^2\.800,00\s€$/)).toBeTruthy();  // Protección
    expect(within(scenario).getByText(/^1680,00\s€$|^1\.680,00\s€$/).classList.contains("negative")).toBe(false);
    set(es.scenarioClaimPercent, 10);
    expect(within(scenario).getByText(/^-2800,00\s€$|^-2\.800,00\s€$/).classList.contains("negative")).toBe(true);
  });

  it("shows a refusal as an error", async () => {
    const api = fakeApi(async () => { throw new AdminError("permission_denied"); });
    await openRevenue(api);
    expect(await screen.findByText(es.error_permission_denied)).toBeTruthy();
  });
});
