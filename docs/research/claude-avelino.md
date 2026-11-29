# Claude para Avelino: modelo, visión, salida estructurada y coste

Consulta: 29-11-2026. Issue #96 (mapa #95). Fuentes primarias: documentación de Anthropic
([precios][pricing], [visión][vision], [salidas estructuradas][so], [prompt caching][cache]) y la guía de
migración a Claude Haiku 5.5 del skill `claude-api` (referencia oficial empaquetada, caché 03-11-2026). Código
de referencia: `supabase/functions/assistant-draft/` en la rama `improvePayments`, porque no está en esta rama.

## Resumen

- **Modelo: `claude-haiku-5-5`, el mismo que usa `assistant-draft`.** Tiene visión de alta resolución,
  salidas estructuradas, pensamiento adaptativo y cuesta $0,10 / $0,50 por MTok. Con fotos reescaladas, una
  conversación típica cuesta **≈ $0,006, o ≈ $0,003 con caché**. Sonnet 5.5 cuesta unas 20 veces más y queda
  como plan B si la calidad no basta en las pruebas.
- **Salida estructurada:** en cada turno, JSON con `output_config.format`. Para pedir la búsqueda, una
  herramienta `strict: true` con `tool_choice: auto`. No forzar `tool_choice` (ver §2).
- **Fotos:** reescalar en el móvil a **1568 px de lado mayor** (≈ 2.352 tokens cada una). Sin reescalar,
  Haiku 5.5 las baja a ≈ 4.784 tokens.
- **Caché:** activar `cache_control` en el nivel superior. Ahorra ~50 % en conversación y ~70 % en un día de
  20 mensajes. Exige historial **solo de añadido** y guardado en el servidor.

## 1. Modelo

### Qué hace `assistant-draft` (rama `improvePayments`)

- `draft.ts`: `MODEL = "claude-haiku-5-5"`, `max_tokens: 800`, una sola petición con la conversación entera
  en un mensaje de usuario (contexto en JSON). Envía hasta 3 fotos como bloques `image` base64 **antes** del
  texto.
- Salida: el texto libre se lee juntando los bloques `text`. La propuesta usa la herramienta
  `proposal_draft`, que se fuerza con `tool_choice: {type: "tool"}`, sin `strict`, y se valida a mano en
  `readProposal`.
- `index.ts`: `fetch` directo a `https://api.anthropic.com/v1/messages` con `anthropic-version: 2023-06-01`
  y un timeout de 25 s. Si falla, devuelve una respuesta simulada.

### Recomendación

**Reutilizar `claude-haiku-5-5`.** Motivos:

| | Haiku 5.5 | Sonnet 5.5 | Opus 5.5 |
|---|---|---|---|
| Entrada / salida ($/MTok) | 0,10 / 0,50 (prompts ≤ 100K) | 2 / 10 | 4 / 20 |
| Lectura de caché | 0,01 | 0,10 | 0,20 |
| Visión | alta resolución (2.576 px, 4.784 tokens) | igual | igual |
| Salidas estructuradas | sí | sí | sí |
| `tool_choice` forzado | aceptado (sin pensamiento) | **400** | **400** |

Fuentes: [precios][pricing]; tabla de resolución en [visión][vision]; modelos admitidos en [salidas
estructuradas][so]; guía de migración del skill (*Forced tool calls skip thinking* en Haiku 5.5; *Forced
tool use removed* en Opus 5.5 y Sonnet 5.5).

- La tarea es acotada: elegir un oficio de una lista cerrada, resumir el problema y recoger fecha y franja.
  La clasificación (ranking) la hace el servidor. Anthropic sitúa a Haiku 5.5 en «clasificación, enrutado,
  extracción» y dice que sigue instrucciones «sustancialmente mejor» que Haiku 4.5 (guía de migración).
- Un mismo modelo para el Asistente y para Avelino: una sola clave, un solo patrón de cliente y los mismos
  límites de uso.
- Si las pruebas de #100 muestran preguntas pobres o un oficio mal elegido, se cambia a `claude-sonnet-5-5`
  editando una constante. El coste sigue siendo bajo (≈ $0,05 por conversación con caché, §4).

