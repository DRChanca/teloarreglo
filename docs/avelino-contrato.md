# Avelino — contrato

Especificación: [Avelino: consultor que recomienda profesionales y prepara la solicitud de cita](https://github.com/DRChanca/teloarreglo/issues/103).
Tickets: #104 (tipo de problema), #105 (Consulta en la base), #106 (recomendación), #107 (Edge Function), #108
(pantalla), #109 (tarjetas y envío), #110 (este documento y despliegue). Rama `avelino`.
Vocabulario en `GLOSSARY.md`: «Avelino», «Consulta», «Recomendación», «Tipo de problema», «Experiencia en el
problema», «Solicitud de cita». Decisiones: [ADR 0004](adr/0004-historial-de-avelino-en-el-servidor.md) y
[ADR 0005](adr/0005-la-recomendacion-de-avelino-no-se-compra.md).
Estado (29-11-2026): **Edge Function desplegada en `teloarreglo-pruebas`; migraciones sin aplicar en el remoto.**
Ver [comprobacion-avelino.md](comprobacion-avelino.md).

Avelino es un consultor dentro de la app Android: el cliente le cuenta un problema de su casa con texto y hasta 3
fotos, Avelino pregunta como mucho 3 veces, da un consejo de seguridad si hay peligro, recomienda hasta 3
profesionales cerca de la casa y deja preparada la solicitud de cita. El cliente elige, fija fecha y franja,
revisa y envía; Avelino nunca envía nada. Sin clave de Anthropic responde un guion simulado.

## Piezas

| Pieza | Quién la usa | Qué hace |
| --- | --- | --- |
| `private.problem_types()` | nadie fuera del servidor | Catálogo fijo de los 25 códigos `oficio.tipo`. |
| `appointments.problem_type` | participantes de la cita (lectura) | Tipo de problema opcional de la cita; solo lo rellena una solicitud preparada por Avelino. |
| `request_appointment(…, p_problem_type text default null)` | `authenticated` | La solicitud de siempre con un tipo opcional. |
| `recommendation_facts(p_profile_ids, p_problem_type)` | solo `service_role` | Valoración, reseñas y experiencia en el problema de una lista de perfiles. |
| `claim_avelino_message(…)` | `authenticated` (lo llama la Edge Function con la sesión del cliente) | Reclama un turno: crea la Consulta, valida, cuenta límites, limpia el texto, devuelve historial y estado. |
| `save_avelino_turn(…)` | solo `service_role` | Guarda un intercambio completo. |
| `avelino_consultation()` | `authenticated` (app) | La Consulta abierta tal como la ve el cliente. |
| `avelino_quota()` | `authenticated` (app y Edge Function) | Mensajes usados y restantes hoy. |
| `close_avelino_consultation()` | `authenticated` (app y Edge Function) | «Nueva consulta». |
| `can_write_avelino_photo(p_path)` | política de Storage | Decide si el cliente puede subir una foto a esa ruta. |
| Bucket `avelino-photos` | cliente propietario | Fotos de la Consulta. |
| Edge Function `avelino` | app (sesión del cliente) | Un turno de la conversación. |

Migraciones: `20261129500000_problem_type.sql` (#104), `20261129600000_avelino_consultation.sql` (#105) y
`20261129700000_avelino_turn_view.sql` (#110). Las dos últimas usan `private.assistant_scrub`, que crea
`20261129200200_assistant.sql`: deben ir detrás de ella.

## Tipo de problema y experiencia (#104)

- **Catálogo** (`private.problem_types()`, sin valor «otro»). La misma lista vive en
  `supabase/functions/avelino/problem_types.ts` (una prueba la compara con la migración) y en
  `app/src/main/java/es/teloarreglo/avelino/ProblemTypes.kt` (etiquetas en es, de, en y fr):

  | Oficio | Códigos |
  | --- | --- |
  | Fontanería | `plumbing.leak`, `plumbing.toilet`, `plumbing.water_heater`, `plumbing.drain` |
  | Electricidad | `electrical.fault`, `electrical.lighting`, `electrical.panel` |
  | Carpintería | `carpentry.doors`, `carpentry.furniture`, `carpentry.wood_floor` |
  | Pintura | `painting.rooms`, `painting.damp`, `painting.textured_walls`, `painting.varnish` |
  | Albañilería | `masonry.bathroom`, `masonry.tiles`, `masonry.cracks`, `masonry.small_works` |
  | Mantenimiento general | `general.assembly`, `general.blinds`, `general.sealing` |
  | Limpieza | `cleaning.post_construction`, `cleaning.windows`, `cleaning.deep`, `cleaning.upholstery` |

- **Columna** `public.appointments.problem_type text`, nula o del catálogo (`appointments_problem_type_check`).
  Las citas manuales y las anteriores quedan nulas y nunca cuentan. La interfaz no la muestra.
- **Solicitud**: `public.request_appointment(p_conversation_id uuid, p_request_id uuid, p_problem text, p_start
  timestamptz, p_end timestamptz, p_address text, p_lat double precision, p_lng double precision, p_problem_type
  text default null) → jsonb`. Sustituye a la firma de 8 argumentos; sin tipo funciona como antes. Error nuevo:
  `22023 invalid_problem_type` si el código no está en el catálogo o su oficio no es uno de los del perfil.
  Un reintento con la misma `p_request_id` y otro tipo da `22023 retry_conflict`.
- **Datos de recomendación**: `public.recommendation_facts(p_profile_ids uuid[], p_problem_type text) → table
  (profile_id uuid, rating numeric, review_count integer, experience integer)`, solo `service_role`. Una fila por
  perfil aprobado de la lista (ids repetidos o desconocidos no añaden nada), en orden de `profile_id`.
  `experience` = citas del perfil con ese tipo, en etapa `completed` y con `private.review_eligibility = 'enabled'`;
  sin ventana de tiempo; con tipo nulo vale 0. Tipo fuera del catálogo: `22023 invalid_problem_type`.
- La semilla de demostración (`scripts/demo_data.py`) pone tipo a cada escenario y lo copia a la cita.

## Consulta en la base (#105, #110)

Tablas en `private`, con RLS y sin permisos para `anon` ni `authenticated`; solo las tocan las RPC
`security definer`. Ni el profesional ni el administrador ven Consultas.

- `private.avelino_consultations(id, client_id, ine_code, prompt_version, created_at, closed_at)`: una abierta por
  cliente (índice único parcial). Se cierra con «Nueva consulta» o cuando la Edge Function encuentra otra versión del
  prompt, y se conserva.
- `private.avelino_turns(consultation_id, seq, client_text ≤ 2000, photo_paths ≤ 3, reply ≤ 4000, phase,
  recommendations jsonb[], request jsonb, api_messages jsonb[], simulated, usage jsonb, state jsonb, safety ≤ 1000,
  trade ≤ 100, problem_type, relaxed_min_rating, created_at)`, clave `(consultation_id, seq)`.
  `safety`, `trade`, `problem_type` y `relaxed_min_rating` los añadió #110 para que la app vuelva a mostrar el
  recuadro de seguridad, el oficio de «Abrir la Búsqueda» y la línea de experiencia al volver a entrar; los turnos
  anteriores los leen como nulos / `false`.
- `private.avelino_claims(id, client_id, consultation_id, created_at)`: un registro por mensaje contado.
- Límites como funciones: `private.avelino_daily_limit()` = 20, `private.avelino_consultation_limit()` = 20,
  `private.avelino_photo_limit()` = 3.
- **Estado entre turnos**: el `state` (jsonb) de cada turno es el de la Consulta tras ese turno; el reclamo devuelve
  el del último. Lo escribe y lo interpreta solo la Edge Function (`ConsultationState` en `conversation.ts`): fase,
  preguntas y búsquedas usadas, siguiente referencia, mapa `p1…pN → profile_id`, perfiles ya mostrados, tarjetas de
  la última recomendación, tipo de problema y si se relajó la valoración, elegidos, diagnóstico, fecha y franja.

### `public.claim_avelino_message(p_consultation_id uuid, p_text text, p_photos text[], p_prompt_version text, p_counts boolean default true) → jsonb`

Sesión del cliente; la llama la Edge Function antes de cada turno.

- `p_consultation_id`: la Consulta abierta; o el uuid que eligió la app para una nueva (sus fotos ya están subidas
  bajo ese id); o `null` (usa la abierta o abre una, sin fotos).
- `p_counts = false`: acciones de botón que no llaman a Claude. Texto opcional, sin fotos, no cuenta nada y nunca
  abre una Consulta.
- Comprueba, en este orden: sesión, casa guardada, versión, texto (obligatorio si cuenta; ≤ 2000), Consulta (propia,
  abierta), versión igual a la de la Consulta, tope de la Consulta, fotos (ruta, objeto existente en el bucket con su
  tipo y 1 B–2 MiB, no repetidas ni ya usadas), tope de fotos y límite diario. Serializa los reclamos de un cliente
  con un bloqueo consultivo.
- Devuelve `{consultation_id, created, seq, counted, text, photos, used, limit, remaining, messages_remaining,
  photos_remaining, prompt_version, state, history, context: {ine_code, concejo, today}}`:
  `text` es el texto sin datos privados (`private.assistant_scrub` con la dirección de la casa y su calle, el
  teléfono de contacto y sus 9 últimas cifras, el nombre de la cuenta y cada palabra suya, términos de 3 o más
  caracteres); `history` son todos los `api_messages` guardados, en orden; `state` es el del último turno o `null`;
  `today` es la fecha de Europe/Madrid. El contexto no lleva coordenadas.
- Errores: `28000 authentication_required`; `42501 permission_denied` (Consulta ajena); `22023` con
  `home_required`, `invalid_prompt_version`, `invalid_message`, `invalid_photo`, `avelino_photo_reused`,
  `avelino_photo_limit`, `avelino_consultation_closed`, `avelino_consultation_open` (id nuevo con otra abierta),
  `avelino_consultation_required` (botón sin Consulta), `avelino_prompt_changed` (no cuenta el mensaje),
  `avelino_consultation_full`; `PT429 avelino_daily_limit`.
- El mensaje cuenta al reclamarse aunque Claude falle después.

### `public.save_avelino_turn(p_consultation_id uuid, p_seq integer, p_client_text text, p_photo_paths text[], p_reply text, p_phase text, p_recommendations jsonb, p_request jsonb, p_api_messages jsonb, p_simulated boolean, p_usage jsonb, p_state jsonb, p_safety text default null, p_trade text default null, p_problem_type text default null, p_relaxed_min_rating boolean default false) → jsonb`

Solo `service_role`. Firma de 16 argumentos desde `20261129700000` (la de 12 se borró; una llamada con 12 sigue
valiendo por los valores por defecto). Devuelve `{consultation_id, seq, created_at}`.

- `p_seq` debe ser el siguiente turno; si otro turno de la misma Consulta ganó la carrera: `PT409 avelino_busy`.
  No exige reclamo previo.
- `p_phase`: `saludo | aclarando | recomendando | fecha | preparada | sin_resultados | fuera_de_oficio | derivada`.
  `p_recommendations` array o null; `p_request` objeto o null; `p_api_messages` array; `p_state` objeto.
- Errores: `22023 avelino_consultation_required`, `22023 avelino_consultation_closed`, `22023 invalid_turn`
  (no cumple un `check`), `PT409 avelino_busy`.

### `public.avelino_consultation() → jsonb`

Sesión del cliente. `null` si no tiene ninguna abierta; si no, `{id, created_at, messages_remaining,
photos_remaining, turns: [{seq, client_text, photo_paths, reply, phase, recommendations, request, simulated,
safety, trade, problem_type, relaxed_min_rating, created_at}]}`. **Nunca** devuelve `api_messages`, `usage` ni
`state`.

### `public.avelino_quota() → jsonb` y `public.close_avelino_consultation() → uuid`

- `avelino_quota()`: `{used, limit, remaining, resets_at}`; `resets_at` es la próxima medianoche de Europe/Madrid.
- `close_avelino_consultation()`: cierra la abierta y devuelve su id, o `null` si no había. Idempotente.

### Bucket `avelino-photos`

- Privado, `file_size_limit` 2 MiB, `image/jpeg` e `image/png`.
- Ruta `{uid}/{consultation_id}/{uuid}.jpg|.png`, uuids en minúsculas, extensión acorde al tipo.
- Subida (`avelino_photo_insert`, `can_write_avelino_photo`): solo el propietario, en su Consulta abierta o, si no
  tiene ninguna, en el id que la app va a abrir; 3 objetos por carpeta de Consulta como mucho.
- Lectura (`avelino_photo_read`): solo el propietario. Sin políticas de modificar ni borrar: las fotos quedan como
  se enviaron.

## Edge Function `avelino` (#107)

`supabase/functions/avelino/` (`verify_jwt = true`). Con la sesión del cliente reclama, lee las fotos, la cuota y
cierra; con la clave de servicio solo lee la casa, busca y guarda el turno (mismo esquema que el Asistente).

### Petición

```text
POST {SUPABASE_URL}/functions/v1/avelino
Authorization: Bearer <sesión del cliente>
{ "consultation_id"?: "<uuid>", "input": <entrada> }

entrada = { "type": "mensaje",    "text": "…", "photos"?: ["{uid}/{consultation_id}/{uuid}.jpg"] }  # texto ≤ 2000; ≤ 3 fotos; vacío solo con fotos
        | { "type": "elegir",     "refs": ["p1", "p2"] }                                        # 1–3 referencias
        | { "type": "fijar_cita", "fecha": "2026-12-02", "franja": "manana" | "tarde" }
        | { "type": "rechazar",   "text"?: "…" }                                                # «Ninguno me convence»
```

Sin `consultation_id` se usa la Consulta abierta, o se abre una si es un mensaje. Los botones nunca abren una
Consulta. Con fotos y sin Consulta abierta, la app elige el uuid de la nueva, sube las fotos bajo ese id y lo envía.

### Orden de un turno

1. Validar la forma de la entrada (`400 invalid_input`).
2. Reclamar con la sesión del cliente. Un mensaje se reclama contando. Un botón se reclama primero sin contar para
   leer el estado; solo si va al modelo (el primer «Ninguno me convence», ver «Fases») se reclama otra vez contando.
   Un mensaje solo con fotos se reclama con el texto de relleno `(foto)`, que no se guarda ni ve el modelo.
3. Leer la casa con la clave de servicio (sin casa: `409 home_required`).
4. `turn()` (`conversation.ts`): máquina de fases, llamada al modelo, búsqueda y validación.
5. Guardar el turno con la clave de servicio y responder.

### 200

```json
{"consultation_id":"…","seq":3,"simulated":true,"remaining":17,"messages_remaining":17,"photos_remaining":2,
 "view":{"message":"…","safety":null,"phase":"recomendando","problem_type":"plumbing.leak","relaxed_min_rating":false,
  "request":null,"trade":"plumbing","recommended":[{"ref":"p1","profile_id":"…","name":"Fontanería Nalón","rating":4.8,
  "review_count":31,"experience":3,"distance_band_m":3000,"in_zone":true,"response_band":null}]}}
```

- `remaining`: mensajes que quedan hoy; `messages_remaining` y `photos_remaining`: lo que queda en la Consulta.
- `view.safety`: si no es nulo, la app lo muestra destacado antes del mensaje. `view.trade`: oficio del diagnóstico,
  para «Abrir la Búsqueda». `view.recommended`: nulo salvo en el turno que muestra tarjetas.
- `view.request` (fases `fecha` y `preparada`): `{problem, problem_type, date, slot, start_time, end_time,
  profile_ids}`; `start_time`/`end_time` son `09:00–14:00` (mañana) o `15:00–20:00` (tarde), hora local.
- `simulated`: el texto lo escribió el guion simulado. Los turnos de botón que resuelve el servidor (elegir, fecha,
  segundo rechazo) llevan `false`.

### 429

```json
{"error":"avelino_daily_limit" | "avelino_consultation_full","consultation_id":"…" | null,"remaining":0,
 "messages_remaining":… | null,"photos_remaining":… | null,"resets_at":"…","view":{…aviso fijo, misma fase…}}
```

No se guarda nada ni se llama al modelo; elegir, fijar la fecha y enviar siguen funcionando.

### Errores `{ "error": "<motivo>" }`

| HTTP | Motivo |
| --- | --- |
| 400 | `invalid_input`, `action_not_allowed` (botón fuera de su fase), `invalid_refs`, `invalid_date`, `invalid_message`, `invalid_photo`, `avelino_photo_reused`, `avelino_photo_limit` |
| 401 | `unauthorized` (sin `Bearer` o sesión no válida) |
| 403 | `permission_denied` |
| 405 | `method_not_allowed` |
| 409 | `home_required`, `avelino_consultation_closed`, `avelino_consultation_open`, `avelino_consultation_required`, `avelino_busy` (recargar con `avelino_consultation()`), `avelino_prompt_changed` (la función ya cerró la Consulta: empezar otra) |
| 503 | `service_unavailable`: cualquier otro fallo (base, Storage, `invalid_turn`, `invalid_prompt_version`…); se registra solo el código y el mensaje del error |

Un fallo de Claude **no** es un error HTTP: da la respuesta segura de la fase (ver «Respuesta segura»).

## Fases y acciones (#100)

Fases guardadas por el servidor: `saludo · aclarando · recomendando · fecha · preparada · sin_resultados ·
fuera_de_oficio · derivada`. Claude propone una acción por turno de una lista cerrada y el servidor la valida contra
la fase:

| Fase | Acciones de Claude admitidas | Botones |
| --- | --- | --- |
| `saludo`, `aclarando`, `sin_resultados`, `fuera_de_oficio`, `derivada` | `preguntar`, `responder`, `recomendar`, `sin_resultados`, `fuera_de_oficio` | — |
| `recomendando` | `preguntar`, `responder`, `recomendar`, `sin_resultados`, `elegir` | `elegir`, `rechazar` |
| `fecha` | `pedir_fecha`, `preparar`, `responder` | `fijar_cita` |
| `preparada` | `responder` | — |

- `saludo` solo existe antes del primer turno: el saludo lo muestra la app y el primer mensaje pasa a `aclarando`.
- `recomendar` debe incluir exactamente las referencias de la búsqueda de ese turno; con resultados, cualquier otra
  acción no valida. `sin_resultados` exige una búsqueda vacía en ese turno. `elegir` solo referencias mostradas.
  `preparar` exige fecha de mañana a +60 días y franja `manana`/`tarde`.
- Un `responder` que acaba en «?» mientras se aclara cuenta como pregunta. Con 3 preguntas usadas, otra pregunta no
  valida; si además no hay oficio, `responder` pasa a `derivada`.
- **Botones que no llaman a Claude ni gastan mensaje**: `elegir` (→ `fecha`), `fijar_cita` (→ `preparada`) y
  `rechazar` cuando ya se han hecho las 2 búsquedas (→ `derivada`, «En la Búsqueda puedes ver a todos los de
  {oficio}»). El historial guarda el botón como texto del cliente y la respuesta del servidor, para el turno siguiente.
- `rechazar` con búsquedas disponibles **sí** va a Claude y gasta un mensaje: es el «Ninguno me convence» que pide
  otra búsqueda, que excluye a los ya mostrados. El paso a `derivada` depende de las búsquedas usadas, no del número
  de rechazos.
- Salidas: `sin_resultados` y `derivada` ofrecen «Abrir la Búsqueda» con el oficio; `fuera_de_oficio` explica a quién
  acudir. En las tres se puede seguir escribiendo.

## Límites

| Límite | Valor | Dónde se aplica | Qué ve el cliente |
| --- | --- | --- | --- |
| Mensajes al día por cliente | 20 (día de Europe/Madrid) | `claim_avelino_message` (`PT429`) | «Has usado los 20 mensajes de hoy», hora de vuelta y «Abrir la Búsqueda» |
| Mensajes por Consulta | 20 | `claim_avelino_message` (`22023 avelino_consultation_full`, se comprueba antes que el diario) | «Esta consulta ha llegado a 20 mensajes» y «Nueva consulta» |
| Fotos por Consulta | 3, JPEG/PNG ≤ 2 MiB | bucket, `can_write_avelino_photo` y reclamo | «Fotos: n/3» |
| Preguntas por Consulta | 3 | `conversation.ts` (nota del servidor y validación) | — |
| Búsquedas por Consulta | 2, una por turno | `conversation.ts` | — |
| Recomendados por búsqueda | 3 | `recommend.ts` | — |
| Fecha | de mañana a +60 días | `conversation.ts` y selector de la app | «De mañana al {fecha}.» |
| Texto | 2000 caracteres (mensaje); 600 (resumen del problema) | Edge Function y reclamo; esquema de salida | contador en la revisión |

Solo cuentan los mensajes que van al modelo. Una Consulta llena no se cierra sola.

## Recomendación (#98, #106; ADR 0005)

`recommendation.ts` y `recommend.ts`:

1. Candidatos: todos los perfiles aprobados del oficio con ubicación (`search_all_candidates`), menos los ya
   mostrados en la Consulta, ordenados por distancia geográfica a la casa.
2. Valoración mínima (3, 4 o ninguna, la elige Claude; con chispas o humo siempre ninguna): un perfil sin reseñas no
   la cumple. Se toman los **10 más cercanos** que la cumplen. Si son menos de 3 se relaja: se conservan los que la
   cumplían y se completan hasta 10 con los más cercanos del resto; `relaxed_min_rating` es `true` solo si entra
   alguien por debajo. Si siguen siendo menos de 3, se muestran menos.
3. Puntuación = **valoración ajustada + 0,2 × min(experiencia, 3)**, con valoración ajustada =
   **(3 × 4 + valoración × reseñas) / (3 + reseñas)** (sin reseñas, 4,0). Redondeo a 2 decimales.
4. Orden: puntuación, después distancia, después `profile_id`. Hasta 3.
5. Plan, «Destacado», tiempo de respuesta, disponibilidad y zona de trabajo no puntúan. La distancia solo limita
   (10 más cercanos) y desempata. No hay corte de distancia máxima.
6. Los recomendados cuentan como aparición en búsquedas.

Cada recomendado: `{profile_id, name, rating, review_count, experience, distance_band_m, in_zone, response_band}`
(sin puntuación). El **motivo** lo arma Android (`RecommendationMotive.kt`): «Ha hecho N trabajos de «{tipo}» con
Teloarreglo» (solo con experiencia y tipo conocido), valoración y reseñas o «Aún sin reseñas», tramo de distancia,
«No suele trabajar en {concejo}» y tiempo de respuesta. Nunca «Destacado».

## Seguridad

- Claude tiene un campo `seguridad` en su salida. Además, el servidor busca palabras clave en el texto del cliente
  (`safety.ts`) y, si Claude no dio consejo, muestra uno fijo:

  | Peligro | Palabras | Efecto |
  | --- | --- | --- |
  | Gas | `gas`, `butano`, `propano` | Consejo fijo; la herramienta de búsqueda se niega («usa fuera_de_oficio»). |
  | Electricidad | `chisp…`, `humo`, `quemad…`, `calambre`, `descarga`, `cable(s) pelad…` | Consejo fijo; la búsqueda se hace sin valoración mínima. |
  | Agua | `no para de salir agua`, `inundad…`, `revent…` | Solo el consejo fijo. |

- La búsqueda «inmediata» con chispas la pide el prompt y la hace el guion simulado; el servidor no la fuerza: solo
  quita la valoración mínima si Claude busca.
- El recuadro se guarda en el turno (`safety`) y se ve al volver a entrar.

## Qué recibe Claude y qué no

Recibe:

- El prompt de sistema, igual para todos; la herramienta `buscar_profesionales` y el esquema de salida.
- En cada mensaje del cliente, antepuesta, la **nota del servidor**: fecha de hoy, fase, preguntas y búsquedas
  usadas (y, según la fase, los recomendados o los elegidos por referencia y nombre). En el primer mensaje, además, el
  **concejo** de la casa.
- El texto del cliente **ya limpio** de dirección, calle, teléfono y nombre, y sus **fotos** (en cada turno se
  reenvían todas las de la Consulta, leídas del bucket como base64).
- De cada recomendado, por referencia `p1…pN`: nombre público, valoración, reseñas, experiencia en el problema,
  distancia aproximada en km (el tramo de 500 m), si trabaja en el concejo y el tiempo de respuesta.
- Todo el historial de la Consulta tal como lo devolvió la API (ADR 0004).

No recibe: dirección, coordenadas, teléfono, nombre ni id del cliente; `profile_id` ni coordenadas de los
profesionales; plan, «Destacado» ni puntuación. Claude nunca ve ids: elige y recomienda por referencia y el servidor
las traduce.

### Petición a Claude

`prompt.ts` y `claude.ts`: `fetch` directo a `https://api.anthropic.com/v1/messages` con `x-api-key`
(`ANTHROPIC_API_KEY`) y `anthropic-version: 2023-06-01`. Cuerpo: `model: "claude-haiku-5-5"`, `max_tokens: 3000`,
sin temperatura, `cache_control: {type: "ephemeral"}` en el nivel superior, `output_config: {effort: "low", format:
{type: "json_schema", schema: TURN_SCHEMA}}`, herramienta estricta (`oficio`, `tipo_problema` o null,
`valoracion_minima` 3, 4 o null) y `tool_choice: {type: "auto", disable_parallel_tool_use: true}`. Tiempo límite de
25 s por llamada; un turno hace como mucho 2 llamadas (búsqueda y respuesta final).

Salida por turno (`TURN_SCHEMA`): `{accion, mensaje ≤ 600, seguridad, diagnostico: {oficio, tipo_problema, resumen
≤ 600 en primera persona, urgencia: sin_prisa | esta_semana | urgente | no_se}, recomendaciones, elegidos, cita:
{fecha, franja}}`.

### Respuesta segura

Cualquier fallo de Claude (error HTTP o de red, `refusal`, `max_tokens`, JSON no válido, salida que no valida,
segunda llamada a la herramienta) da una respuesta del servidor según la fase: si hubo resultados, los muestra; si
la búsqueda salió vacía, `sin_resultados`; si aclarando ya hay oficio y al menos una pregunta, busca por su cuenta;
con 3 preguntas sin oficio, `derivada`; si no, pide repetir. Nunca inventa profesionales. El motivo del fallo no se
guarda ni se registra; en la base se reconoce porque el turno lleva `usage` y su último mensaje es
`{"respuesta_del_servidor": …}`.

## Respuesta simulada

Sin `ANTHROPIC_API_KEY`, la función usa `simulated_model.ts`: un guion determinista detrás de la misma interfaz que
Claude, que lee solo lo que leería Claude (mensajes con la nota del servidor y resultados de la herramienta). Reconoce
el oficio y el tipo por palabras («grifo», «gotea», «enchufe», «chispas», «puerta»…), pregunta desde cuándo y si hay
foto, busca con valoración mínima 4 salvo urgencia o peligro, interpreta «el primero», «los tres», «el jueves por la
tarde», responde `fuera_de_oficio` con gas o electrodomésticos y vuelve a buscar ante «Ninguno me convence». Cada
turno suyo sale con `simulated: true` y la app lo marca «Respuesta simulada». También es el modelo de las pruebas Deno
(admite fallos inyectados).

## Versión del prompt

`PROMPT_VERSION = "avelino-2026-11-29.1"` (`prompt.ts`) se guarda en cada Consulta al abrirla. Hay que subirla
siempre que cambie el prompt de sistema, la herramienta o el esquema; `prompt_test.ts` fija una huella de los tres a
ese valor y falla si cambian sin subirla. Si el reclamo encuentra otra versión, la función cierra la Consulta y
responde `409 avelino_prompt_changed`; la app avisa «Esta consulta se ha cerrado» y conserva el texto para la
siguiente.

## App Android (#108, #109)

- `es.teloarreglo.avelino.Avelino` (`HttpAvelino`): `send` (Edge Function), `consultation`, `quota`, `close` (RPC),
  `uploadPhoto` y `photoUrl` (bucket, URL firmada de 10 min). `ConsultaSession` guarda el estado de la pantalla;
  `AvelinoScreen.kt` la dibuja. Textos `res/values*/avelino.xml` en es, de, en y fr.
- Entrada: tarjeta fija en la Búsqueda («¿No sabes a quién llamar?»), con variantes sin casa («Indicar mi casa») y
  sin sesión (lleva a Cuenta).
- Fotos: reescaladas a 1568 px de lado mayor, JPEG ≤ 2 MiB, orientación aplicada y sin EXIF; se suben antes de
  enviar el mensaje con nombre fijo entre reintentos.
- **Envío de solicitudes** (`AvelinoRequests.kt`): un borrador compartido (problema editable, tipo, fecha, franja,
  casa y fotos marcadas). Por cada profesional elegido, por separado: abrir la conversación (idempotente),
  `request_appointment` con `p_problem_type` (solo si hay tipo) y después las fotos marcadas como adjuntos del chat.
  - Clave de la solicitud: UUID v5 (SHA-1) del nombre `{consultation_id}/{profile_id}` en el espacio
    `6f1d3c2a-8b4e-4f0a-9c7d-2e5b1a9f3c11`. Clave de cada foto: UUID v5 de `photo/{ruta}` en el espacio de la
    clave de la solicitud. Un reintento repite solo lo que faltaba y nunca duplica.
  - Las fotos van después de la solicitud, para que no quede ninguna suelta en el chat si el servidor la rechaza.
  - «Solicitud enviada» al volver a entrar: la app busca, en las conversaciones con los recomendados, una cita cuya
    `request_id` sea la clave derivada.
  - La solicitud no lleva marca de origen.

## Clave de Anthropic

Hasta que se añada, Avelino responde con el guion simulado, también en el remoto.

**Añadirla** (proyecto remoto `teloarreglo-pruebas`, con la CLI enlazada como indica el README):

```bash
supabase secrets set ANTHROPIC_API_KEY=…
```

La función lee el secreto en cada petición (`index.ts`), así que no debería hacer falta volver a desplegarla;
comprobarlo con un mensaje: el turno debe llegar con `simulated: false` y `usage` con tokens. Se quita con
`supabase secrets unset ANTHROPIC_API_KEY`. La clave nunca va en la app, en `.env` versionado ni en Git.

**Qué medir con ella** (en la base, `private.avelino_turns.usage` y `api_messages`, con el editor SQL; y la latencia
desde la app o con `curl`):

- **Tokens y coste por Consulta**: suma de `input_tokens`, `output_tokens`, `cache_read_input_tokens` y
  `cache_creation_input_tokens` por Consulta, con el precio de Haiku 5.5. La estimación de la especificación (unos
  0,006 $ por Consulta típica) está sin medir. Las fotos se reenvían en cada turno: medir también una Consulta con 3.
- **Caché**: desde el segundo turno, `cache_read_input_tokens` debería ser la mayor parte de la entrada. Si es 0, el
  prefijo cambia entre turnos.
- **Latencia** de los turnos con búsqueda (dos llamadas) frente al tope de 25 s por llamada y al de la Edge Function.
- **Salidas que no validan**: proporción de turnos con `usage` cuyo último mensaje es `respuesta_del_servidor`. El
  motivo no se registra; para depurarlo, reproducir con el prototipo de consola.
- **Tope de preguntas**: que Claude no intente una cuarta pregunta y que recomiende sin preguntar cuando el primer
  mensaje lo dice todo.
- **Oficio y tipo elegidos**: revisar a mano `state.diagnosis` y el `problem_type` del turno frente a lo contado.
- **Tono y seguridad**: tuteo, frases cortas, sin precios; consejo de seguridad con gas, chispas, humo y agua que no
  para; ninguna búsqueda con gas.
- **Esfuerzo bajo frente a medio**: `effort: "low"` está fijo en `buildRequest` (`prompt.ts`). Para comparar, repetir
  los escenarios con `"medium"` en el prototipo y comparar coste, latencia y calidad. Cambiar el esfuerzo no cambia la
  huella del prompt, pero sí lo que se despliega: hacerlo en una rama y con su propio despliegue.

**Prototipo de consola con clave** (rama `prototype/avelino-conversacion`):

```bash
git switch prototype/avelino-conversacion     # o: git worktree add ../avelino-proto prototype/avelino-conversacion
node supabase/functions/_prototipo_avelino/avelino-real.mjs                       # guion simulado, sin coste
ANTHROPIC_API_KEY=… node supabase/functions/_prototipo_avelino/avelino-real.mjs [escenario] [FOTO=ruta.jpg]
```

Recorre los escenarios guiados del prototipo con Claude real e imprime cada conversación, la decisión del servidor
en cada turno, el uso (entrada, salida, caché) y el coste por escenario. Cuesta dinero. Ojo: usa el prompt y la lógica
del prototipo (`avelino-conversacion.html`), anteriores a los ajustes de #100 que lleva la Edge Function; sirve para
comparar esfuerzo y coste, pero la calidad definitiva se mide con la función desplegada.

## Desviaciones respecto a la especificación (#103)

- El reclamo gana `p_prompt_version` y `p_counts`, y la app puede elegir el id de una Consulta nueva para subir fotos
  antes del primer mensaje (#105).
- A los 20 mensajes la Consulta no se cierra sola: `avelino_consultation_full`, y los botones siguen funcionando.
- El paso a `derivada` tras «Ninguno me convence» depende de que ya se hayan hecho las 2 búsquedas; con solo 3
  perfiles por oficio (datos de demostración), el primer rechazo vuelve a buscar, no encuentra a nadie nuevo y acaba
  en `sin_resultados`.
- La búsqueda inmediata con chispas no la fuerza el servidor (ver «Seguridad»).
- En la revisión, la fecha y la franja se ven pero no se cambian; la revisión se abre sola al fijar la fecha (#109).
- Los archivos se llaman `conversation.ts` aunque el glosario reserva «conversación» al chat con el profesional
  (pendiente de criterio, #107).
