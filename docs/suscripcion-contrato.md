# Suscripción simulada — #33

Escena de la suscripción opcional de 5 €/mes (historias 73–75). Es una propuesta comercial
simulada: no hay compra, renovación, facturación ni datos bancarios, y el perfil gratuito conserva
todo lo que tenía.

## Interfaz compartida

Migración: `supabase/migrations/20261122003300_subscription_simulation.sql`.

- `private.subscription_simulations(profile_id, active, updated_at)`: sin permisos para `anon` ni
  `authenticated`. No tiene columnas de tarjeta, banco, factura, importe cobrado ni renovación; una
  prueba pgTAP (`columns_are`) lo fija.
- `public.my_subscription() → jsonb | null` (solo `authenticated`). Devuelve `null` si la cuenta no
  tiene perfil profesional. Campos: `profile_id`, `price_cents` (500, entero en céntimos),
  `currency` (`EUR`), `period` (`month`), `simulated` (bool), `charged` (siempre `false`),
  `featured_zones` (cobertura `[{code,name}]` de la última versión **aprobada**, o `[]`).
- `public.simulate_subscription(p_active boolean) → jsonb` (solo `authenticated`). Mismo resultado.
  Es idempotente y nunca cobra. Errores: `42501 permission_denied` sin sesión,
  `42501 professional_profile_required` sin perfil profesional, `22023 invalid_choice` si
  `p_active` es nulo.

Qué NO se concede ni se cambia:

- La simulación no modifica `private.professional_profiles` (estado de revisión), `public.approved_profiles`
  (valoración, reseñas, cobertura) ni los datos de búsqueda. La suscripción no compra verificación.
- «Destacado» no se inserta en los resultados de la búsqueda cercana ni del catálogo: la búsqueda por
  proximidad no cambia. La escena muestra una vista previa etiquetada y las zonas donde podría
  aparecer, derivadas de la cobertura aprobada en el servidor. Un perfil pendiente o rechazado
  devuelve `featured_zones = []`, de modo que pagar no publica un perfil sin revisar.
- Si un ticket futuro muestra «Destacado» en resultados reales, debe leer `featured_zones` (o la misma
  regla) y mantener la etiqueta visible; no se promete posición fija ni clientes.

Frontera Kotlin: `es.teloarreglo.subscription.Subscriptions` (`mine()`, `simulate(active)`),
implementada por `SupabaseSubscriptions`. Fallos: `SubscriptionFailure.ACCESS` (401/403) frente a
`UNCONFIRMED` (cualquier otro error del servidor; la interfaz mantiene el último estado confirmado).
Interfaz: `SubscriptionCard` en la pantalla «Cuenta» de una cuenta con perfil profesional.
Textos: claves `subscription_*` en ES/EN/FR/DE.

## «Destacado» visible para clientes (23 de noviembre de 2026)

Sustituye la segunda viñeta de «Qué NO se concede»: con la suscripción simulada activa, el «Destacado»
ya aparece en resultados reales. Migración `supabase/migrations/20261123012620_featured_profiles.sql`.

- Regla única (`private.is_featured`): suscripción simulada activa **y** versión pública aprobada en
  `approved_profiles` con cobertura no vacía; es la misma fuente que `featured_zones`. Un perfil sin
  versión aprobada nunca es destacado aunque se suscriba.
- `public.is_featured(p_profile_id uuid) → boolean` (`anon`, `authenticated`): solo la insignia del perfil.
- `public.featured_candidates(p_ine_code, p_trade)` (solo `service_role`): subconjunto destacado de
  `search_candidates`, por tanto solo en concejos de su cobertura aprobada y de su oficio.
- Búsqueda cercana: la Edge Function coloca primero los destacados del concejo (entre ellos por distancia),
  después el resto por proximidad, sin repetir perfiles y con el mismo límite de página; cada resultado
  lleva `featured`. La distancia mostrada no cambia. No se promete posición fija ni clientes.
- Android: insignia «Destacado» (`FeaturedBadge`) en la lista de cercanos, título y color del marcador del
  mapa, y cabecera del perfil público (`Catalogue.featured(id)`; si falla, no se muestra). El catálogo
  general por oficio (sin zona) no muestra insignia, porque no hay concejo con el que aplicar la regla.

## «Perfil destacado» en el listado principal (24 de noviembre de 2026)

Decisión de David. Sustituye la última frase de la sección anterior: el catálogo general por oficio también
muestra los destacados. Migración `supabase/migrations/20261124010000_catalogue_featured.sql`; pgTAP
`supabase/tests/catalogue_featured.test.sql`.

