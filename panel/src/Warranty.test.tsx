import { afterEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App } from "./App";
import { AdminError, type AdminApi, type WarrantyClaimReview } from "./api";
import { messages } from "./i18n";

afterEach(cleanup);
const es = messages.es;
const admin = { email: "admin@example.org", is_administrator: true };

const claim: WarrantyClaimReview = {
  id: "w1", appointment_id: "a1", request_id: "k1", description: "Vuelve a gotear", status: "open",
  amount_cents: null, reason: null, resolved_at: null, resolved_by_email: null, created_at: "2026-11-28T10:00:00Z",
  appointment: { id: "a1", stage: "completed", problem: "Fuga bajo el fregadero", profile_name: "Fontanería Ejemplo",
    started_at: "2026-11-20T08:05:00Z", done_at: "2026-11-20T09:00:00Z", completed_at: "2026-11-20T10:00:00Z" },
  conditions: { scope: "Cambiar sifón", start_at: "2026-11-20T08:00:00Z", end_at: "2026-11-20T09:00:00Z",
    amount_cents: 8000, visit_fee_cents: null },
  payment: { agreed_cents: 8000, work_cents: 8000, delivered_cents: 8000, protection_cents: 400, max_amount_cents: 8000 },
  evidence: [{ id: "e1", message_body: "", message_author_role: "client", message_created_at: "2026-11-27T09:00:00Z",
    attachment_kind: "photo", attachment_path: "c/leak.jpg", attachment_type: "image/jpeg" }],
};

function fakeApi(claims: WarrantyClaimReview[], overrides: Partial<AdminApi> = {}): AdminApi {
  return {
    account: vi.fn(async () => admin), signIn: vi.fn(async () => admin), signOut: vi.fn(async () => {}),
    submissions: vi.fn(async () => []), review: vi.fn(async () => ({ status: "approved" as const })),
    workZoneChanges: vi.fn(async () => []),
    incidents: vi.fn(async () => []),
    settleIncident: vi.fn(async () => ({ status: "open" as const })),
    decidePerformance: vi.fn(async () => ({ status: "resolved" as const })),
    evidenceUrl: vi.fn(async () => "https://example.org/signed"),
    warrantyClaims: vi.fn(async () => claims),
    resolveWarrantyClaim: vi.fn(async () => ({ status: "resolved" as const })),
    revenue: vi.fn(async () => { throw new Error("not used"); }),
    ...overrides,
  };
}

async function openIncidents(api: AdminApi) {
  render(<App api={api} language="es" />);
  await userEvent.click(await screen.findByRole("button", { name: es.sectionIncidents }));
  return screen.findByText("Vuelve a gotear");
}

describe("warranty claims in the incidents section", () => {
  it("lists open claims with the appointment, the work paid and the evidence", async () => {
    const api = fakeApi([claim]);
    await openIncidents(api);
    expect(api.warrantyClaims).toHaveBeenCalledWith("open");
    expect(screen.getByRole("heading", { name: es.warrantyTitle })).toBeTruthy();
    expect(screen.getByText("Fuga bajo el fregadero")).toBeTruthy();
    expect(screen.getByText(/Trabajo pagado 80,00\s€ · Protección 4,00\s€/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: es.evidenceOpen }));
    expect(api.evidenceUrl).toHaveBeenCalledWith("c/leak.jpg");
  });

  it("resolves with an amount between 0 and the work and a reason, after confirming", async () => {
    const api = fakeApi([claim]);
    await openIncidents(api);
    const form = screen.getByRole("group", { name: es.warrantyResolveTitle });
    const review = within(form).getByRole("button", { name: es.warrantyReview });
    await userEvent.type(within(form).getByLabelText(es.warrantyAmount), "80,01");
    await userEvent.type(within(form).getByLabelText(es.decisionReason), "Trabajo defectuoso");
    expect(within(form).getByText(/Indica un importe entre 0 y 80,00\s€/)).toBeTruthy();
    expect((review as HTMLButtonElement).disabled).toBe(true);
    await userEvent.clear(within(form).getByLabelText(es.warrantyAmount));
    await userEvent.type(within(form).getByLabelText(es.warrantyAmount), "50");
    await userEvent.click(review);
    expect(api.resolveWarrantyClaim).not.toHaveBeenCalled();
    expect(within(form).getByText(/El fondo de Protección pagará 50,00\s€ al cliente/)).toBeTruthy();
    await userEvent.click(within(form).getByRole("button", { name: es.warrantyConfirm }));
    expect(api.resolveWarrantyClaim).toHaveBeenCalledWith("w1", 5000, "Trabajo defectuoso");
    expect(await screen.findByText(es.warrantyResolvedNotice)).toBeTruthy();
  });

  it("an executed resolution is shown with amount, actor and reason and offers no actions", async () => {
    const resolved: WarrantyClaimReview = { ...claim, status: "resolved", amount_cents: 0, reason: "No es defecto",
      resolved_at: "2026-11-29T10:00:00Z", resolved_by_email: "admin@example.org",
      payment: { ...claim.payment, max_amount_cents: 0 } };
    const api = fakeApi([resolved]);
    await openIncidents(api);
    expect(screen.getByText(/Pagado por el fondo: 0,00\s€.*admin@example\.org.*Motivo: No es defecto/)).toBeTruthy();
    expect(screen.queryByRole("group", { name: es.warrantyResolveTitle })).toBeNull();
  });

  it("shows a server refusal as an error", async () => {
    const api = fakeApi([claim], { resolveWarrantyClaim: vi.fn(async () => { throw new AdminError("invalid_amount"); }) });
    await openIncidents(api);
    const form = screen.getByRole("group", { name: es.warrantyResolveTitle });
    await userEvent.type(within(form).getByLabelText(es.warrantyAmount), "0");
    await userEvent.type(within(form).getByLabelText(es.decisionReason), "Sin defecto");
    await userEvent.click(within(form).getByRole("button", { name: es.warrantyReview }));
    await userEvent.click(within(form).getByRole("button", { name: es.warrantyConfirm }));
    expect(await screen.findByText(es.error_invalid_amount)).toBeTruthy();
    expect(screen.queryByText(es.warrantyResolvedNotice)).toBeNull();
  });
});