### Cuidado con Haiku 5.5 (diferencias que `assistant-draft` no trata)

Según la guía de migración a Claude Haiku 5.5 del skill:

- **El pensamiento adaptativo está activo por defecto** (esfuerzo `medium`). Las respuestas pueden empezar
  con bloques `thinking`, y el pensamiento cuenta para `max_tokens`. Por eso **800 es poco** para un turno
  con JSON. Usar `max_tokens` ≈ 2.000–4.000 y `output_config.effort: "low"` (chat y tareas cortas) o
  `"medium"`. Comparar en las pruebas.
- **No enviar `temperature`, `top_p` ni `top_k`.** Valores distintos de los de por defecto devuelven 400.
- **No hay fallback en el servidor** cuando el modelo rechaza una petición (`stop_reason: "refusal"`).
  Tratarlo como cualquier otro error: mostrar la respuesta simulada.
- **Historial solo de añadido:** cada bloque `thinking` solo es válido mientras no cambie nada de lo enviado
  antes. Si se edita el `system`, las `tools` o un mensaje anterior y luego se reenvía un bloque `thinking`,
  el resultado es un 400 (comprobación obligatoria en cuentas creadas desde el 31-08-2026). Los bloques
  `thinking` también están ligados a la cuenta que los generó.
- El tokenizador nuevo produce ~30 % más tokens que Haiku 4.5 con el mismo texto ([precios][pricing]).

## 2. Salida estructurada fiable en varios turnos con imágenes

Opciones de la API ([salidas estructuradas][so]):

- **JSON outputs** (`output_config.format: {type: "json_schema", schema}`): restringe *lo que Claude dice*.
- **Strict tool use** (`strict: true` en la herramienta): garantiza que los argumentos de la herramienta
  cumplen el esquema.
- Se pueden usar juntas. La gramática se aplica solo a la salida directa, no al pensamiento ni a las
  llamadas a herramientas: «Grammar state resets between sections, allowing Claude to think freely while
  still producing structured output in the final response».

### Propuesta para Avelino (decisión final en #100)

1. **Cada turno devuelve JSON con `output_config.format`**, también cuando Avelino solo pregunta. La app
   siempre recibe algo parseable. Esquema orientativo (todo `required`, `additionalProperties: false`):

   ```json
   {
     "mensaje": "texto para el cliente (pregunta o explicación)",
     "fase": "preguntando | listo",
     "busqueda": { "oficio": "fontaneria", "texto": "...", "valoracion_minima": 4 } | null,
     "solicitud": { "resumen": "...", "fecha": "2026-12-03", "franja": "manana | tarde" } | null
   }
   ```

   - `oficio` es un `enum` con los códigos de la lista cerrada. Usar slugs en minúscula y comparar sin
     distinguir mayúsculas: la API **no garantiza la capitalización de los valores `enum`**.
   - La API no admite `minimum`/`maximum`. Validar en el servidor el rango de `valoracion_minima` y la fecha,
     como ya hace `readProposal`.
   - Límites: 24 parámetros opcionales y 16 con uniones (`anyOf` o `["object","null"]`). Este esquema queda
     muy por debajo.
2. **Para la recomendación y sus motivos**, una herramienta `buscar_profesionales` con `strict: true`
   (`oficio`, `texto`, `valoracion_minima`) y `tool_choice: {type: "auto"}`. El prompt indica cuándo
   llamarla. El servidor ejecuta la Búsqueda y la clasificación con la casa del cliente, devuelve los 3
   recomendados en el `tool_result` y Claude redacta el motivo de cada uno en el JSON final. Ese turno cuesta
   una petición más (incluida en §4). Si se prefiere que los motivos los escriba el servidor, basta con el
   punto 1.
3. **No forzar `tool_choice`** (`any`/`tool`). Haiku 5.5 lo acepta, pero entonces **no piensa** antes de la
   llamada, y Sonnet/Opus 5.5 lo rechazan con 400, lo que impediría cambiar de modelo. Con `auto`,
   comprobar que hubo llamada y reintentar si no la hubo (pauta de la guía de *tool use* del skill).