- `public.catalogue(p_trade, p_id)` devuelve las mismas columnas públicas más `featured boolean`
  (misma regla `private.is_featured`) y ordena destacados primero y después por `name, profile_id`, con
  o sin filtro de oficio. Como el catálogo no tiene concejo, aquí no se aplica la regla de zona.
- Android: `PublicProfile.featured`; la tarjeta destacada usa `secondaryContainer` con borde `primary` del
  tema y la etiqueta «Perfil destacado» (`catalogue_featured_profile`, ES/EN/FR/DE). El filtro de texto
  local conserva el orden del servidor. La lista de cercanos ya ordenaba destacados primero.
- No se promete posición fija, exclusividad ni clientes.

## Búsqueda única y zona informativa (25 de noviembre de 2026)

Decisión de David ([ADR 0001](adr/0001-zona-de-trabajo-informa.md)). Sustituye la viñeta «Búsqueda cercana» de la sección del 23-11 y el uso de
`featured_candidates` en la búsqueda:

- La búsqueda devuelve a todos los perfiles del oficio por distancia (`search_all_candidates`, con `in_zone` y
  `featured`). Solo los destacados cuya zona de trabajo incluye el concejo van primero (entre ellos por
  distancia); un destacado fuera de su zona va mezclado con el resto y sin resalte (`featured: false`).
