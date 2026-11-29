// Warranty claims (#91, ADR 0003), listed in the incidents section. The administrator sees the claim, the appointment,
// the work paid and the chat messages the client contributed, and resolves it once with an amount between 0 and the
// work and a reason. The fondo de Protección pays it; nothing here touches what the professional received.
import { useCallback, useEffect, useState } from "react";
import { AdminError, type AdminApi, type Failure, type WarrantyClaimReview } from "./api";
import { parseEuroCents } from "./Incidents";
import type { MessageKey } from "./i18n";

type T = (key: MessageKey, values?: Record<string, string | number>) => string;

function failureKey(error: unknown): MessageKey {
  const failure: Failure = error instanceof AdminError ? error.failure : "service";
  return `error_${failure}` as MessageKey;
}

interface Shared { api: AdminApi; t: T; date: (iso: string) => string; euros: (cents: number) => string }

export function WarrantyClaims({ view, reloadKey, ...shared }: Shared & { view: "open" | "all"; reloadKey: number }) {
  const { api, t } = shared;
  const [items, setItems] = useState<WarrantyClaimReview[] | null>(null);
  const [error, setError] = useState<MessageKey | null>(null);
  const [notice, setNotice] = useState<MessageKey | null>(null);
  const load = useCallback(async () => {
    setItems(null); setError(null);
    try { setItems(await api.warrantyClaims(view)); } catch (e) { setError(failureKey(e)); setItems([]); }
  }, [api, view]);
  useEffect(() => { setNotice(null); void load(); }, [load, reloadKey]);
  return (
    <section aria-labelledby="warranty-title">
      <h2 id="warranty-title">{t("warrantyTitle")}</h2>
      {notice && <p role="status" className="ok">{t(notice)}</p>}
      {error && <p role="alert" className="error">{t(error)}</p>}
      {items === null ? <p role="status">{t("warrantyLoading")}</p>
        : items.length === 0 ? <p className="muted">{t("warrantyEmpty")}</p>
        : items.map((claim) => <ClaimCard key={claim.id} claim={claim} {...shared}
            onResolved={() => { void load().then(() => setNotice("warrantyResolvedNotice")); }} />)}
    </section>
  );
}

function ClaimCard({ claim: c, onResolved, ...shared }: Shared & { claim: WarrantyClaimReview; onResolved: () => void }) {
  const { t, date, euros } = shared;
  const a = c.appointment;
  return (
    <article className="card">
      <h3>{t("warrantyClaim")}</h3>
      <p className={c.status === "open" ? "ok" : "muted"}>
        {c.status === "open" ? t("statusOpen") : t("statusResolved", { date: date(c.resolved_at ?? c.created_at) })}</p>
      <p className="muted">{t("warrantyOpened", { date: date(c.created_at) })}</p>
      <p className="quote">{c.description}</p>
      <p className="muted small">{t("privacyScope")}</p>
      <dl>
        {a.profile_name && <><dt>{t("appointmentProfile")}</dt><dd>{a.profile_name}</dd></>}
        <dt>{t("appointmentProblem")}</dt><dd>{a.problem}</dd>
        {c.conditions && <><dt>{t("conditionsScope")}</dt><dd>{c.conditions.scope}</dd></>}
        {a.completed_at && <><dt>{t("warrantyClosed")}</dt><dd>{date(a.completed_at)}</dd></>}
      </dl>
      <p>{t("warrantyMoney", { work: euros(c.payment.work_cents), protection: euros(c.payment.protection_cents) })}</p>
      <h4>{t("evidenceTitle", { count: c.evidence.length })}</h4>
      {c.evidence.length === 0 ? <p className="muted">{t("evidenceNone")}</p>
        : <ul className="evidence">{c.evidence.map((e) => <Evidence key={e.id} evidence={e} {...shared} />)}</ul>}
      {c.status === "resolved"
        ? <p className="ok">{t("warrantyDone", { amount: euros(c.amount_cents ?? 0), date: date(c.resolved_at!),
            admin: c.resolved_by_email ?? "—", reason: c.reason ?? "" })}</p>
        : <Resolve claim={c} onResolved={onResolved} {...shared} />}
    </article>
  );
}

function Evidence({ evidence: e, api, t, date }: Shared & { evidence: WarrantyClaimReview["evidence"][number] }) {
  const [url, setUrl] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<MessageKey | null>(null);
  const path = e.attachment_path;
  async function open(p: string) {
    setBusy(true); setError(null);
    try { setUrl(await api.evidenceUrl(p)); } catch (err) { setError(failureKey(err)); } finally { setBusy(false); }
  }
  return (
    <li>
      <strong>{t("evidenceMessage", { role: t(`role_${e.message_author_role}`) })} · {date(e.message_created_at)}:</strong>{" "}
      {path ? <>{t(e.attachment_kind === "video" ? "evidenceVideo" : "evidencePhoto")}{" "}
        {url ? (e.attachment_kind === "video" ? <video src={url} controls className="media" />
          : <img src={url} alt={t("evidencePhoto")} className="media" />)
          : <button className="secondary" disabled={busy} onClick={() => void open(path)}>
              {busy ? t("evidenceOpening") : t("evidenceOpen")}</button>}
      </> : e.message_body}
      {error && <p role="alert" className="error">{t(error)}</p>}
    </li>
  );
}

function Resolve({ claim: c, onResolved, api, t, euros }: Shared & { claim: WarrantyClaimReview; onResolved: () => void }) {
  const [amount, setAmount] = useState("");
  const [reason, setReason] = useState("");
  const [confirming, setConfirming] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<MessageKey | null>(null);
  const max = c.payment.max_amount_cents;
  const cents = parseEuroCents(amount);
  const valid = cents !== null && cents >= 0 && cents <= max;
  async function execute() {
    setBusy(true); setError(null);
    try { await api.resolveWarrantyClaim(c.id, cents!, reason.trim()); onResolved(); }
    catch (e) { setError(failureKey(e)); setConfirming(false); }
    finally { setBusy(false); }
  }
  return (
    <fieldset className="decide" aria-label={t("warrantyResolveTitle")} disabled={busy}>
      <legend>{t("warrantyResolveTitle")}</legend>
      <p className="muted">{t("warrantyExplain", { max: euros(max) })}</p>
      <label>{t("warrantyAmount")}
        <input inputMode="decimal" value={amount} disabled={confirming} onChange={(e) => setAmount(e.target.value)} /></label>
      {amount.trim() !== "" && !valid && <p className="error">{t("warrantyAmountInvalid", { max: euros(max) })}</p>}
      <label>{t("decisionReason")}
        <textarea maxLength={2000} rows={2} value={reason} disabled={confirming} onChange={(e) => setReason(e.target.value)} />
      </label>
      {error && <p role="alert" className="error">{t(error)}</p>}
      {confirming && valid
        ? <div className="confirm"><p>{t("warrantySummary", { amount: euros(cents!) })}</p>
            <div className="actions">
              <button className="danger" onClick={() => void execute()}>{busy ? t("working") : t("warrantyConfirm")}</button>
              <button className="secondary" onClick={() => setConfirming(false)}>{t("back")}</button>
            </div></div>
        : <div className="actions"><button disabled={!valid || !reason.trim()} onClick={() => setConfirming(true)}>
            {t("warrantyReview")}</button></div>}
    </fieldset>
  );
}