4. Validar en el servidor siempre, aunque el esquema esté garantizado. La salida puede no cumplirlo con
   `stop_reason: "refusal"` o `"max_tokens"` ([salidas estructuradas][so], *Invalid outputs*). En ese caso,
   respuesta simulada.

Varios turnos con imágenes: la API no impone nada especial. Las fotos van como bloques `image` en el mensaje
de usuario de su turno y se reenvían con el historial en cada petición. El esquema compilado se cachea 24 h
desde el último uso, así que solo la primera petición con un esquema nuevo tiene la latencia de compilación
([salidas estructuradas][so]). No es compatible con *prefill* ni con *citations*, y Avelino no usa ninguno de
los dos.

## 3. Coste de las imágenes y reescalado

Fuente: [visión][vision], *Resolution and token cost*.

- Coste: `⌈ancho/28⌉ × ⌈alto/28⌉` tokens visuales.
- Haiku 5.5 está en el nivel de **alta resolución** («Claude 4.7 and later models»): lado mayor máximo de
  2.576 px y **4.784 tokens**. Por encima de esos límites la API reduce la imagen.
- Límites: 10 MB en base64 por imagen en la API, 8000×8000 px y 600 imágenes por petición. Formatos JPEG,
  PNG, GIF y WebP. Una foto de 2 MiB ocupa ≈ 2,7 MB en base64, así que cabe sin problema.

| Foto | Tokens | Coste por foto y petición en Haiku 5.5 |
|---|---|---|
| Cámara 4032×3024 sin reescalar (la API la baja hasta el tope) | ≈ 4.784 | $0,00048 |
| **1568×1176 (recomendado)** | **2.352** | $0,00024 |
| 1092×819 | 1.170 | $0,00012 |

**Recomendación:** reescalar en Android a **1568 px de lado mayor, JPEG de calidad ~85**, antes de subir la
foto. Así se reduce la carga, la latencia y los tokens, y el mismo archivo sirve para el chat. Para ver una
fuga o una mancha de humedad no hace falta la alta resolución, que la documentación reserva para «computer
use, screenshot understanding, and dense documents». Guardar el archivo ya reescalado y reenviar siempre
los mismos bytes: la caché depende de un prefijo idéntico. Poner las imágenes antes del texto del turno
(«Claude works best when images come before text»), como ya hace `assistant-draft`.

## 4. Coste estimado

Supuestos: `system` + lista de oficios + esquema + herramienta ≈ 2.000 tokens (incluye los 286 tokens del
prompt de herramientas con `auto`, según [precios][pricing]); 4 turnos del cliente de ~120 tokens; 2 fotos en
el primer turno; ~500 tokens de salida por turno (pensamiento con esfuerzo bajo incluido) y ~800 en el último;
una petición extra con el `tool_result` (~600 tokens) y la respuesta final (~700). Cada petición reenvía todo
el historial: **≈ 41.000 tokens de entrada y 3.000 de salida** con fotos de 1568 px. Son estimaciones: medir
con `usage` en las pruebas de #100 o con `count_tokens`.

| Modelo | Conversación típica | Con caché | Sin reescalar fotos | Día de 20 mensajes (techo) | Día con caché |
|---|---|---|---|---|---|
| **Haiku 5.5** | **$0,0056** | **$0,0028** | $0,0080 | $0,030 | $0,009 |
| Haiku 4.5 | $0,056 | $0,028 | $0,080 | $0,30 | $0,09 |
| Sonnet 5.5 | $0,11 | $0,053 | $0,16 | $0,61 | $0,15 |
| Opus 5.5 | $0,22 | $0,11 | $0,32 | $1,22 | $0,30 |

El «día de 20 mensajes» es el peor caso: los 20 mensajes en **una sola** conversación, con el historial
creciendo. Repartidos en 5 conversaciones cortas, el día cuesta ≈ 5 × la conversación típica: $0,028 con
Haiku 5.5, o $0,014 con caché. Todo el uso queda bajo el umbral de 100K tokens por petición, así que se paga
la tarifa barata de Haiku 5.5. Por encima de ese umbral, la tarifa sube a $0,50 / $2,50 ([precios][pricing],
*Long context pricing*).

