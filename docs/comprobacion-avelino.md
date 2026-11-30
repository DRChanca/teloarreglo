# Comprobación de Avelino — #110

Fecha: 29 de noviembre de 2026. Contrato: [avelino-contrato.md](avelino-contrato.md). Especificación:
[#103](https://github.com/DRChanca/teloarreglo/issues/103). Separar lo comprobado en local de la aceptación en el
remoto.

## Estado

### Verificado (en local)

- **Pruebas SQL** (`supabase test db` sobre el Supabase local): 1495 en verde. Incluyen `problem_type.test.sql`
  (tipo en la solicitud y sus rechazos, recuento de experiencia, `recommendation_facts` solo para el rol de
  servicio) y `avelino_consultation.test.sql` (reclamo con sus límites y errores, permisos de las tablas privadas y
  del bucket, guardado solo por el rol de servicio, lectura sin mensajes crudos, campos de vista del turno de #110).
- **Pruebas Deno** de la función (`deno task test` en `supabase/functions/avelino`): 53 en verde. Fórmula de
  recomendación con los ejemplos de #98, máquina de fases y validación de la salida con el modelo simulado y fallos
  inyectados, red de seguridad, petición a Claude, versión del prompt y orquestación del turno.
- **Android**: 517 pruebas unitarias en verde y la variante de presentación compila
  (`./gradlew :app:testPresentacionDebugUnitTest :app:assemblePresentacionDebug`).
- **Prueba de humo de la función en local** con la respuesta simulada: mensaje → `sin_resultados` (la base local no
  tiene perfiles), mensaje solo con foto, botón fuera de fase (400), sin autorización (401) y cambio de versión del
  prompt (409 y Consulta cerrada).

### Desplegado

- Edge Function `avelino` en el proyecto remoto `teloarreglo-pruebas`: versión 1, el 29-11-2026. Sin
  `ANTHROPIC_API_KEY`: responde el guion simulado.

### No hecho

- **Migraciones en el remoto.** `20261129500000_problem_type.sql`, `20261129600000_avelino_consultation.sql` y
  `20261129700000_avelino_turn_view.sql`, y las anteriores de la rama que falten (la rama añade 13 desde
  `20261129100000_protection.sql`; Avelino necesita como mínimo `20261129200200_assistant.sql`), **no se han podido
  aplicar**: la contraseña de la base guardada en `.env` (`SUPABASE_DB_PASSWORD`) es rechazada. **Hasta que se
  apliquen, la función remota falla** (503 `service_unavailable`: no existen las RPC ni el bucket).
- Pasos pendientes para David:
  1. `supabase db push --remote --dry-run` y revisar la lista: solo migraciones de esta rama, en orden.
  2. `supabase db push --remote`.
  3. Volver a sembrar los datos de demostración por el cauce de [datos-demostracion.md](datos-demostracion.md)
     (`python3 scripts/demo_data.py --reset` y `--apply`, tras revisar el plan) para que las citas lleven tipo de
     problema y la experiencia cuente.
  4. Prueba de humo remota con una cuenta cliente de demostración: una Consulta simulada llega a recomendados y a
     solicitud preparada (pasos 3 a 11 del recorrido).
- **Scripts de contrato de citas y pagos** que ya fallaban en local antes de este trabajo, por los cambios de
  Protección (ver cierre de #104): `contract_appointments` (casos antiguos), `contract_changes`,
  `contract_start_cancel`, `contract_completion`, `contract_payments` y `contract_incident_resolution`. No se han
  tocado. No hay script de contrato propio de Avelino: las RPC se cubren con las pruebas SQL.

### No verificado

- Nada de la app se ha probado en un dispositivo ni contra un servidor: pantallas, subida de fotos al bucket, RPC,
  respuesta real de la función, apertura de conversaciones, solicitud con tipo de problema, fotos al chat, descarga
  con URL firmada y búsqueda de solicitudes ya enviadas.
- El recorrido hasta recomendados con perfiles reales (la base local no tiene catálogo).
- La llamada real a Claude (no hay clave).
- Modo oscuro, TalkBack, giro de pantalla y selector de fotos real.
- Redacción definitiva de los consejos de seguridad e idioma en que Avelino resume el problema con la app en otro
  idioma.

## Antes de empezar

- Migraciones aplicadas y datos de demostración sembrados en el remoto (ver «No hecho»).
- APK de la variante de presentación del mismo commit, en un emulador.
- Una cuenta cliente de demostración **con casa en Oviedo** y otra **sin casa** (o quitarla en Ajustes).
- Sin clave de Anthropic: todas las respuestas de Avelino deben llevar «Respuesta simulada». Las frases de abajo son
  las del guion simulado.
- Datos de demostración: hay 3 perfiles por oficio. Tenerlo presente en el paso 9.

## Recorrido de la demostración

1. **Entrada desde la Búsqueda**
   - [ ] Con la cuenta cliente con casa, en «Buscar», arriba a la derecha de la cabecera se ve el logo de Avelino (un
         bocadillo de chat con «IA» y un borde neón que lo recorre como una serpiente; quieto con las animaciones
         desactivadas). Al pulsarlo la pantalla se expande desde el logo y abre Avelino.
   - [ ] Sin sesión, el logo lleva a Cuenta.
   - [ ] La pantalla abre con el saludo fijo, «Avelino no ve tu dirección ni tu teléfono; solo tu concejo» y «Te
         quedan 20 mensajes hoy».
2. **Sin casa**
   - [ ] Con la cuenta sin casa, el logo lleva al formulario de la casa (el lector de pantalla dice «Para hablar con
         él, indica antes dónde está tu casa»). Al guardarla, el logo abre Avelino.
3. **Mensaje**
   - [ ] Escribir «Me gotea el grifo de la cocina». Mientras responde se ve «Avelino está escribiendo…» y no se puede
         enviar otro mensaje.
   - [ ] Avelino pregunta desde cuándo y si corre prisa; el contador baja a 19.
   - [ ] Responder «Desde ayer, no corre prisa». Avelino pide una foto.
4. **Fotos**
   - [ ] Añadir 2 fotos (JPEG de la galería): miniaturas en el redactor, «Fotos: 2/3», se pueden quitar.
   - [ ] Enviar solo las fotos, sin texto. Llegan en la burbuja del cliente.
   - [ ] Una cuarta foto no se puede añadir con 3 en la Consulta.
5. **Recomendados y motivo**
   - [ ] Tras la foto, Avelino recomienda: hasta 3 tarjetas de fontanería con casilla, nombre y «Por qué te lo
         recomiendo»: trabajos de «Fugas y tuberías» (si tiene), valoración y reseñas o «Aún sin reseñas», distancia,
         «No suele trabajar en Oviedo» si procede y tiempo de respuesta. Ninguna dice «Destacado».
   - [ ] El orden sigue la fórmula del contrato: un perfil con experiencia en el tipo puede adelantar a otro con algo
         más de valoración.
   - [ ] «Ver perfil» abre el detalle; Volver regresa a la Consulta como estaba.
6. **Seguridad con «huele a gas»** (en una Consulta nueva, ver paso 15: el guion simulado lee todo lo dicho en la
   Consulta, y tras mencionar el gas ya no busca en ella)
   - [ ] Escribir «Huele a gas en la cocina». Antes del mensaje aparece el recuadro «Antes de nada, por seguridad»
         con el consejo del gas (no tocar luces, ventilar, cerrar la llave, salir y llamar al 112).
   - [ ] Avelino explica que es cosa de un instalador autorizado o la distribuidora (fuera de oficio) y **no**
         muestra tarjetas.
7. **Seguridad con «chispas»** (Consulta nueva)
   - [ ] Escribir «El enchufe del salón echa chispas». Recuadro con el consejo eléctrico (no tocar, bajar el general,
         112 si hay fuego).
   - [ ] Avelino busca en ese mismo turno, sin preguntar, y muestra electricistas (sin valoración mínima).
8. **Elegir**
   - [ ] Sin marcar nada, «Elegir marcados» no avanza y dice «Marca al menos uno para seguir».
   - [ ] Marcar dos tarjetas: «Elegir marcados (2)». Avelino pregunta qué día y mañana o tarde. El contador **no**
         baja.
9. **Ninguno me convence dos veces** (en otra Consulta con recomendados)
   - [ ] Primer «Ninguno me convence»: gasta un mensaje y Avelino vuelve a buscar sin repetir a los ya mostrados.
         **Con los datos de demostración** (3 perfiles por oficio, los 3 ya mostrados) no hay nadie nuevo: la fase
         pasa a «sin resultados», con «Abrir la Búsqueda», que abre la Búsqueda con el oficio puesto.
   - [ ] El segundo rechazo (sin gastar mensaje, «En la Búsqueda puedes ver a todos los de {oficio}» y «Abrir la
         Búsqueda» con el oficio) solo se ve si la segunda búsqueda trae tarjetas, es decir, con 4 o más perfiles del
         oficio. Con los datos actuales no es reproducible; anotarlo como no comprobado.
10. **Fecha y franja**
    - [ ] En la tarjeta de fecha, el selector solo admite de mañana a 60 días («De mañana al {fecha}.»).
    - [ ] Elegir fecha y «Tarde (15–20)». Avelino deja preparadas 2 solicitudes; el contador no baja.
11. **Revisión**
    - [ ] La revisión se abre sola: «Para: X y Y», problema resumido en primera persona y editable (contador /2000;
          vacío no deja enviar), «Tu casa · …», fecha y franja (no editables), fotos con casilla, «Qué se envía» y
          «Nada se envía hasta que pulses el botón».
    - [ ] Editar el problema, desmarcar una foto, Volver y abrir otra vez con «Revisar la solicitud»: los cambios
          siguen.
12. **Envío a dos profesionales**
    - [ ] «Enviar 2 solicitudes». En el hilo, «Enviando solicitudes…» pasa a «Enviada a X y Y» y «Te avisaremos
          cuando respondan».
    - [ ] Con el modo avión durante el envío: «Sin conexión: no se pudo enviar» en el que falle y «Reintentar»; al
          reintentar con red, se completa sin duplicar la solicitud ni las fotos.
    - [ ] Con la cuenta de cada profesional: llega la solicitud de siempre con el problema editado, la fecha y la
          franja, y en la conversación solo la foto marcada. La dirección exacta no se ve hasta confirmar.
13. **Ver conversación**
    - [ ] «Ver conversación» de cada profesional abre su chat; Volver regresa a la Consulta.
14. **Volver a entrar**
    - [ ] Salir de la pantalla (y cerrar la app) y volver: la Consulta aparece como estaba, con el recuadro de
          seguridad, las tarjetas con la línea de experiencia y los dos elegidos como «Solicitud enviada», sin poder
          marcarlos otra vez.
15. **Nueva consulta**
    - [ ] «Nueva consulta» pide confirmación («Avelino olvidará lo que le has contado. Las solicitudes ya enviadas no
          cambian.»). Al aceptar, el hilo empieza con el saludo y 3 fotos libres; el contador diario no se reinicia.
    - [ ] Un texto y fotos a medio escribir se conservan en el redactor al empezar de nuevo.
16. **Límite diario**
    - [ ] Sumando mensajes en **dos o más Consultas** (en una sola, el mensaje 21 da antes «Esta consulta ha llegado a
          20 mensajes»), el mensaje 21 del día muestra «Has usado los 20 mensajes de hoy», la hora de vuelta
          (medianoche, hora de Madrid), «Abrir la Búsqueda» y «Sin mensajes hasta mañana»; el texto sigue en el
          redactor.
    - [ ] Con el límite alcanzado, elegir, fijar la fecha y enviar siguen funcionando.
17. **Respuesta simulada**
    - [ ] Cada respuesta de Avelino escrita por el guion lleva «Respuesta simulada». Las que resuelve el servidor por
          un botón (elegir, fecha) no la llevan.
    - [ ] Con la clave añadida (ver [contrato](avelino-contrato.md#clave-de-anthropic)), las respuestas nuevas ya no
          la llevan y el turno guarda `usage`.

## Otros casos

- [ ] Sin conexión al enviar un mensaje: «No se pudo enviar. Comprueba la conexión; tu mensaje sigue aquí», y
      «Reintentar» repite la acción fallida.
- [ ] Con la pantalla abierta y vacía en un dispositivo, abrir una Consulta desde otro; después, en el primero, enviar
      un mensaje **con foto**: «Tenías otra consulta abierta y ahora la ves aquí», con el texto en el redactor.
- [ ] Problema fuera de oficio («se me ha roto la lavadora»): Avelino remite al servicio técnico sin tarjetas.
- [ ] Textos de la pantalla en de, en y fr a 320×640 dp; modo oscuro; TalkBack (tarjetas, casillas, recuadro de
      seguridad y avisos de límite se anuncian).
- [ ] En la base, `avelino_consultation()` del cliente no devuelve `api_messages`, `usage` ni `state`; el
      profesional y el administrador no ven la Consulta.
