# Datos de demostración — #94

Subissue de #90. Vocabulario en `GLOSSARY.md`; reglas de dinero en `docs/proteccion-contrato.md` y de planes en
`docs/suscripcion-contrato.md`. Todo es inventado y el dinero, simulado.

## Qué crea

`scripts/demo_data.py` prepara la base de la presentación para que el Cuadro de ingresos, las Estadísticas y las
Analíticas del negocio tengan datos:

- **20 profesionales**: una cuenta por cada perfil ficticio del catálogo **sin dueño** (índices 1–20 de
  `prepare_catalogue.py`). El perfil 0 (la cuenta de demo de David, con dueño) no se toca nunca.
- **12 clientes**.
- Cada cuenta: correo confirmado `nombre.apellido@teloarreglo.test`, contraseña común `DEMO_PASSWORD`, nombre de
  persona (distinto del nombre del negocio), casa en una calle real de su concejo con número, piso y puerta
  inventados, y teléfono de contacto correlativo desde `+34 600 000 000` (profesionales primero, después clientes).
  Los profesionales tienen además una agenda de lunes a sábado.
- **Planes**: 6 Pro y 3 Pro Asistente; el resto, Gratis.
- **Tres meses de historial** (90 días hasta el día anterior a la fecha de referencia):
  - unas 96 citas cerradas con conversaciones que tienen sentido para cada oficio (problema, pregunta del
    profesional, detalle, propuesta y agradecimiento) y algunas conversaciones que no acaban en cita;
  - 70 % con pago integrado y Protección, el resto con pago directo;
  - reseñas coherentes con el oficio (la valoración del perfil se recalcula);
  - 2 reclamaciones de garantía resueltas: una pagada (la mitad del trabajo, desde el fondo) y otra rechazada;
  - 1 ausencia: incidencia «no realizada» con devolución del trabajo, de la Protección y compensación de 10 €;
  - contadores diarios de apariciones en búsquedas para las Estadísticas y los oficios más buscados.
- **Visitas próximas**: una cita confirmada por cada profesional Pro Asistente, en los tres días siguientes a la fecha
  de referencia (10:00, 12:00 y 17:00; dos con pago integrado y una directa), con un cliente al que ya atendió. Sirven
  para enseñar en directo la confirmación de visita («¿Estarás en casa?» dos horas antes y «El cliente confirmó»).
  Se acordaron antes de la fecha de referencia; solo su inicio queda por delante.
- Los tiempos de respuesta dependen del plan (Pro Asistente responde antes). Nadie escribe de madrugada.

Riesgo aceptado: los teléfonos desde 600 000 000 pueden ser de personas reales. **No pulses «Llamar»** con estas
cuentas durante la demo.

## Uso

```bash
python3 scripts/demo_data.py                 # prueba en seco: imprime el plan, no se conecta a nada
python3 scripts/demo_data.py --json          # el plan completo en JSON
python3 scripts/demo_data.py --apply         # escribe en el proyecto de la presentación tras confirmar
python3 scripts/demo_data.py --reset         # borra solo lo que creó el script, tras confirmar
```

- `--apply` y `--reset` usan `PRESENTATION_SUPABASE_URL`, `PRESENTATION_SUPABASE_PUBLISHABLE_KEY` y
  `PRESENTATION_SUPABASE_SERVICE_ROLE_KEY` de `.env`; `--apply` necesita además `DEMO_PASSWORD` (8 caracteres o
  más). Están documentadas en `.env.example`. La contraseña nunca se imprime ni se escribe fuera de `.env`.
- Contra un proyecto remoto, el script muestra la URL y **solo escribe si tecleas exactamente su host**
  (`xxxx.supabase.co`). Cualquier otra respuesta no escribe nada.
- `--local` usa la pila local (`supabase status`) sin pedir confirmación; solo admite loopback.
- `--anchor AAAA-MM-DD` fija la fecha de referencia (por defecto, hoy en Madrid). Con la misma fecha, dos pruebas en
  seco imprimen exactamente el mismo plan.
- Antes del primer `--apply` remoto hay que desplegar la migración `20261129400000_demo_data.sql`
  (`supabase db push --remote`, ver README) y tener al menos una cuenta administradora: las resoluciones de la
  garantía y de la ausencia se atribuyen a la administradora más antigua del proyecto.

