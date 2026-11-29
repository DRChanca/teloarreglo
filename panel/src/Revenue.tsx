// Cuadro de ingresos (#93, spec #90): what Teloarreglo takes in today with the simulated data (admin_revenue) and a
// scenario at scale computed in the panel. The scenario is always labelled as simulated: it is no proof of profit.
import { useEffect, useState } from "react";
import { AdminError, type AdminApi, type Failure, type RevenueFigures } from "./api";
import type { Language, MessageKey } from "./i18n";
import { project, type ScenarioInput } from "./scenario";

type T = (key: MessageKey, values?: Record<string, string | number>) => string;

function failureKey(error: unknown): MessageKey {
  const failure: Failure = error instanceof AdminError ? error.failure : "service";
  return `error_${failure}` as MessageKey;
}

export function RevenueDashboard({ api, t, language }: { api: AdminApi; t: T; language: Language }) {
  const [figures, setFigures] = useState<RevenueFigures | null>(null);
  const [error, setError] = useState<MessageKey | null>(null);
  useEffect(() => {
    let live = true;
    api.revenue().then((f) => { if (live) setFigures(f); }, (e) => { if (live) setError(failureKey(e)); });
    return () => { live = false; };
  }, [api]);
  const euros = (cents: number) => new Intl.NumberFormat(language, { style: "currency", currency: "EUR" }).format(cents / 100);
  return (
    <>
      {error ? <p role="alert" className="error">{t(error)}</p>
        : figures === null ? <p role="status">{t("revenueLoading")}</p>
        : <Current figures={figures} t={t} euros={euros} />}
      <Scenario t={t} euros={euros} />
    </>
  );
}

function Money({ cents, euros, signed }: { cents: number; euros: (c: number) => string; signed?: boolean }) {
  return <span className={signed && cents < 0 ? "figure negative" : "figure"}>{euros(cents)}</span>;
}

function Current({ figures: f, t, euros }: { figures: RevenueFigures; t: T; euros: (c: number) => string }) {
  const p = f.protection;
  const total = f.payments.integrated_count + f.payments.direct_count;
  const integrated = total === 0 ? 0 : Math.round(100 * f.payments.integrated_count / total);
  return (
    <section className="card" aria-labelledby="revenue-current">
      <h2 id="revenue-current">{t("revenueCurrent")}</h2>
      <p className="muted small">{t("revenueCurrentNote")}</p>
      <dl>
        <dt>{t("revenueMrr")}</dt><dd><Money cents={f.mrr_cents} euros={euros} /></dd>
        <dt>{t("revenueSubscribersLabel")}</dt>
        <dd>{t("revenueSubscribers", { pro: f.plans.pro.subscribers, assistant: f.plans.assistant.subscribers,
          free: f.plans.free.subscribers })}</dd>
        <dt>{t("revenueProtectionCharged")}</dt><dd><Money cents={p.charged_cents} euros={euros} /></dd>
        <dt>{t("revenueProtectionRefunded")}</dt><dd><Money cents={p.refunded_cents} euros={euros} /></dd>
        <dt>{t("revenueFundPayouts")}</dt>
        <dd><Money cents={p.warranty_cents + p.compensation_cents} euros={euros} />
          <div className="muted small">{t("revenueFundPayoutsDetail", { warranty: euros(p.warranty_cents),
            compensation: euros(p.compensation_cents) })}</div></dd>
        <dt>{t("revenueFundBalance")}</dt><dd><Money cents={p.balance_cents} euros={euros} signed /></dd>
        <dt>{t("revenuePaymentTypes")}</dt>
        <dd>{total === 0 ? t("revenuePaymentNone")
          : t("revenuePaymentSplit", { integrated, direct: 100 - integrated, count: total })}</dd>
        <dt>{t("revenueAppVolume")}</dt><dd><Money cents={f.payments.app_volume_cents} euros={euros} /></dd>
      </dl>
    </section>
  );
}

const sliders: { key: keyof ScenarioInput; label: MessageKey; min: number; max: number; step: number }[] = [
  { key: "professionals", label: "scenarioProfessionals", min: 10, max: 5000, step: 10 },
  { key: "proPercent", label: "scenarioProPercent", min: 0, max: 100, step: 1 },
  { key: "assistantPercent", label: "scenarioAssistantPercent", min: 0, max: 100, step: 1 },
  { key: "appointmentsPerProfessional", label: "scenarioAppointments", min: 0, max: 60, step: 1 },
  { key: "integratedPercent", label: "scenarioIntegratedPercent", min: 0, max: 100, step: 1 },
  { key: "averageCents", label: "scenarioAverage", min: 10, max: 1000, step: 5 },
  { key: "claimPercent", label: "scenarioClaimPercent", min: 0, max: 20, step: 0.5 },
];

const start: ScenarioInput = { professionals: 200, proPercent: 20, assistantPercent: 5, appointmentsPerProfessional: 12,
  integratedPercent: 60, averageCents: 9000, claimPercent: 2 };

function Scenario({ t, euros }: { t: T; euros: (c: number) => string }) {
  const [input, setInput] = useState<ScenarioInput>(start);
  // Pro + Pro Asistente never exceed all professionals.
  const effective = { ...input, assistantPercent: Math.min(input.assistantPercent, 100 - input.proPercent) };
  const r = project(effective);
  // The average amount slider works in euros; the model in cents.
  const shown = (k: keyof ScenarioInput) => k === "averageCents" ? input[k] / 100 : effective[k];
  function change(k: keyof ScenarioInput, value: number) {
    setInput((s) => ({ ...s, [k]: k === "averageCents" ? Math.round(value * 100) : value }));
  }
  return (
    <section className="card" aria-labelledby="revenue-scenario">
      <h2 id="revenue-scenario">{t("revenueScenario")}</h2>
      <p className="muted"><mark className="changed">{t("revenueScenario")}</mark> {t("revenueScenarioNote")}</p>
      <div className="sliders">
        {sliders.map((s) => (
          <div key={s.key} className="slider">
            <label htmlFor={`scenario-${s.key}`}>{t(s.label)}</label>
            <input id={`scenario-${s.key}`} type="range" min={s.min} max={s.max} step={s.step} value={shown(s.key)}
              onChange={(e) => change(s.key, Number(e.target.value))} />
            <output htmlFor={`scenario-${s.key}`}>{shown(s.key)}</output>
          </div>
        ))}
      </div>
      <h3>{t("scenarioMonthly")}</h3>
      <p className="muted small">{t("scenarioCounts", { pro: r.proSubscribers, assistant: r.assistantSubscribers,
        integrated: r.integratedAppointments, appointments: r.appointments, claims: r.claims })}</p>
      <dl>
        <dt>{t("scenarioPlans")}</dt><dd><Money cents={r.subscriptionsCents} euros={euros} /></dd>
        <dt>{t("scenarioProtection")}</dt><dd><Money cents={r.protectionCents} euros={euros} /></dd>
        <dt>{t("scenarioRevenue")}</dt><dd><Money cents={r.revenueCents} euros={euros} /></dd>
        <dt>{t("scenarioClaims")}</dt><dd><Money cents={r.claimsCents} euros={euros} /></dd>
        <dt>{t("scenarioFund")}</dt><dd><Money cents={r.fundBalanceCents} euros={euros} signed /></dd>
      </dl>
      <p className="muted small">{t("revenueScenarioAssumption")}</p>
    </section>
  );
}
