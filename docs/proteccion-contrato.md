# Protección, reclamación de garantía y compensación por ausencia — #91

Subissue de #90. Decisión en [ADR 0003](adr/0003-proteccion-en-todo-pago-integrado.md); vocabulario en
`GLOSSARY.md` («Pago integrado», «Pago directo», «Protección», «Fondo de Protección», «Reclamación de
garantía»); especificación en `docs/especificacion.md` § «Actualización: modelo de ingresos (29-11-2026)».
Todo el dinero sigue siendo simulado y en céntimos de euro.

## Regla de la Protección

- Una sola función en la base: `private.protection_cents(trabajo) = clamp(round(5 % × trabajo), 150, 5000)`;
  0 si el trabajo es 0. «Trabajo» es lo que ya se cobraba: `greatest(amount_cents, visit_fee_cents)`, así
  que la visita con coste también la lleva.
- Solo el pago integrado la lleva; el pago directo nunca (restricción
  `appointment_payments_direct_protection`).
- Confirmar con pago integrado cobra trabajo + Protección.
- Cambio aceptado (`accept_change`):
  - aumento: cobra `min(round(5 % × diferencia), 5000 − Protección retenida)`; nunca supera el tope total;
  - reducción: devuelve `round(retenida × reducción / importe anterior)`;
  - cita gratuita que pasa a tener coste con pago integrado: la regla entera sobre el nuevo importe.
- Cancelar antes de comenzar (`cancel_appointment`) devuelve la Protección retenida entera.
- Lo entregado al profesional nunca incluye Protección: `delivered_cents` sigue siendo solo trabajo y la
  restricción `payment_movements_concept_kind` impide un movimiento `delivered` que no sea de trabajo.

## Esquema (migraciones `20261129100000`–`20261129100300`)

- `public.appointment_proposals.protection_cents` (columna generada): lo que el cliente pagaría de Protección
  si confirma con pago integrado. La app la lee con la propuesta; no recalcula la regla.
- `public.appointment_payments.protection_paid_cents`, `protection_refunded_cents`: retenida = pagada −
  devuelta. El invariante del trabajo no cambia (`paid = pending + refunded + delivered`).
- `public.payment_movements.concept`: `work` (los de siempre), `protection` (`paid`/`refunded`),
  `warranty` y `compensation` (siempre `refunded`: pagos del fondo al cliente). `change_id` es único por
  concepto; la cancelación deja como mucho un movimiento por concepto; `compensation` como mucho uno por
  cita; `warranty` lleva `warranty_claim_id` (único).
- `private.appointment_marks` (respuesta de `start_work`/`cancel_appointment`) añade
  `protection_refunded_cents`.
- `private.incident_review` (panel) añade `concept` a cada movimiento y la Protección al pago.

## Fondo de Protección

Cifra derivada, no una cuenta: Protección cobrada − Protección devuelta − garantías − compensaciones.
Puede ser negativa.