## 5. Prompt caching

Fuente: [prompt caching][cache] y [precios][pricing].

- **Sí aplica.** El mínimo en Haiku, Sonnet y Opus 5.5 es de **512 tokens**, y solo el `system` con las
  herramientas ya lo supera. Con `cache_control: {type: "ephemeral"}` en el nivel superior (*automatic
  caching*), el punto de corte avanza solo hasta el último bloque: cada turno lee de la caché el historial
  anterior y escribe solo lo nuevo.
- Precio en Haiku 5.5: escritura 1,25× ($0,125/MTok), lectura 0,1× ($0,01/MTok). La caché se amortiza a
  partir de la primera lectura. El TTL por defecto es de 5 minutos y se renueva gratis con cada uso, lo que
  basta entre turnos de un chat. Sobre usar `ttl: "1h"`: si el cliente tarda más de 5 minutos en contestar,
  se paga una nueva escritura, y en Haiku eso es despreciable.
- **Las imágenes se pueden cachear.** Invalida la caché de mensajes añadir o quitar imágenes en cualquier
  punto del prompt, cambiar `tool_choice`, cambiar `tools`, cambiar los parámetros de pensamiento o el
  esfuerzo. Por eso hay que mantener fijos las `tools`, el `tool_choice`, el esfuerzo y el `system` durante
  toda la conversación.
- Mantener el `system` **igual para todos los clientes** (sin fecha, concejo ni nombre). Esos datos van en el
  primer mensaje de usuario. Así el prefijo `tools`+`system` se reutiliza entre conversaciones.
- Comprobar en `usage.cache_read_input_tokens`. Si siempre vale 0, algo cambia el prefijo.

## 6. Consecuencias para la implementación

- La Edge Function no guarda estado. **El historial completo**, incluidos los bloques `thinking` tal como
  llegan y con firma, y las referencias a las fotos, **se guarda en la base** y se reenvía sin cambios. El
  cliente Android no reconstruye el historial.
- Pasar `scrub()` (la limpieza de datos privados) **una vez, al guardar** el texto del cliente, nunca al
  reenviar. Si se reescribe un turno ya enviado, se rompen la caché y los bloques `thinking`.
- Mantener del patrón de `assistant-draft`: el `fetch` directo, la respuesta simulada sin clave o ante
  cualquier error o salida no válida, y el límite diario consumido antes de llamar a Claude.
- Considerar `anthropic-version: 2026-10-21`. Con `2023-06-01`, Haiku 5.5 sigue funcionando sin
  `temperature`. La guía del skill (*api-version-migration*) cubre el cambio.

## Fuentes

- [pricing]: https://platform.claude.com/docs/en/about-claude/pricing — precios por modelo, caché, tarifa de
  Haiku 5.5 por longitud, tokens del prompt de herramientas, tokenizador.
- [vision]: https://platform.claude.com/docs/en/build-with-claude/vision — límites, fórmula de tokens, niveles
  de resolución, orden imagen-texto.
- [so]: https://platform.claude.com/docs/en/build-with-claude/structured-outputs — JSON outputs y strict tool
  use, limitaciones del esquema, salidas no válidas, capitalización de `enum`, compatibilidad.
- [cache]: https://platform.claude.com/docs/en/build-with-claude/prompt-caching — mínimo de 512 tokens,
  caché automática, invalidación, TTL.
- Skill `claude-api` (referencia de Anthropic empaquetada en Claude Code), `shared/model-migration.md` →
  *Migrating to Claude Haiku 5.5*, y `shared/tool-use-concepts.md` → *Structured Outputs* y *forced tool use*.

[pricing]: https://platform.claude.com/docs/en/about-claude/pricing
[vision]: https://platform.claude.com/docs/en/build-with-claude/vision
[so]: https://platform.claude.com/docs/en/build-with-claude/structured-outputs
[cache]: https://platform.claude.com/docs/en/build-with-claude/prompt-caching
