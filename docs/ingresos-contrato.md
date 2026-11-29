# Cuadro de ingresos — #93

Subissue de #90. Vocabulario en `GLOSSARY.md` («Cuadro de ingresos», «Protección», «Fondo de Protección»,
«Pago integrado», «Pago directo»); especificación en `docs/especificacion.md` § «Actualización: modelo de
ingresos (29-11-2026)». Todo el dinero es simulado y en céntimos de euro.

## `public.admin_revenue() → jsonb`

Solo administradores (`42501 permission_denied`; `anon` no tiene permiso de ejecución). Lectura sin efectos.
Migración `20261129300000_revenue_dashboard.sql`; pruebas en `supabase/tests/revenue_dashboard.test.sql`.

```json
{
  "plans": {
    "free":      { "price_cents": 0,    "subscribers": 11 },
    "pro":       { "price_cents": 500,  "subscribers": 6 },
    "assistant": { "price_cents": 1500, "subscribers": 3 }
  },
  "mrr_cents": 7500,
  "protection": { "charged_cents": 4250, "refunded_cents": 425, "warranty_cents": 8500,
                  "compensation_cents": 1000, "balance_cents": -5675 },
  "payments": { "integrated_count": 7, "direct_count": 3, "app_volume_cents": 63425 }
}
```

- `plans`: precios de `private.plan_catalogue()` (#92). Suscriptores = perfiles profesionales por
  `private.profile_plan`; un perfil sin fila en `private.subscription_simulations` está en Gratis.
- `mrr_cents`: Σ precio × suscriptores (ingresos mensuales recurrentes simulados).
- `protection`: `private.protection_fund()` (#91). `balance_cents = charged − refunded − warranty −
  compensation`; puede ser negativo. «Pagos del fondo» en el panel = `warranty_cents + compensation_cents`.
- `payments`: citas con registro de pago (`appointment_payments`) por modo, incluidas las canceladas;
  `app_volume_cents` = Σ movimientos `paid` (trabajo + Protección), bruto, sin restar devoluciones.

## Panel

Sección **Ingresos** (solo administradores), junto a Perfiles e Incidencias (`panel/src/Revenue.tsx`).

- **Cifras actuales**: lo anterior; el saldo del fondo se pinta en rojo (`.figure.negative`) si es negativo;
  el porcentaje de pago integrado frente a directo se calcula en el panel.
- **Escenario simulado**: función pura `project()` en `panel/src/scenario.ts`, sin servidor, con los precios
  de los planes y la regla de la Protección como constantes (reflejo de `private.plan_catalogue` y
  `private.protection_cents`). Deslizadores: profesionales, % Pro, % Pro Asistente (limitado a 100 − % Pro),
  citas por profesional al mes, % pago integrado, importe medio y % reclamaciones. Proyecta un mes:
  planes, Protección, ingresos totales (planes + Protección), reclamaciones pagadas y saldo del fondo.
  Supuesto prudente: cada reclamación pagada devuelve el importe medio entero desde el fondo. Siempre
  etiquetado «escenario simulado»; no presenta rentabilidad demostrada.
- Textos en `panel/src/i18n.ts` (ES, EN, FR, DE).