## Repetir y deshacer

- Todos los identificadores son `uuid5` de un espacio de nombres propio. Repetir `--apply` no duplica nada: las
  filas que ya existen se dejan como están (`on conflict do nothing`), las cuentas existentes recuperan la contraseña
  de `DEMO_PASSWORD` y los datos de cuenta se vuelven a guardar con los mismos valores.
- `--reset` borra:
  - las conversaciones **entre dos cuentas de demo** y todo lo que cuelga de ellas (también lo que esas cuentas
    hayan añadido durante la presentación: mensajes, citas, cambios, avisos, reseñas, incidencias y
    reclamaciones), incluidas las visitas próximas con su confirmación de visita;
  - los contadores de búsqueda del plan;
  - el dueño, el plan y la agenda de los 20 perfiles reclamados, que vuelven al catálogo sin dueño;
  - las 32 cuentas, solo si su correo coincide con el del plan.
- `--reset` no borra el catálogo ni toca el perfil 0, ni ninguna conversación con una cuenta que no sea de demo. Si
  una cuenta de demo habló con una cuenta real durante la presentación, esa conversación se conserva y la cuenta de
  demo no se puede borrar (el script lo informa).

## RPC (migración `20261129400000_demo_data.sql`)

Solo `service_role` puede ejecutarlas; `anon` y `authenticated` reciben `42501`.

### `public.demo_data_load(p_plan jsonb) → jsonb`

- `p_plan`: `{administrator_placeholder, owners: [{profile_id, owner_id}], plans: [{profile_id, plan}],
  rows: {tabla: [filas]}}` (lo que genera `demo_data.load_payload`). No lleva nombres, correos ni contraseñas.
- Tablas admitidas, en este orden: `conversations`, `chat_messages`, `conversation_reads`, `appointments`,
  `appointment_proposals`, `agenda_reservations`, `appointment_payments`, `reviews`, `private.review_sources`,
  `incidents`, `warranty_claims`, `warranty_claim_evidence`, `payment_movements`, `private.search_appearances`.
- Reclama un perfil solo si no tiene dueño (o ya es de la misma cuenta de demo) y la cuenta existe.
- Los mensajes del historial no generan avisos. La cita conserva cuándo se compartió la dirección; la zona
  aproximada la sigue calculando el servidor.
- Devuelve `{tabla: filas insertadas}`; una segunda carga devuelve ceros.
- Errores: `table_not_allowed` (22023), `plan_without_owner` (22023), `profile_unavailable` (PT409, perfil con
  otro dueño), `administrator_required` (PT409, no hay ninguna administradora). Un error no escribe nada.

### `public.demo_data_reset(p_selection jsonb) → jsonb`

- `p_selection`: `{accounts: [{id, email}], owners: [{profile_id, owner_id}], search_appearances: [{profile_id,
  day, trade}]}` (lo que genera `demo_data.reset_selection`).
- Borra lo descrito en «Repetir y deshacer», incluidas las filas que la app nunca puede borrar (reseñas,
  incidencias, reclamaciones y sus pruebas), y recalcula la valoración de los perfiles liberados.
- Devuelve el número de filas borradas por tabla y `profiles` (perfiles liberados).

## Comprobación

- `python3 -m unittest scripts/test_demo_data.py` (sin red): dos pruebas en seco iguales; el plan cumple la
  especificación (cuentas, teléfonos, planes, 70 %, garantías, compensación, fechas); `--reset` solo selecciona lo
  del plan y nunca el perfil 0; sin teclear el host no se escribe nada.
- `supabase/tests/demo_data.test.sql` (pgTAP): permisos, perfil con dueño, tablas no admitidas, carga sin avisos e
  idempotente, atribución a una administradora, fondo de Protección, reset que conserva lo ajeno.
- Tras `python3 scripts/demo_data.py --apply --local`, `python3 scripts/contract_demo_data.py --local` entra con
  cada cuenta y comprueba nombre, casa (dentro de su concejo) y teléfono, planes, Estadísticas y Analíticas no
  vacías, el Cuadro de ingresos (fondo de Protección y `admin_revenue`, #93) como administradora, que una segunda carga no inserta nada y que el perfil
  0 conserva su dueño.
