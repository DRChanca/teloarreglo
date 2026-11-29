# El historial de Avelino se guarda en el servidor tal como lo devuelve Claude

Status: accepted (29-11-2026). Origen: [Persistencia de la conversación con Avelino](https://github.com/DRChanca/teloarreglo/issues/102),
dentro de la especificación de Avelino (#103). Implementado en la migración
`20261129600000_avelino_consultation.sql` (#105).

Una Consulta con Avelino dura varios turnos y puede retomarse otro día. Decidimos que el historial viva solo en la
base y que cada intercambio con Claude se guarde tal como lo devuelve la API, con sus bloques `thinking`, `tool_use`
y `tool_result`, para reenviarlo sin cambios en el turno siguiente. El cliente solo manda el texto nuevo y las rutas
de sus fotos; nunca envía el historial ni lo ve en la pantalla. El reclamo, que se hace con la sesión del
cliente, sí devuelve el historial crudo a quien lo llama: es la conversación del propio cliente y solo la usa la
Edge Function.

- Tablas privadas sin permisos para clientes (consultas, turnos y reclamos del límite diario); se accede solo por
  RPC `security definer`. Una Consulta abierta por cliente; se cierra con «Nueva consulta» y se conserva. Ni el
  profesional ni el administrador ven Consultas.
- La Edge Function reclama cada mensaje con la sesión del cliente: la base valida dueño, texto, fotos, el tope de 20
  mensajes por Consulta y los 20 mensajes al día, limpia del texto los datos privados del cliente y devuelve el
  historial crudo y el estado del servidor. Después guarda el intercambio completo con el rol de servicio; dos
  turnos con el mismo número no pueden guardarse, el segundo es «ocupado».
- Al llegar a 20 mensajes la Consulta no se cierra sola: deja de admitir mensajes para Claude, pero elegir, fijar
  fecha y enviar siguen funcionando hasta que el cliente empiece otra.
- El mensaje cuenta al reclamarse, aunque Claude falle. Las acciones de botón que no llaman a Claude reclaman sin
  contar y también guardan turno.
- El estado que el servidor necesita entre turnos (fase, preguntas y búsquedas usadas, referencias `p1…pN` de los
  perfiles mostrados, elegidos, fecha y franja) se guarda con cada turno; el del último es el vigente.
- La app lee la Consulta abierta con sus turnos visibles (texto limpio, fotos, respuesta, fase, recomendados y
  solicitud propuesta), nunca los mensajes crudos, el uso ni el estado.
- Las fotos van a un bucket privado propio; en el historial se guarda la ruta y en cada petición se descargan y se
  mandan con los mismos bytes.
- La Consulta guarda la versión del prompt: si cambia, la función la cierra y pide empezar otra, porque un historial
  hecho con otro prompt no se puede reenviar con garantías.

Compromisos aceptados: solo se guarda el texto limpio (el cliente verá «[dirección]» si la escribió); las
Consultas cerradas no se borran; como el bucket es propio, Android reenvía las fotos a los adjuntos del chat al
enviar la solicitud.

## Considered Options

- Historial en el cliente, reenviado en cada petición: descartado; el cliente podría alterar lo que Claude «dijo»
  y saltarse los topes de la conversación, y la Consulta no se retomaría en otro dispositivo.
- Guardar solo los textos visibles y reconstruir la petición: descartado; se perderían los bloques `thinking` y
  `tool_use`, que la API exige devolver tal cual para continuar con herramientas, y cambiaría lo que Claude ve.
- Reutilizar el bucket de adjuntos del chat: descartado; sus fotos pertenecen a una conversación con un
  profesional, que aquí todavía no existe.