- `featured_zones` sigue siendo la zona de la versión aprobada, que desde esta fecha el propietario cambia sin
  revisión (`set_my_work_zone`, ver [revisión de perfiles](revision-perfiles-contrato.md#zona-de-trabajo-sin-revisión--25-de-noviembre-de-2026)).
- Sin sesión, la búsqueda usa el orden del catálogo (destacados primero) hasta que se elige «Ordenar por cercanía».

## Planes Gratis / Pro / Pro Asistente — #92 (29 de noviembre de 2026)

Decisión de David (spec #90, [especificación](especificacion.md) § «Actualización: modelo de ingresos»). Sustituye el
interruptor activo/inactivo por un **plan**; todo sigue simulado, con efecto inmediato y sin cobro.

Migraciones: `20261129200000_subscription_plans.sql`, `20261129200100_statistics.sql`,
`20261129200200_assistant.sql`. pgTAP: `subscription_plans`, `statistics`, `assistant` (y `subscription`,
`agenda_destacado`, `catalogue_featured` adaptados). Confirmación de visita: [avisos](avisos-contrato.md#confirmación-de-visita--92).

### Plan

- `private.subscription_simulations(profile_id, plan, updated_at)`: `plan in ('free','pro','assistant')`. La
  migración pasa a `pro` las suscripciones que estaban activas. Sigue sin columnas de pago.
- `private.plan_at_least(profile, needed) → boolean`: **única** regla de plan (cada plan incluye el anterior; falso
  para un plan desconocido). El orden sale solo de `private.plan_catalogue()` (`private.plan_rank(plan)`). La usan
  Estadísticas, Analíticas, Asistente y confirmación de visita. `private.profile_plan(profile)` devuelve el plan
  (`free` sin fila).
- `public.my_subscription()` añade `plan`, `price_cents` (del plan actual: 0, 500 o 1500) y `plans`
  `[{id, price_cents, benefits[]}]` con las ventajas `featured`, `statistics`, `analytics`, `assistant`,
  `visit_confirmation`. `simulated` = plan de pago.
- `public.set_my_plan(p_plan text) → jsonb` (`authenticated`): idempotente. Errores: `42501 permission_denied`,
  `42501 professional_profile_required`, `22023 invalid_choice`.
- `public.simulate_subscription(p_active)` se conserva para apps antiguas: `true` = Pro (mantiene un plan de pago ya
  elegido), `false` = Gratis.
- **Destacado** (`private.is_featured`): cualquier plan de pago, con el resto de la regla igual (versión aprobada con
  zona de trabajo).

### Estadísticas (Pro) y Analíticas del negocio (Pro Asistente)

Solo del propio perfil (sin parámetro de perfil) y solo cifras: nunca direcciones, teléfonos, nombres ni clientes.
La app pinta el esqueleto según el plan, no según el error: un bloque que el plan no incluye ni se pide.

- `public.my_statistics() → jsonb` (`authenticated`): `{month 'YYYY-MM', search_appearances, new_conversations,
  appointments}` del mes en curso (Europe/Madrid). Citas = confirmadas o posteriores (nunca pendientes ni canceladas)
  cuyo inicio actual cae en el mes. Error propio: `42501 statistics_plan_required`.
- `public.my_business_analytics() → jsonb` (`authenticated`), seis meses naturales hasta el actual:
  `months[{month, integrated_cents, direct_cents}]` (citas confirmadas o posteriores, por mes del inicio; pago
  integrado: trabajo realmente pagado menos lo devuelto, `paid_cents − refunded_cents`; trato directo: `agreed_cents`), `average_cents`, `conversion {conversations, with_appointment, rate_percent}`,
  `response {own_band, zone_band}` (tramos del tiempo de respuesta: el suyo y la mediana de los demás perfiles cuya zona
  comparte algún concejo), `top_trades[{trade,count}]` (oficio de las búsquedas en que aparece) y
  `top_concejos[{code,name,count}]` (concejo de sus solicitudes de cita), tres como máximo. Error propio:
  `42501 analytics_plan_required`.
- Apariciones: `private.search_appearances(profile_id, day, trade, appearances)`, contador diario agregado sin quién
  buscó (`trade = ''` sin filtro de oficio). `public.record_search_appearances(p_profile_ids uuid[], p_trade text)`
  (solo `service_role`) lo incrementa una vez por perfil y búsqueda; lo llama `search-professionals` tras ordenar, y un
  fallo ahí no hace fallar la búsqueda. La lista sin sesión (orden del catálogo) no cuenta.
- El cálculo de la mediana se separa en `private.response_median_seconds` / `private.response_band_of` sin cambiar
  el resultado de `response_band` (#76).

### Asistente (Pro Asistente)

- `private.assistant_drafts(profile_id, conversation_id, kind, created_at)`: un borrador cuenta al reclamarlo, aunque
  luego salga simulado.
- `public.assistant_quota() → {available, used, limit: 30, remaining}` (`authenticated`).
- `public.claim_assistant_draft(p_conversation_id, p_kind 'message'|'proposal')` (`authenticated`, lo llama la Edge
  Function con la sesión del profesional): solo el profesional de la conversación, con Pro Asistente, 30 al día
  (Europe/Madrid). Errores: `42501 permission_denied`, `42501 assistant_plan_required`, `22023 invalid_choice`,
  `PT429 assistant_daily_limit`.
- `public.assistant_context(p_conversation_id) → {context}`: `context` = últimos 40 mensajes
  (`author client|professional`, texto, ruta de foto), servicios y precios del perfil, la última solicitud
  (`problem`, horas, estado) y los huecos libres de 7 días (`agenda.free`, ventanas menos reservas; 09:00–19:00 si no
  hay horario). **Nunca** selecciona dirección, teléfono de contacto ni nombre del cliente, y los borra en la propia base
  de datos (con la calle y número, los 9 últimos dígitos, cada palabra del nombre y cualquier número de 9 o más cifras)
  del texto libre (mensajes y `problem`): esos datos nunca salen hacia quien llama.
- Edge Function `assistant-draft` (`verify_jwt = true`): `POST {conversation_id, kind}` con la sesión del
  profesional → `200 {kind, simulated, remaining, text? | proposal? {scope, amount_cents, start_at,
  duration_minutes}}`. Reclama, lee el contexto ya limpio, vuelve a borrar cualquier número de 9 o más cifras, y
  llama a Claude Haiku (`claude-haiku-5-5`, secreto `ANTHROPIC_API_KEY`; la propuesta usa la herramienta forzada
  `proposal_draft`; hasta 3 fotos como imagen). Sin clave, ante error o respuesta inválida: borrador simulado
  (`simulated: true`). Errores: `401 unauthorized`, `400 invalid_input`, `403 assistant_plan_required |
  permission_denied`, `429 assistant_daily_limit`, `503 service_unavailable`. Nunca envía nada al chat.
- Paso manual por proyecto (no hecho): `supabase functions deploy assistant-draft` y, si se quiere Claude real,
  `supabase secrets set ANTHROPIC_API_KEY=…`.

### Android

- `Subscriptions.setPlan(plan)`, `Subscription.plan` / `plans`; `SubscriptionCard` con tabla comparativa y un botón por
  plan (`subscription_plan_<id>`); exportación de agenda y plantillas siguen solo anunciadas.
- `StatisticsCard` (Ajustes › Estadísticas, `statistics.StatisticsSource` / `loadStatisticsScreen`): un bloque que el
  plan no incluye es un esqueleto con candado y «Ver planes», que abre la tarjeta de planes.
- `assistant.HttpAssistant` + `AssistantDraftButton`: «Borrador» en la caja del chat (`composerWithDraft`) y en el
  formulario de propuesta (`proposalFormFill`); muestra cuántos quedan y avisa si es simulado.
- Textos: claves `plan*`, `plans_*`, `statistics_*`, `analytics_*`, `assistant_*` en ES/EN/FR/DE.