- `private.protection_fund() → jsonb` (sin permisos para clientes): `charged_cents`, `refunded_cents`,
  `warranty_cents`, `compensation_cents`, `balance_cents`. Pensada para el cuadro de ingresos (#93).
- `public.admin_protection_fund() → jsonb`: lo mismo, solo administradores (`42501 permission_denied`).

## Compensación por ausencia

`admin_decide_incident_performance(p_incident_id, 'not_performed', p_reason)` en una cita con pago integrado
registra además (`private.compensate_absence`), una sola vez por cita: la devolución de la Protección
retenida y una compensación de 1000 céntimos del fondo. El dinero del trabajo no cambia aquí: sigue
dependiendo del reparto de la incidencia (`admin_settle_incident`, #31). En el pago directo no ocurre nada.

## Reclamación de garantía

Entidad propia, distinta de la incidencia (la incidencia sigue siendo para antes de liberar el pago).

- `public.warranty_claims(id, appointment_id, client_id, professional_id, request_id, description, status
  open|resolved, amount_cents, reason, resolved_by, resolved_at, created_at)`. Una abierta por cita
  (`warranty_claims_one_open`). La leen los dos participantes y los administradores. La resolución no se
  edita nunca, ni con SQL de confianza (`42501 warranty_resolution_locked`).
- `public.warranty_claim_evidence`: copia de los mensajes del chat aportados (texto, foto o vídeo), solo
  añadir. Storage firma esos archivos para la revisión (`public.can_read_warranty_evidence`).
- `public.open_warranty_claim(p_appointment_id uuid, p_request_id uuid, p_description text,
  p_message_ids uuid[], p_visibility_acknowledged boolean) → jsonb` (fila + `warranty_claim_evidence`,
  la misma forma que el embed de la tabla). Reintentar con la misma clave devuelve la misma reclamación.
  Errores:
  - `42501 permission_denied`: no es el cliente, o un mensaje no es de la conversación de la cita;
  - `22023 visibility_not_acknowledged`, `22023 invalid_claim` (descripción vacía o > 2000), `22023 retry_conflict`;
  - `PT409 not_integrated` (pago directo o sin pago), `PT409 incompatible_state` (cita no cerrada),
    `PT409 warranty_expired` (cerrada hace más de 30 días), `PT409 claim_open`.
- `public.admin_warranty_claims(p_status 'open'|'resolved'|'all' = 'open') → jsonb[]` (solo
  administradores, omite sus propias citas; `22023 invalid_status`). Cada elemento: la reclamación, la cita
  (sin lugar exacto), las condiciones aceptadas, `payment` (`agreed_cents`, `work_cents` = pagado − devuelto,
  `delivered_cents`, `protection_cents` retenida, `max_amount_cents`) y las pruebas.
- `public.admin_resolve_warranty_claim(p_claim_id uuid, p_amount_cents integer, p_reason text) → jsonb`
  (misma forma). Importe entre 0 y lo pagado por el trabajo y no devuelto, menos garantías anteriores de la
  misma cita. Lo paga el fondo (movimiento `warranty`), aunque quede en negativo; no toca lo entregado, las
  reseñas ni la cita. Avisa al cliente y al profesional (evento `warranty_resolved` → aviso persistente y
  push, ambos con `amount_cents` y `reason`: es el único push que lleva texto libre). Repetir la misma resolución la devuelve. Errores: `42501 permission_denied`,
  `22023 reason_required`, `22023 claim_not_found`, `22023 invalid_amount`, `PT409 decision_already_recorded`.

## App (Kotlin)

- `AppointmentProposal.protectionCents`, `AppointmentPayment.protectionPaidCents/protectionRefundedCents`.
- `ProtectionBreakdown`: el cliente ve `ForClient(trabajo, Protección, total)` («Trabajo + Protección =
  total»); el profesional `ForProfessional(trabajo)` con «El cliente paga aparte la Protección».
  El diálogo de pago integrado muestra el desglose y «Qué cubre la Protección»; el de pago directo indica
  que no lleva Protección.
- Cambio de precio: `ChangeEffect.PayDifference/Refund/NewPayment` llevan `protectionCents` y `ChooseMode`
  `integratedProtectionCents`; el cliente lee la diferencia de Protección junto a la del trabajo. La app la previsualiza
  con la misma regla que `private.protection_cents` y `accept_change` (comentario en `Appointments.kt`);
  el servidor sigue siendo quien la aplica.
- `WarrantyClaims.open(...)` (`SupabaseWarrantyClaims`), `WarrantyFailure` (`ACCESS`, `INVALID`,
  `NOT_INTEGRATED`, `EXPIRED`, `STALE`, `ALREADY_OPEN`, `RETRY_CONFLICT`) y
  `Appointment.warrantyEligibility(accountId, now)`. «Reclamar garantía» aparece en la cita cerrada con pago
  integrado del cliente durante 30 días; la app envía la descripción y las fotos del chat que el cliente marque
  como pruebas (`warrantyEvidenceChoices`: fotos de la conversación, la más reciente primero).
- Aviso: `NoticeTopic.WARRANTY` para el evento `warranty_resolved`; la lista de avisos y la notificación muestran
  «Importe: … Motivo: …» (`WarrantyResolution`, texto `notices_warranty_resolution`).
- Textos `protection_*`, `warranty_*` (con `warranty_evidence_*`), `notices_topic_warranty` en ES/EN/FR/DE.

## Panel

En la sección Incidencias, debajo de las incidencias, «Reclamaciones de garantía»: lista (abiertas o
historial), pruebas, importe del trabajo y Protección, y resolución con importe 0..máximo, motivo y
confirmación. Los movimientos de las incidencias distinguen Protección, garantía y compensación.

## Pruebas

- pgTAP: `supabase/tests/protection.test.sql`, `supabase/tests/protection_coverage.test.sql`; ajustadas a los
  movimientos por concepto: `payments`, `appointment_changes`, `appointment_changes_started`,
  `appointment_clock`, `appointment_completion`, `appointment_start_cancel`, `incidents`, `incident_resolution`.
- Kotlin: `ProtectionTest`, `NoticesTest`.
- Vitest: `panel/src/Warranty.test.tsx`, `panel/src/api.test.ts`.
