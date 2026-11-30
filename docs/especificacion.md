# Teloarreglo — Especificación funcional acordada

Estado: definición de producto previa al desarrollo.
Fecha: 19 de noviembre de 2026.
Repositorio: https://github.com/DRChanca/teloarreglo

Este documento consolida las decisiones de la conversación con el promotor. No implica que las funcionalidades estén implementadas ni que se hayan contratado proveedores. Las cuestiones pendientes se recogen al final.

## Actualización: una única base de datos compartida

Decisión posterior de David, 19 de noviembre de 2026: se utilizará **un único
proyecto Supabase Free en Frankfurt y una única base de datos alojada** para
desarrollo, pruebas funcionales y presentación. Sustituye el acuerdo anterior
de separar pruebas y presentación en dos proyectos.

- Las pruebas funcionales se realizan contra la base normal del proyecto.
- David prepara y ajusta los datos que quiera utilizar en la presentación;
  no se exige copiar datos ni promoverlos a una segunda base.
- Los agentes no reinician, vacían, repueblan ni borran automáticamente los datos
  preparados. Cualquier operación destructiva requiere autorización expresa.
- Las pruebas automáticas que necesiten datos desechables o aislamiento pueden
  ejecutarse localmente, sin exigir otro proyecto Supabase alojado. No autorizan
  operaciones destructivas sobre la base compartida.
- Las referencias anteriores en issues o informes a dos proyectos quedan
  sustituidas por esta decisión. La configuración técnica inicial del ticket de
  acceso conserva dos variantes de APK, pero el asistente sincroniza sus alias
  de configuración con la misma conexión y cuenta; no son dos proyectos.

## Actualización: solo se usa la variante de presentación

Decisión de David, 23 de noviembre de 2026: la única variante de la aplicación
que se instala, prueba y presenta es **`es.teloarreglo.presentacion`**.

- Firebase Cloud Messaging se configura en **un único proyecto Firebase** con
  **una sola app Android registrada**, `es.teloarreglo.presentacion`. Firebase
  solo entrega notificaciones push; no guarda datos de la aplicación, que siguen
  en la única base Supabase.
- En `.env` basta con `FCM_PROJECT_ID`, `FCM_API_KEY`, `FCM_SENDER_ID` y
  `PRESENTATION_FCM_APP_ID`. `TEST_FCM_APP_ID` puede quedar vacío: la variante
  `pruebas` compila igual, pero sin notificaciones push.
- La variante `pruebas` se conserva en el código para compilaciones y pruebas
  automáticas, pero no es objetivo de verificación manual ni de la presentación.
- El intervalo reducido de 5 minutos no se aplica globalmente a esta base ni a
  sus citas preparadas. Su comprobación deberá aislarse sin exigir un segundo
  proyecto alojado, antes de desplegarla. Se mantienen 24/48 horas por defecto.

## Actualización: decisiones de David del 23 de noviembre de 2026

Estas decisiones sustituyen lo anterior incompatible en este documento, en los contratos y en las issues #19 y #30.

- **Vídeos del chat (#19):** duración máxima de **40 segundos** (antes un minuto). Se mantiene el margen de 499 ms, así que se aceptan hasta 40,499 s. El servidor no puede leer la duración: la comprueba la app antes de comprimir y otra vez sobre la copia comprimida. El resto de límites no cambia (720p, 20 MB, MP4).
- **Servicios y precios orientativos (#30):** los edita la cuenta propietaria del perfil profesional desde su editor y **se publican directamente, sin revisión** del administrador. Nombre, descripción, oficios, concejos, idiomas, teléfono y dirección comercial siguen el flujo de revisión de #30 (desde el 25-11-2026, los concejos de un perfil ya publicado se cambian sin revisión: ver «Búsqueda única y zona de trabajo informativa»). Si el perfil aún no está aprobado, se guardan y aparecen cuando se publique. Aprobar después una versión antigua no devuelve precios anteriores.
- **Foto de portada:** el propietario la cambia y **se publica directamente, sin revisión**. Se mantienen la compresión (1600 px, JPEG de hasta 2 MB, sin EXIF/GPS), la validación de formato y tamaño en Storage y en el servidor, y los permisos: solo el propietario cambia la portada de su perfil. Si el perfil aún no está aprobado, la foto se guarda y se muestra cuando el perfil se publique. El panel no revisa portadas.
- **Precio pactado:** un precio pactado con un cliente no cambia para ese cliente. Cuando se genera una cita, la base de datos guarda el importe en el momento en que se fija:
  - si lo pide el cliente, los precios orientativos vigentes cuando hace la solicitud;
  - si lo ofrece el negocio, el importe de la propuesta.
  Ninguna edición posterior del perfil cambia el importe de una cita, solicitud o propuesta que ya exista. El pago simulado (#22) cobra el importe guardado en la propuesta aceptada, nunca el precio del perfil.
  Un cambio de precios del perfil vale para todos los demás: catálogo, chats sin solicitud y solicitudes nuevas. En el chat, cada solicitud ya enviada muestra los precios guardados con ella (no los del perfil) y cada propuesta muestra su propio importe.
- **Cambios con el trabajo comenzado:** tras «Comenzar trabajo», cualquiera de las partes puede seguir proponiendo y aceptando otro precio, alcance, duración o inclusiones (trabajo extra acordado en el momento). Se aplican las mismas reglas de dinero que antes de comenzar (#23): con pago integrado simulado, al aceptar se cobra la diferencia del aumento o se devuelve la de la reducción; con pago directo solo se registra el acuerdo. Una duración nueva debe seguir cabiendo en la agenda. No se permite cambiar la hora de inicio ni la dirección, ni pedir corrección de dirección. Al comenzar, un cambio pendiente que solo toca precio, alcance, duración o inclusiones sigue pendiente; uno que mueve la hora de inicio o la dirección, y una petición de corrección de dirección, se cierran sin aplicarse. Cancelar (solo antes de comenzar) sigue cerrando cualquier cambio pendiente. Una cita cancelada no admite cambios.

## Actualización: búsqueda única y zona de trabajo informativa (25-11-2026)

Decisiones de David, 25 de noviembre de 2026 ([ADR 0001](adr/0001-zona-de-trabajo-informa.md)). Sustituyen lo anterior incompatible en este documento (§1, §4, §5, §12 y §14), en los contratos y en la decisión de [#9](https://github.com/DRChanca/teloarreglo/issues/9) sobre revisar la zona. Vocabulario en `GLOSSARY.md`: «Búsqueda», «Punto de búsqueda», «Zona de trabajo» (antes «cobertura»), «Fuera de su zona».

- **Una sola búsqueda** (pestaña «Buscar»). Desaparecen la pantalla «Cerca de mí» y la pestaña «Cerca» de #46: la barra tiene cuatro pestañas, Buscar · Conversaciones · Avisos · Cuenta.
- **Punto de búsqueda**: la casa guardada por defecto, sin pedir el GPS. El GPS (una vez) o un concejo/chincheta solo si la persona lo elige. Un visitante sin sesión ve el orden del catálogo con «Ordenar por cercanía».
- **Orden**: primero los «Destacado» cuya zona de trabajo incluye el concejo del punto de búsqueda (entre ellos por distancia); después todos los demás perfiles aprobados del oficio, mezclados por distancia, trabajen o no en ese concejo. Las tarjetas de fuera de su zona dicen «No suele trabajar en {concejo}»; un destacado fuera de su zona no lleva resalte. Cada tarjeta muestra el tramo de distancia (redondeado a 500 m). Los perfiles sin ubicación registrada se añaden al final, sin distancia.
- **Estados**: esqueleto mientras carga. Si falla el orden por distancia, se muestra el orden del catálogo con «No hemos podido ordenar por cercanía · Reintentar», nunca una lista vacía falsa. El filtro de texto se aplica en el dispositivo sobre la lista ordenada. El mapa, opcional, muestra la misma lista.
- **Filtros** ([#52](https://github.com/DRChanca/teloarreglo/issues/52), 25-11-2026): botón «Filtros» junto a los chips de oficio que abre una hoja inferior con **Oficio** (el mismo estado que los chips; los servicios de texto libre no se filtran), **Distancia máxima** (2 · 5 · 10 · 25 · 50 km · «Sin límite», por defecto), **Valoración mínima** («Cualquiera» · «3★ o más» · «4★ o más») y, desde #87, **Tiempo de respuesta** («Cualquiera» · «Al instante» · «Menos de 30 min» · «Menos de 1 h» · «Menos de 3 h» · «En el día»; sin dato no pasa con un límite activo), con «Restablecer» y «Ver N profesionales». Los cambios se aplican al pulsar «Ver N profesionales»; el botón indica los filtros activos («Filtros · 2», el oficio cuenta). Se aplican en el dispositivo sobre la lista ya ordenada, antes del filtro de texto: solo quitan perfiles y el orden no cambia; el mapa muestra la misma lista filtrada.
  - La distancia se mide desde el punto de búsqueda y compara el tramo que muestra la tarjeta: una tarjeta «5 km» pasa el límite de 5 km (4,7 km → tramo 5 km, pasa; 5,2 km → tramo 5,5 km, no). Se aplica también a los destacados, y con un límite activo desaparecen los perfiles sin ubicación registrada. Sin punto de búsqueda el control está desactivado con «Elige un punto para filtrar por distancia». No contradice ADR 0001: la zona sigue sin excluir; excluye la persona, por elección propia.
  - La valoración compara la media de reseñas del perfil; con un mínimo activo quedan fuera los perfiles sin reseñas. Funciona también sin punto de búsqueda.
  - Los filtros duran la sesión de la app (sobreviven a abrir un perfil y volver y a cambiar el punto de búsqueda); no se guardan en la cuenta.
  - Si no queda nadie: «Ningún profesional cumple estos filtros», con ilustración y «Restablecer filtros» (devuelve oficio, distancia, valoración y tiempo de respuesta a su valor por defecto, como «Restablecer»; el texto buscado se conserva), nunca una lista vacía que parezca que no hay profesionales. Si solo el texto deja la lista vacía, se muestra el aviso de búsqueda sin coincidencias.
- **Lejos de casa**: la comprobación se hace en segundo plano y muestra un banner no bloqueante (no un diálogo), una vez por sesión.
- **La zona de trabajo informa, no restringe**: se pueden solicitar citas y cambiar su dirección en cualquier concejo de Asturias; fuera de Asturias se rechazan. Ambas partes ven un aviso informativo si la dirección queda fuera de la zona, y el profesional puede pulsar «Añadir {concejo} a mi zona» desde la tarjeta de la solicitud.
- **Zona sin revisión**: en un perfil publicado, añadir o quitar concejos se aplica al momento, sin revisión del administrador; cada cambio queda en un registro de solo inserción que administración puede consultar. Aprobar después otra versión conserva la zona vigente. La primera versión del perfil, zona incluida, sigue revisándose. La zona tiene siempre al menos un concejo.
- Contratos: [búsqueda](busqueda-contrato.md), [citas](citas-contrato.md#zona-de-trabajo-informativa--25-de-noviembre-de-2026), [revisión de perfiles](revision-perfiles-contrato.md#zona-de-trabajo-sin-revisión--25-de-noviembre-de-2026).

## Actualización: modelo de ingresos — Protección, planes y cuadro de ingresos (29-11-2026)

Decisiones de David, 29 de noviembre de 2026 ([ADR 0003](adr/0003-proteccion-en-todo-pago-integrado.md)). Sustituyen lo anterior incompatible de §10 («No se añadirá inicialmente un recargo al cliente», «No se ofrece una garantía técnica universal ni cobertura económica…») y de §12 (un único plan de 5 €; «La suscripción es la única fuente de ingresos propia»). Objetivo: transmitir el modelo de negocio en la defensa; todo el dinero sigue simulado. Vocabulario en `GLOSSARY.md`: «Plan», «Asistente», «Confirmación de visita», «Estadísticas», «Analíticas del negocio», «Cuadro de ingresos», «Pago integrado», «Pago directo», «Protección», «Fondo de Protección», «Reclamación de garantía».

- **Protección**: acompaña a todo pago integrado (también la visita con coste). 5 % del importe del trabajo, mínimo 1,50 €, máximo 50 €; la paga el cliente, queda para Teloarreglo en el fondo de Protección y nunca sale del importe del profesional. Aumento aceptado: 5 % de la diferencia hasta el tope; reducción: devolución proporcional; cancelación antes de comenzar: devolución íntegra. El cliente ve «Trabajo + Protección = total» y qué cubre; el profesional ve su importe y «El cliente paga aparte la Protección». El pago directo sigue gratis y sin Protección.
- **Coberturas**: reclamación de garantía en los 30 días siguientes al cierre, que el administrador resuelve con un importe entre 0 y el del trabajo, pagado por el fondo (que puede quedar en negativo), sin cambiar reseñas ni penalizar automáticamente; y ausencia del profesional: al decidir «no realizada» se devuelve además la Protección y se añaden 10 € de compensación. Los daños materiales solo se explican (aseguradora socia).
- **Planes**: Gratis, Pro (5 €/mes) y Pro Asistente (15 €/mes), simulados y con efecto inmediato. Destacado con cualquier plan de pago. Pro: Estadísticas (apariciones en búsquedas, conversaciones nuevas y citas del mes). Pro Asistente: además, Analíticas del negocio, Asistente y confirmación de visita. Ajustes › Estadísticas muestra en esqueleto, con candado y acceso a los planes, lo que el plan no incluye. Exportación de agenda y plantillas de presupuesto siguen solo anunciadas.
- **Asistente**: borradores de respuesta en el chat y de propuesta (alcance, precio, hora) que el profesional edita y envía; nunca envía solo. Usa Claude con los mensajes y fotos de la conversación, servicios y precios del perfil y huecos de agenda de 7 días; nunca la dirección, el teléfono de contacto ni el nombre completo del cliente. 30 borradores al día. Sin clave de API o si falla, borrador simulado.
- **Avelino** (para el cliente, sin plan): consultor que, a partir del problema contado con texto y fotos, recomienda profesionales cerca de la casa y deja preparada la solicitud de cita, que siempre envía el cliente. Ver «Avelino, consultor que recomienda profesionales y prepara la solicitud de cita».
- **Confirmación de visita**: dos horas antes (o al confirmar, si queda menos), el cliente recibe «¿Estarás en casa?» con Sí / Llego tarde / Cambiar hora. Si responde «Sí», el profesional recibe «El cliente confirmó» en lugar del aviso para llamar; si no responde, el aviso para llamar llega como siempre. Las llamadas de voz automáticas son visión de futuro.
- **Cuadro de ingresos** en el panel: datos reales simulados (ingresos mensuales recurrentes y suscriptores por plan, Protección cobrada, pagos del fondo y saldo, pagos integrados frente a directos, volumen pagado por la app) y escenario con deslizadores etiquetado «escenario simulado», sin presentar rentabilidad demostrada.
- **Datos de demostración**: los 20 perfiles ficticios sin dueño pasan a tener cuenta (correo `.test`, nombre de persona inventado, casa en calle real con número inventado, teléfono de contacto correlativo desde 600 000 000) y se añaden 12 clientes ficticios, con tres meses de historial coherente. Sustituye la decisión de dejarlos sin dueño.

## Actualización: Avelino, consultor que recomienda profesionales y prepara la solicitud de cita (29-11-2026)

Decisiones de David, 29 de noviembre de 2026 ([#103](https://github.com/DRChanca/teloarreglo/issues/103) y sus tickets #96–#102; [ADR 0004](adr/0004-historial-de-avelino-en-el-servidor.md), [ADR 0005](adr/0005-la-recomendacion-de-avelino-no-se-compra.md)). Se añade a lo anterior sin sustituir nada: la Búsqueda, la solicitud de cita y el chat siguen igual. Vocabulario en `GLOSSARY.md`: «Avelino», «Consulta», «Recomendación», «Tipo de problema», «Experiencia en el problema», «Solicitud de cita».

- **Qué es**: un consultor dentro de la app Android para el cliente que no sabe qué oficio necesita ni a quién elegir. El cliente le cuenta el problema en una Consulta; Avelino lo entiende, recomienda hasta 3 profesionales cerca de su casa y deja preparada la solicitud de cita. Avelino nunca envía nada: elige, fija la fecha y envía el cliente. No es para el profesional ni para la web, y no depende del plan de nadie.
- **Entrada**: el logo de Avelino (un bocadillo de chat con «IA» y un borde neón que lo recorre como una serpiente; quieto si las animaciones del sistema están desactivadas) a la derecha de la cabecera de la Búsqueda; al pulsarlo la pantalla se expande desde el logo y se abre la Consulta (sin expansión si las animaciones del sistema están desactivadas). Sin sesión lleva a entrar; sin casa, a indicar la casa, porque Avelino recomienda siempre desde ella (#112).
- **Consulta**: un único hilo con texto y hasta 3 fotos. Una Consulta abierta por cliente, que se retoma tal como se dejó (también otro día) y se cierra al empezar una «Nueva consulta»; las solicitudes ya enviadas no cambian. No hay historial visible de Consultas cerradas ni borrado. Ni el profesional ni el administrador ven Consultas.
- **Conversación**: Avelino hace como mucho 3 preguntas (si el primer mensaje lo dice todo, recomienda sin preguntar) y como mucho 2 búsquedas por Consulta. No da precios, no promete disponibilidad ni pide datos personales. Si el problema no es de ningún oficio de la app (electrodomésticos, gas, plagas, cerrajería de urgencia…), lo dice y explica a quién acudir; si no hay profesionales que encajen o no da con el oficio, ofrece abrir la Búsqueda con el oficio puesto.
- **Seguridad primero**: ante gas, chispas, humo, olor a quemado o agua que no para, muestra antes del mensaje un consejo de seguridad destacado. Con gas no busca a nadie (no hay ese oficio); con chispas o humo busca enseguida y sin valoración mínima.
- **Recomendación** (ADR 0005): hasta 3 perfiles aprobados del oficio, elegidos entre los 10 más cercanos a la casa que cumplen la valoración mínima (si quedan menos de 3, se relaja; si siguen siendo menos, se muestran menos) y ordenados por valoración ajustada más experiencia en el problema: puntuación = (3 × 4 + valoración × reseñas) / (3 + reseñas) + 0,2 × min(experiencia, 3); desempate por distancia. Plan, «Destacado», tiempo de respuesta, disponibilidad y zona de trabajo no puntúan: la recomendación no se compra. «Ninguno me convence» pide otros, sin repetir a los ya mostrados; agotadas las búsquedas, Avelino lleva a la Búsqueda.
- **Motivo**: cada tarjeta dice por qué se recomienda: trabajos de ese tipo de problema hechos con Teloarreglo, valoración y reseñas (o «Aún sin reseñas»), distancia en tramos de 500 m, «No suele trabajar en {concejo}» si procede y tiempo de respuesta. Desde la tarjeta se abre el perfil completo.
- **Tipo de problema y experiencia**: catálogo fijo de 25 tipos, de 3 a 4 por oficio, sin «otro». La solicitud preparada por Avelino lleva el tipo; las citas manuales y las anteriores no lo llevan y no cuentan. Experiencia en el problema = citas cerradas del perfil con ese tipo y con el trabajo reconocido (reseña habilitada), sin ventana de tiempo.
- **Solicitud de cita**: fecha (de mañana a 60 días) y franja (mañana 9–14 o tarde 15–20) con botones o con palabras. El cliente revisa un único borrador para todos los elegidos: el problema resumido por Avelino en primera persona (editable), la fecha y la franja, su casa y las fotos que decide enviar, con el aviso de que la dirección exacta solo se comparte al confirmar la cita. Con un botón sale una solicitud de cita normal a cada profesional elegido, con las fotos marcadas en su conversación; se ve el progreso por profesional, se reintenta el que falle sin duplicar y queda un enlace a cada conversación. Un recomendado con solicitud enviada aparece como tal. La solicitud no lleva marca de origen.
- **Límites**: 20 mensajes al día por cliente (día de Madrid), aplicados en la base y contados aunque Avelino falle, con el contador visible; 20 mensajes por Consulta. Elegir, fijar la fecha, el segundo rechazo y enviar no gastan mensajes y siguen funcionando con el límite alcanzado, que indica cuándo se podrá volver a escribir.
- **Privacidad**: Claude recibe el concejo de la casa, el texto del cliente sin dirección, teléfono ni nombre, las fotos y los datos públicos de los profesionales recomendados (nombre, valoración, reseñas, experiencia, distancia en tramos, zona y tiempo de respuesta); nunca coordenadas ni identificadores. La pantalla lo dice: «Avelino no ve tu dirección ni tu teléfono; solo tu concejo».
- **Claude y respuesta simulada**: Claude Haiku con salida estructurada; el servidor valida cada respuesta y, si falla, contesta él sin inventar profesionales. Sin clave de Anthropic, un guion simulado recorre los mismos pasos y cada respuesta se marca «Respuesta simulada». La medición real de coste, caché y calidad queda pendiente de la clave.
- **Idiomas**: pantalla en es, de, en y fr; Avelino escribe en español o en el idioma en que le escriba el cliente.
- Contrato: [avelino-contrato.md](avelino-contrato.md). Comprobación: [comprobacion-avelino.md](comprobacion-avelino.md).

## Actualización: interfaz de citas, teléfono y filtros (#87, 29-11-2026)

Petición de David en [#87](https://github.com/DRChanca/teloarreglo/issues/87). Solo cambia la interfaz; las reglas de negocio, el servidor y el contrato del teléfono de contacto no cambian.

- **Banner de la cita en la conversación**: al entrar en una conversación (o volver a la app sobre ella), si sus citas cambiaron desde la última vez que esta cuenta las vio en ese teléfono (una cita nueva o cualquier cambio de estado, condiciones, dinero, incidencias, reclamaciones o confirmación de visita), el banner late tres veces y muestra «Novedades en la cita» con un borde hasta que se pulsa o se sale. No vuelve a latir hasta un cambio nuevo; lo que se ve con la conversación abierta, acciones propias incluidas, cuenta como visto. Con las animaciones del sistema desactivadas no se mueve; el texto y el borde siguen. Lo último visto se guarda solo en el teléfono, como huella por cuenta y conversación.
- **Sin citas**: la conversación explica que todavía no hay ninguna cita y que de momento solo se está hablando.
- **Acordeón de citas**: en «Citas» de una conversación, con más de una cita cada una se pliega en una fila con su fecha (la de la propuesta vigente o, si no hay, la solicitada) y a la derecha su estado: «Solicitada», «Programada», «Realizando», «Realizada», «Pagada» (cerrada con pago integrado), «Cerrada» (cerrada sin pago integrado: gratuita o con pago directo, que la app no certifica), «Cancelada» o «Incidencia» (una incidencia bloquea la entrega). Al pulsar una se despliega su detalle y se pliega la que estuviera abierta. Con una sola cita se muestra desplegada, como antes.
- **Teléfono de contacto**: a la izquierda del número, la bandera y el prefijo del país (España +34 por defecto, con una lista de países). El número se muestra y se escribe espaciado: «+34 XXX XX XX XX» en España y un agrupado propio en el resto. Con España elegida se exigen 9 dígitos que empiezan por 6, 7, 8 o 9. Se guarda igual que antes, en E.164 ([telefono-contrato.md](telefono-contrato.md)).
- **Filtro de tiempo de respuesta** en la Búsqueda (ver «Filtros»).

## Actualización: tiempo de respuesta, teléfono de contacto y ventana de llegada (25-11-2026)

Decisiones de David, 25 de noviembre de 2026 ([#62](https://github.com/DRChanca/teloarreglo/issues/62), [ADR 0002](adr/0002-seguimiento-solo-en-ventana-de-llegada.md)). Sustituyen lo anterior incompatible en este documento (§1 «no por seguimiento en directo», §2 y §7). Vocabulario en `GLOSSARY.md`: «Profesional» (no «trabajador»), «Cliente», «Tiempo de respuesta», «Teléfono de contacto», «Ventana de llegada».

- **Tiempo de respuesta** en la tarjeta del profesional: mediana de lo que tarda en contestar por primera vez al primer mensaje del cliente en sus diez conversaciones más recientes. Se muestra desde la primera conversación con dato. Una conversación sin respuesta cuenta como 24 h cuando pasan 24 h; antes no cuenta. Toda espera se limita a 24 h. Tramos, nunca el tiempo exacto: «Responde al instante» (≤ 5 min), «Responde en menos de 30 min», «Responde en menos de 1 h», «Responde en menos de 3 h», «Responde en el día» (≤ 24 h), «Suele tardar más de un día». Sin datos no se muestra nada.
- **Teléfono de contacto del cliente**: obligatorio. Tras entrar, si la cuenta no lo tiene, se pide antes de continuar (después del nombre y la casa, como #37), con el texto «Los profesionales con los que confirmes una cita usarán este número para contactarte». Acepta números españoles de 9 dígitos e internacionales con prefijo, sin verificación por SMS, y se puede cambiar en los ajustes de la cuenta. Es privado y tiene la misma protección que la dirección exacta (#38): solo lo ve el profesional de una cita confirmada, nunca en el chat ni en la solicitud.
- **Aviso para llamar**: una hora antes del inicio de cada cita confirmada, el profesional recibe un aviso cuya acción llama al cliente. Si la cita se confirma con menos de una hora de margen, se envía al confirmarla. No se envía si la cita está comenzada o cancelada. Lo programa el servidor y funciona aunque las dos apps estén cerradas.
- **Botones «Llamar»**: en la cita confirmada, junto a la dirección exacta, mientras la cita no termine; y en el perfil del profesional, donde el teléfono público deja de ser solo texto.
- **Ventana de llegada** ([ADR 0002](adr/0002-seguimiento-solo-en-ventana-de-llegada.md)): la hora previa al inicio de una cita confirmada; media hora mientras el profesional tenga otra cita comenzada. Termina con «Comenzar trabajo», con la cancelación o una hora después del inicio. Durante la ventana:
  - el cliente ve en un mapa la posición del profesional: un círculo aproximado de 500 m mientras está a más de 2 km de la casa y la posición exacta cuando está más cerca;
  - el cliente recibe **una sola vez** el aviso «Tu profesional está cerca» cuando el profesional está a 100 m o menos de la casa; si ya estaba dentro al abrirse la ventana, el aviso sale en ese momento;
  - compartir la ubicación es voluntario para el profesional, que ve una notificación fija mientras la comparte; si no la comparte, el cliente ve «El profesional no comparte su ubicación» y no recibe el aviso de cercanía;
  - solo se guarda la última posición, que se borra al cerrar la ventana, sin historial ni acceso del administrador.

## Actualización: objetivo inmediato de demostración universitaria

Esta sección tiene prioridad sobre las referencias posteriores al alcance del primer lanzamiento. El resto del documento conserva la visión del producto futuro; no todo es requisito de la demostración.

- Contexto: programa universitario de emprendimiento en aplicaciones móviles.
- Equipo: dos personas.
- Sin experiencia previa en desarrollo Android; la implementación se realizará con ayuda de agentes.
- Dedicación disponible: unas tres horas al día por integrante, aproximadamente seis horas diarias combinadas. Esto no equivale a seis horas de trabajo independiente sin costes de coordinación.
- Reparto aceptado: dos líneas de trabajo con interfaces acordadas e integración frecuente, no una integración única al final.
- Calendario acordado: recorrido completo integrado el 27 de noviembre de 2026; 28 para pruebas; 29–30 para correcciones y grabación; entrega del vídeo el 1 de diciembre.
- Presupuesto orientativo de infraestructura: unos 10 €/mes; no es una estimación comprobada de costes.
- Destino del mapa Wayfinder: resolver las decisiones necesarias para una demo Android presentable y documentar cómo evolucionarla a producto viable.
- Recorrido prioritario real y persistente entre dos cuentas: buscar profesional, consultar perfil, conversar, solicitar cita, confirmarla como profesional y dejar una reseña tras finalizarla.
- Se utilizarán profesionales ficticios e imágenes autorizadas. Para la prueba universitaria no se exigen avisos globales de «demo» en la interfaz: el carácter ficticio y las simulaciones se explican por voz.
- Pagos, suscripción y comprobación del negocio se simulan, sin cobros ni petición de datos bancarios reales. La narración no los presenta como operaciones comerciales auténticas.
- La visión comercial mantiene la suscripción opcional de 5 €/mes con herramientas de gestión y ventajas de posicionamiento, y los pagos opcionales sin comisión propia.
- No se exige operar un negocio, revisar documentación real o procesar dinero real para esta demo.
- La planificación de implementación deberá permitir repartir trabajo entre los dos integrantes, con dependencias e integración explícitas.
- Arquitectura y contratos aprobados: [arquitectura de la demo](arquitectura-demo.md), decisión [Elegir arquitectura y contratos](https://github.com/DRChanca/teloarreglo/issues/6). Kotlin/Compose, Supabase Free en Frankfurt, panel React/TypeScript en Cloudflare Pages Free, Google Maps y APK directa. Son elecciones documentadas, no servicios contratados ni funciones implementadas.
- El usuario confirma la entrega del vídeo el 1 de diciembre de 2026, antes de la prueba posterior de la aplicación. El cartel anuncia presentación final el 4 de diciembre a las 17:00; mantiene una discrepancia entre día semanal y fecha para el 1 de diciembre y no aporta una rúbrica oficial detallada.

## 1. Objetivo y ámbito

### Revisión acordada durante el guion de la demo

Las reglas de este apartado sustituyen las propuestas anteriores incompatibles sobre búsqueda, confirmación y momento del pago, tanto para el flujo demostrado como para la visión que se explicará del producto. El dinero sigue siendo simulado en la demo; la viabilidad del flujo real requiere nueva validación del proveedor.

- Catálogo de demostración: 21 profesionales ficticios, tres de cada uno de los siete oficios (los seis iniciales más limpieza, [#36](https://github.com/DRChanca/teloarreglo/issues/36)), con servicios, concejos y precios variados.
- La historia principal muestra una reparación de fontanería en Oviedo: búsqueda, perfil, conversación con foto y vídeo reales, propuesta de reparación con fecha y precio, confirmación mediante pago simulado, finalización y reseña.
- Demostración con la aplicación Android funcionando en dos emuladores: uno para el cliente y otro para el profesional, con persistencia compartida. No basta una maqueta navegable.
- Cuatro idiomas en la interfaz entregada; vídeo narrado en castellano y demostración breve del selector.
- Escena de suscripción de 5 €/mes con sus ventajas; sin cobros reales.
- Búsqueda única ordenada por cercanía al punto de búsqueda: la dirección de casa guardada por defecto (o el GPS a petición), con lista y mapa opcional y alternativa de concejo o chincheta para denegación del permiso o trabajo en otra dirección (25-11-2026: sin pantalla «Cerca de mí» aparte).
- Dirección de casa (#37): tras entrar, si la cuenta no la tiene, se pide antes de continuar, con autocompletado de Google Places; sin Places, pin o GPS con la dirección escrita a mano. Es privada (solo su propietario). Si el GPS indica más de 5 km de distancia, se avisa una vez por sesión con un banner no bloqueante (25-11-2026; antes un diálogo) para cambiarla o buscar desde donde se está. La solicitud de cita la propone y se puede editar.
- Se ordena por distancia a la ubicación profesional registrada, no por seguimiento en directo (el seguimiento solo existe en la ventana de llegada de una cita confirmada, [ADR 0002](adr/0002-seguimiento-solo-en-ventana-de-llegada.md)). Sustituido el 25-11-2026 ([ADR 0001](adr/0001-zona-de-trabajo-informa.md)): la zona de trabajo ya no filtra; solo decide si un destacado va primero y si la tarjeta avisa «No suele trabajar en {concejo}».
- Distancia geográfica entre coordenadas originales, no por carretera. La organización H3 por anillos se implementó y validó, pero desde el 25-11-2026 la búsqueda ordena la lista completa de perfiles del oficio (pocos perfiles: exacto y barato) y no usa H3 para el orden.
- La propuesta del profesional especifica alcance, precio y hora. Para pago integrado, el cliente paga el total para confirmar la cita.
- Se conserva el pago directo: la cita puede confirmarse por acuerdo expreso de ambas partes sin pagar dentro de la aplicación.
- Una visita puede ser gratuita o tener un coste acordado. Una cita gratuita no requiere pasar por el pago. No se crean tipos rígidos de cita.
- Cambiar el importe requiere aceptación expresa: si aumenta se paga la diferencia antes del trabajo adicional; si disminuye se devuelve la diferencia, de forma simulada.
- El pago integrado queda pendiente de entrega al técnico hasta la confirmación de realización. En producción se necesitaría un proveedor adecuado, no custodia directa de fondos asumida por Teloarreglo.
- El profesional marca el servicio como realizado; el cliente confirma para liberar el pago simulado.
- Si el cliente no responde, se libera a las 48 horas desde esa marca, con recordatorios. Sustituye el plazo anterior de siete días para ese flujo.
- Si el cliente comunica una incidencia antes de la liberación, el pago queda pendiente de revisión; no se entrega ni se devuelve automáticamente.
- Cancelar antes de comenzar el servicio da lugar a devolución total simulada, sin penalizaciones. Tras comenzar se comunica una incidencia, sin devolución ni entrega automática.
- Las propuestas pendientes no reservan definitivamente el horario. Antes del pago se comprueba disponibilidad; no deben confirmarse citas solapadas. La demo lo protege mediante operaciones transaccionales y restricciones de PostgreSQL; la futura coordinación con un proveedor de cobros reales sigue pendiente.
- Objetivo de integración del recorrido: 27 de noviembre; 28 para pruebas y 29–30 para correcciones y grabación, antes de entregar el vídeo el 1 de diciembre.
- El panel web privado de demostración está aprobado con el alcance limitado de revisión de perfiles e incidencias del apartado 14, sin cobros ni revisión documental reales.
- Vídeo de un máximo de diez minutos según el usuario; objetivo acordado de siete a ocho minutos narrados.
- En el vídeo, el cliente confirma manualmente que el servicio se realizó y se muestra la liberación del pago simulado.
- La decisión posterior sobre citas, reseñas y privacidad exige que la liberación automática tras 48 horas sin respuesta ni incidencia funcione realmente en la demo, aunque ambas aplicaciones estén cerradas. Sustituye el alcance anterior de solo explicarla. En el vídeo se conserva la confirmación manual, sin esperar esas horas ni añadir un botón para adelantar el reloj.
- La decisión de preparación del vídeo permite validar esa automatización con un intervalo de 5 minutos en una prueba aislada, sin exigir una espera real de 48 horas como criterio de aceptación. No exige un segundo proyecto alojado ni autoriza reducir globalmente el plazo de la base compartida. La configuración normal de presentación y producto mantiene 48 horas; no se afirma haber observado esa espera si solo se probó el intervalo reducido.

#### Reglas aprobadas de citas, reseñas y privacidad

Fuente: [Precisar citas, reseñas y privacidad para una demo coherente](https://github.com/DRChanca/teloarreglo/issues/7).
Estas reglas prevalecen sobre los apartados anteriores incompatibles y sobre las cuestiones que más abajo se conservaban como pendientes.

**Solicitudes, propuestas y cambios**

- Puede haber varias solicitudes pendientes para un mismo intervalo. Ninguna lo reserva definitivamente.
- Para confirmar se comprueba la disponibilidad de todo el intervalo. No se confirman solapamientos ni se simula un cobro si existe conflicto.
- Las otras solicitudes no se cancelan automáticamente: se informa del conflicto y se propone otra hora.
- Cambiar precio, fecha, hora, duración, alcance o dirección requiere aceptación expresa de la otra parte. Se muestran condiciones anteriores y nuevas; mientras se decide siguen vigentes las anteriores.
- Una cita confirmada conserva su reserva mientras un cambio esté pendiente. Al aceptar otro horario se comprueba de nuevo su disponibilidad y solo entonces se sustituye la reserva anterior. Si hay conflicto, se mantiene la cita original sin cobrar diferencias.
- Rechazar una propuesta conserva chat e historial y permite enviar otra. Rechazar un cambio mantiene la cita original; rechazar la primera propuesta deja la cita sin confirmar ni reservar.
- El cambio de dirección debe quedar en Asturias (25-11-2026: antes debía respetar la cobertura profesional; ahora la zona de trabajo solo informa, [ADR 0001](adr/0001-zona-de-trabajo-informa.md)). El profesional puede solicitar una corrección, pero no sustituir por su cuenta el domicilio aportado por el cliente.
- Los aumentos de precio integrado requieren aceptación y pago simulado de la diferencia antes del trabajo adicional; las reducciones aceptadas producen devolución simulada. En pago directo se registra el acuerdo, sin certificar cobros externos.

**Inicio, finalización e incidencias**

- El profesional dispone de una acción «Comenzar trabajo», visible para el cliente, que distingue el inicio de la confirmación de cita y de la marca de realizado. Por sí sola no autoriza costes adicionales: un coste extra durante el trabajo se propone y acepta como cambio (ver «Cambios con el trabajo comenzado», 2026-11-23).
- Antes de comenzar, cualquiera de las partes puede cancelar sin penalización y con devolución total del pago integrado simulado.
- Tras comenzar, la solicitud de cancelación se trata como incidencia; el dinero queda pendiente de resolución, sin devolución ni entrega automática.
- El profesional marca «Realizado»; el cliente puede confirmar o comunicar una incidencia. La confirmación libera el pago integrado simulado.
- Las 48 horas se cuentan desde la marca de realizado con hora del servidor. El cierre y la liberación simulada deben ejecutarse aunque las dos aplicaciones estén cerradas, sin depender de la hora del teléfono.
- Se avisa al cliente al marcar realizado y se envía un recordatorio a las 24 horas si sigue pendiente y sin incidencia. Se explica el vencimiento y se ofrecen confirmar o comunicar incidencia.
- Una incidencia previa a la liberación bloquea la entrega automática. Confirmación, incidencia y vencimiento deben coordinarse para no entregar dos veces el mismo pago ni entregar uno bloqueado.
- Tras 48 horas sin respuesta ni incidencia, la cita queda «Finalizada sin confirmación del cliente» y se libera el pago integrado simulado. El mismo cierre se aplica a citas gratuitas o con pago directo, sin inventar cobros ni entregas.
- El cliente puede comunicar un problema tras el cierre; esto no revierte automáticamente una entrega ya registrada.
- La resolución administrativa de incidencias forma parte del alcance aprobado de la demo según el apartado 14; este acuerdo no acredita que ya esté implementada.

**Reseñas**

- Se permite una reseña por cita realizada, también para citas gratuitas o con pago directo y después del cierre automático sin respuesta.
- Nunca se genera una reseña automáticamente.
- Una queja de calidad no impide reseñar si ambas partes reconocen que se realizó el servicio, aunque el pago siga pendiente de revisión.
- Si se discute que el servicio haya ocurrido, la reseña espera a la revisión.

**Privacidad, multimedia y conservación**

- Solo las dos personas implicadas pueden leer la conversación y sus adjuntos privados. La excepción administrativa del apartado 14 permite revisar los datos necesarios de una cita con incidencia y las pruebas aportadas expresamente, sin acceso general al chat. El domicilio exacto no aparece en la búsqueda ni al abrir el chat. Al solicitar la cita, el profesional solo ve una zona aproximada de 400 m y el concejo; la dirección y las coordenadas exactas las ve cuando la cita se confirma (#38).
- Cada persona actúa en su nombre. El profesional propone condiciones, comienza y marca realizado; el cliente acepta las condiciones y confirma la realización. Los permisos deben comprobarse realmente, no solo ocultar botones.
- Fotos y vídeos se pueden enviar y abrir desde el primer contacto, antes de cualquier respuesta o aceptación del profesional.
- Compresión integrada automática con progreso y posibilidad de cancelar, sin modificar el original del teléfono. Si falla o el resultado supera los límites, se explica y no se envía silenciosamente el original.
- Para la demo: vídeos de hasta 40 segundos (decisión de 2026-11-23; antes un minuto), con un margen de 499 ms para que un clip que la galería muestra como «0:40» no se rechace; fotos de hasta 1600 píxeles en su lado mayor y vídeos de hasta 720p, sin ampliar archivos de menor resolución. Máximos tras comprimir: 2 MB por foto y 20 MB por vídeo. Formatos iniciales JPEG/PNG y MP4 compatible, compresión Android y Media3 Transformer; comprobar compatibilidad real según la arquitectura acordada.
- Se conservan entre sesiones los perfiles y operaciones preparados en la aplicación. No se añade una operación de reinicio ni borrado automático para la presentación.
- Se utilizan cuentas, direcciones y contenidos ficticios o autorizados sin exponer información privada de terceros. El carácter ficticio de perfiles y las simulaciones de pagos, suscripción y comprobación comercial se explican por voz, sin exigir avisos globales de demo en la interfaz para la presentación universitaria.
- Durante la preparación y presentación se conservan mensajes, adjuntos y propuestas sin edición ni borrado individual. No supone conservación indefinida en el producto final: la política de borrado comercial sigue pendiente.
- Este acuerdo no aprueba el diseño visual ni elige arquitectura o proveedor.

#### Criterios observables del recorrido acordado

- El catálogo contiene 21 perfiles ficticios de siete oficios y permite comparar sus servicios.
- La ubicación se obtiene mediante permiso GPS o entrada manual; los resultados se muestran en lista y mapa, todos por distancia, con aviso en los que están fuera de su zona de trabajo (25-11-2026; antes respetaban la cobertura).
- Una acción de una cuenta se refleja en la otra sin editar datos manualmente fuera de la aplicación.
- Las conversaciones permiten enviar y abrir una foto y un vídeo reales.
- El profesional propone alcance, fecha y precio; el cliente acepta y confirma mediante pago simulado, cuyo carácter no real se explica por voz.
- No se confirma una cita cuyo horario ya esté ocupado.
- El profesional marca realizado; el cliente confirma; la aplicación registra la liberación simulada y permite una reseña.
- Las operaciones del recorrido persisten al volver a abrir la aplicación.
- La interfaz entregada está disponible en castellano, inglés, francés y alemán; el vídeo muestra brevemente el selector.
- La escena de suscripción muestra precio y ventajas sin cobrar dinero; las imágenes y los datos ficticios están autorizados o creados para la demo.
- Visitas gratuitas o con coste y confirmación para pago directo siguen dentro del alcance, aunque el vídeo se centra en el pago integrado simulado.
- La automatización de cierre y liberación simulada a las 48 horas funciona con aplicaciones cerradas, respeta incidencias y evita entregas duplicadas; no se confunde la explicación del vídeo con evidencia de su funcionamiento.
- Fotos y vídeos se comprimen en la aplicación con los límites acordados, progreso, cancelación y aviso si no pueden enviarse.
- Fuera del vídeo principal se comprueban revisión de perfiles, resolución de incidencias, permisos del panel y registro de decisiones; no basta con mostrar sus pantallas.

#### Preparación del vídeo y cierre de decisiones

Fuente: [Acordar la preparación del vídeo, contingencias y paso a especificación](https://github.com/DRChanca/teloarreglo/issues/8).
Estas decisiones actualizan el calendario, la evidencia del reloj y la forma de comunicar las simulaciones de los acuerdos anteriores.

- Calendario: 27 de noviembre, recorrido completo integrado; 28, pruebas; 29–30, correcciones y grabación; 1 de diciembre, entrega del vídeo. Se envía el vídeo antes de la prueba posterior de la aplicación.
- La aceptación distingue aprobado, implementado y comprobado. Se necesita una lista de verificación del recorrido entre cuentas, persistencia al reabrir, archivos reales y compresión, citas/costes, permisos, incidencias, reseñas, idiomas y panel; no bastan pantallas aparentes. Las evidencias se obtienen durante la implementación, no se dan por existentes al cerrar el mapa.
- Automatización comprobada con intervalo de 5 minutos en una prueba aislada, con las apps cerradas y registros del servidor, sin exigir un segundo proyecto alojado ni afectar a datos preparados en la base compartida. Verificar también recordatorios, bloqueo por incidencia y ausencia de duplicados; pruebas automáticas con fechas controladas complementan la ejecución real corta.
- No se exige esperar 48 horas reales para aceptar esta entrega. Presentación/producto conservan 24 horas para el recordatorio y 48 para el cierre; el intervalo reducido queda aislado en pruebas. El vídeo mantiene confirmación manual, sin botón para acelerar el reloj.
- La app debe verse cuidada y fluida, no como una maqueta. Revisar pronto las primeras pantallas reales con el usuario antes de extender su diseño: navegación coherente, jerarquía visual, legibilidad, imágenes cuidadas y respuesta visible a acciones.
- Mostrar progreso de cargas/subidas y explicar fallos. No confirmar una operación pendiente de respuesta del servidor ni dejar bloqueos inexplicables.
- No se exigen banners globales de demo para la prueba universitaria. La narración informa de profesionales ficticios y simulaciones de pagos, suscripción y comprobación comercial. No se cobra ni se solicitan datos bancarios reales.
- La dependencia de internet se acepta expresamente sin conexión alternativa ni grabación de respaldo obligatorias por ahora. No se promete funcionamiento completo sin conexión.
- Identificar y conservar APK y versiones del panel/servidor utilizadas al grabar; comprobar disponibilidad de servicios y evitar despliegues improvisados durante la grabación. No reiniciar los datos preparados.
- Separar lo demostrado de los requisitos de negocio futuro. No prometer coste garantizado de 10 €/mes, ingreso bancario en 48 horas, verificación comercial real ni rentabilidad demostrada de la suscripción.
- Cerrar Wayfinder significa que las decisiones permiten pasar a especificación, no que se hayan construido o validado los servicios. Siguiente paso: consolidar una especificación implementable y después proponer y aprobar tickets con dependencias y reparto. No se generan tickets de implementación con este cierre.
- Las comprobaciones técnicas pendientes de la arquitectura deben hacerse pronto durante el trabajo posterior. Si revelan cambios necesarios de coste, alcance o tecnología, se vuelve al usuario antes de aplicarlos.

Teloarreglo conecta a particulares que necesitan arreglos con profesionales independientes y pequeñas empresas. Permite encontrar profesionales, contactar, concertar citas, acordar precios, pagar opcionalmente y dejar reseñas.

- Aplicación para Android.
- Mercado: España; lanzamiento inicial en Asturias.
- Usuarios registrados y contratación: mayores de 18 años.
- Panel web privado para administración.
- Proyecto con intención de lanzamiento como negocio real.
- No es un servicio de emergencias ni garantiza asistencia inmediata.

## 2. Usuarios y registro

- Una misma cuenta puede contratar servicios y ofrecerlos mediante un perfil profesional opcional.
- Se pueden consultar perfiles y buscar sin registrarse.
- Para contactar, solicitar citas o dejar reseñas se requiere una cuenta.
- Acceso con Google y correo/contraseña mediante Supabase Auth, sesión persistente y correo de verificación/recuperación mediante SMTP Brevo Free. Configuración y entrega real pendientes de validación.
- Se verificará el correo electrónico.
- El teléfono del profesional es obligatorio y público, pero no se exige verificarlo.
- Verificar el correo no equivale a verificar el negocio.

## 3. Idiomas

La interfaz estará disponible desde el lanzamiento en castellano, inglés, francés y alemán.

- Idioma inicial según el dispositivo cuando esté disponible; castellano como alternativa.
- Selector manual en ajustes.
- Mensajes, reseñas y descripciones conservan su idioma original, sin traducción automática inicialmente.
- Los profesionales indican qué idiomas hablan.
- Los clientes pueden filtrar por esos idiomas.

## 4. Catálogo y búsqueda

Categorías iniciales:

1. Fontanería.
2. Electricidad.
3. Carpintería.
4. Pintura.
5. Albañilería.
6. Reparaciones generales.
7. Limpieza (añadida por [#36](https://github.com/DRChanca/teloarreglo/issues/36)).

Un profesional puede seleccionar varias categorías y describir los servicios que ofrece.

La búsqueda ordena por cercanía al punto de búsqueda (casa, GPS, concejo o chincheta) e informa de si el concejo está en la zona de trabajo del profesional; la zona no excluye a nadie (25-11-2026, [ADR 0001](adr/0001-zona-de-trabajo-informa.md)).

- Búsqueda única por oficio y texto, ordenada por distancia al punto de búsqueda, con filtros de distancia máxima, valoración mínima y tiempo de respuesta (#87) en el dispositivo (#52, ver «Búsqueda única y zona de trabajo informativa»).
- Filtro por idiomas del profesional.
- Opciones de ordenación por valoración y número de reseñas.
- Relevancia, disponibilidad y reputación como criterios generales; ponderación pendiente.
- Espacios de posicionamiento de pago identificados como «Destacado».
- Un destacado solo va primero cuando su zona de trabajo incluye el concejo del punto de búsqueda; fuera de ella aparece por distancia, sin resalte (25-11-2026).
- Decisión de David (24-11-2026): en el listado principal de profesionales (catálogo por oficio, sin zona) los perfiles destacados van primero, con fondo más marcado y la etiqueta «Perfil destacado»; ahí no se aplica la regla de zona porque no hay concejo. Desde el 25-11-2026 ese orden es el de la búsqueda sin punto (visitantes, o si falla el orden por distancia), no una pantalla aparte.
- No se garantiza una primera posición permanente ni un número de clientes.
- Desde la Búsqueda se entra a Avelino, que recomienda hasta 3 profesionales por valoración ajustada y experiencia en el problema, sin que cuenten el plan ni el destacado (29-11-2026, ver «Avelino, consultor que recomienda profesionales y prepara la solicitud de cita»).

En Asturias se utilizará el término «concejo» para el municipio.

## 5. Perfil profesional y ubicación

El perfil incluye:

- Nombre y descripción del negocio o actividad.
- Servicios y categorías.
- Zona de trabajo.
- Teléfono visible para llamar.
- Fotos de trabajos anteriores.
- Reseñas y respuestas.
- Idiomas hablados.
- Tabla opcional de servicios y precios orientativos.
- Dirección comercial y ubicación en el mapa cuando corresponda.

Se recogerá una dirección para obtener su concejo o municipio. Los profesionales con local pueden mostrar su dirección comercial exacta. Quienes trabajan desde casa pueden mostrar solo el concejo y la zona de servicio, sin obligación de publicar su domicilio; podrán optar por publicarlo.

El profesional seleccionará los municipios o concejos donde presta servicio (zona de trabajo, al menos uno). Desde el 25-11-2026 la zona informa, no restringe, y en un perfil publicado se cambia sin revisión ([ADR 0001](adr/0001-zona-de-trabajo-informa.md)).

La dirección exacta del cliente nunca será pública. Decisión de 2026-11-23 (#38): mientras la cita está solicitada o propuesta, el profesional solo ve un círculo de 400 m y el concejo; la dirección y las coordenadas exactas, con «Cómo llegar», se le muestran cuando la cita se confirma. El centro del círculo lo calcula el servidor una sola vez al crear la solicitud, desplazado al azar hasta 300 m de la casa (distribución uniforme en el disco), de modo que la casa queda siempre dentro del círculo pero no necesariamente en su centro, y repetir la consulta no permite deducirla. La protección está en el servidor: las cuentas de la app no pueden leer las columnas de dirección y coordenadas de la cita, y la única vía es una función que solo las entrega al cliente y, tras la confirmación, al profesional. Sin clave de Google Maps, la app muestra el texto «zona aproximada de 400 m en <concejo>». Para buscar bastará con una zona o localidad. La dirección de casa del cliente (#37) se guarda de forma privada, solo legible por su propietario, y únicamente se comparte si el cliente la deja en una solicitud de cita.

## 6. Revisión y verificación de profesionales

- Revisión básica antes de que el perfil aparezca públicamente.
- El profesional aporta datos y documentación para acreditar su relación con el negocio.
- Administración realiza la revisión desde su panel.
- Google Maps sirve como apoyo para contrastar negocio, dirección y ubicación, no como prueba suficiente de titularidad.
- Se admitirán profesionales sin local abierto al público o sin ficha en Google Maps.
- La insignia «Verificado» indicará el alcance de las comprobaciones realizadas.
- La verificación no garantiza la calidad del trabajo ni acredita automáticamente titulaciones.
- Pagar la suscripción no compra la verificación.
- Activar cobros integrados requerirá, además, completar las comprobaciones del proveedor de pagos.
- Un profesional puede recibir contactos y citas sin activar los cobros integrados.

## 7. Contacto y chat

- Chat dentro de la aplicación.
- Cliente y profesional pueden enviar mensajes, fotos y vídeos.
- El cliente puede enviar fotos y vídeos desde el primer contacto, antes de que el profesional responda, acepte una solicitud o confirme una cita. Sirven para aportar contexto del problema antes de acordar alcance y precio; no requieren aceptación previa del profesional.
- Teléfono del profesional visible para quienes prefieran llamar.
- El chat permite explicar el problema, solicitar información y compartir resultados.
- El profesional puede enviar propuestas de precio que el cliente acepte expresamente.
- Límites, formatos iniciales y conservación durante la demo acordados en el apartado 1 y en la [arquitectura](arquitectura-demo.md); compatibilidad real pendiente de comprobación. Conservación y borrado del producto comercial requieren su propia política.

## 8. Precios y propuestas

No es obligatorio fijar el precio del trabajo para solicitar una cita.

Cada profesional puede publicar voluntariamente una tabla de servicios básicos con sus propios precios; la plataforma no impondrá tarifas.

Cada entrada debe explicar:

- Servicio y alcance.
- Unidad: hora, trabajo, unidad, metro cuadrado u otra apropiada.
- Qué incluye.
- Materiales y desplazamientos incluidos o aparte.
- Si el precio es orientativo o cerrado.
- Precio con IVA incluido cuando corresponda para consumidores.

Si una visita tiene coste aunque no se realice una reparación, debe comunicarse antes de confirmar la cita.

Un precio pactado con un cliente no cambia para ese cliente (decisión de 2026-11-23): la cita guarda el importe en el momento en que se fija y ninguna edición posterior del perfil lo modifica.

Las propuestas en el chat permiten dejar constancia del trabajo y del importe aceptados. Si aparece un coste adicional, el profesional debe comunicar el nuevo importe y obtener aceptación expresa antes de cobrarlo en la aplicación.

Investigación de apoyo: [Servicios por oficio](investigacion-servicios.md). Sus propuestas de catálogo no constituyen una clasificación demostrada de demanda en Asturias.

## 9. Agenda y citas

### Concepto

Una cita es una cita: no se crean tipos separados para «valoración» y «realización del trabajo». Su alcance se acuerda entre las partes.

### Solicitud y confirmación

- El cliente consulta disponibilidad y solicita una hora de inicio.
- Aporta descripción del problema y dirección del trabajo. Hasta la confirmación, el profesional solo ve una zona aproximada de 400 m y el concejo (#38).
- La solicitud aparece como «Pendiente de confirmación».
- Solicitar una hora no la reserva definitivamente.
- El profesional configura una duración habitual y puede ajustarla al revisar la solicitud.
- El profesional puede confirmar directamente la solicitud original si no modifica sus condiciones ni añade costes.
- Añadir un coste de visita o desplazamiento es opcional.
- Si añade costes, el cliente debe aceptarlos antes de confirmar la cita.
- No se pueden confirmar citas solapadas.

Los cambios de duración y demás condiciones requieren aceptación expresa según las reglas aprobadas del apartado 1.

### Organización de la agenda

- Una sola agenda por perfil profesional inicialmente.
- Sin gestión de empleados ni citas simultáneas de varios trabajadores.
- El profesional configura horarios disponibles.
- Puede bloquear tiempo para desplazamientos, descansos o trabajos externos.
- Las citas confirmadas ocupan sus intervalos.
- Cliente y profesional pueden cancelar o proponer otra fecha.
- Se notifica a la otra parte.
- Sin penalizaciones económicas por cancelación inicialmente.

### Citas acordadas por teléfono

Desde el lanzamiento, el profesional podrá registrar una cita acordada por llamada e invitar al cliente a confirmarla en su cuenta.

### Finalización y ausencias

- El profesional puede marcar una cita como realizada.
- El cliente puede confirmarlo o comunicar un problema.
- Si no responde, recibe recordatorios.
- Tras 48 horas sin respuesta ni incidencia desde la marca de realizado se cierra como «Finalizada sin confirmación del cliente», según la revisión del apartado 1; sustituye el plazo anterior de siete días.
- Se permite reclamar posteriormente.
- El silencio no autoriza cobros ni genera reseñas automáticas.
- Si se discute que la cita haya ocurrido, queda en revisión por administración.
- Ambas partes pueden comunicar una ausencia de la otra.
- Las ausencias se registran de forma privada, admiten reclamación y no generan inicialmente multas ni reseñas de trabajo realizado.

## 10. Pagos por trabajos

Los pagos dentro de la aplicación estarán incluidos en la primera versión y serán opcionales.

- Para pago integrado se paga el total acordado antes de confirmar la cita y la entrega queda pendiente de realización, según el apartado 1. Sustituye la propuesta anterior de pagar solo al terminar; en esta demo todo el dinero es simulado.
- El profesional propone el importe y el cliente lo revisa y autoriza expresamente; los cambios requieren nueva aceptación.
- No se cobran incrementos automáticamente.
- Se permite pagar directamente al profesional, por ejemplo en efectivo o con su datáfono.
- La aplicación distinguirá pagos externos de los que realmente procesa.
- No habrá comisión propia de Teloarreglo por trabajo inicialmente.
- Las comisiones del proveedor de pagos se descontarán al profesional, informándole previamente.
- No se añadirá inicialmente un recargo al cliente.
- Proveedor, tarifas, impuestos, liquidaciones y operativa de cobros pendientes de selección y revisión.

### Devoluciones y reclamaciones

- El profesional puede devolver total o parcialmente un pago integrado.
- La devolución queda registrada y se notifica al cliente.
- No se promete reembolsar automáticamente cualquier trabajo discutido.
- Una incidencia puede incluir pruebas y contacto con administración.
- Se distingue la mediación de la plataforma de las obligaciones legales del profesional.
- No se ofrece una garantía técnica universal ni cobertura económica del trabajo por parte de Teloarreglo.
- No se traslada automáticamente la protección de envíos de Wallapop a reparaciones presenciales.

## 11. Reseñas y confianza

- Una reseña por cita realizada.
- Puntuación de 1 a 5 estrellas y comentario.
- Fotos opcionales del trabajo.
- Se advertirá que no deben publicarse caras, direcciones ni otros datos privados.
- Se muestra la media y el número de valoraciones.
- El profesional puede responder públicamente.
- No puede modificar ni borrar la reseña del cliente, pero sí denunciarla.
- Pagar fuera de la aplicación no impide valorar una cita realizada y registrada.
- Una disputa sobre la calidad no impide por sí sola publicar una reseña si consta que el servicio se realizó.
- Si se discute si la cita ocurrió, se revisa antes de habilitar la reseña.
- Las citas cerradas sin respuesta no publican reseñas automáticas; el cliente puede escribir posteriormente una reseña, salvo disputa sobre si el servicio ocurrió pendiente de revisión.

## 12. Suscripción y posicionamiento

Esta es la decisión final y sustituye las propuestas intermedias de pago único, solo visibilidad o solo herramientas de gestión.

### Perfil gratuito

Conserva:

- Presencia en las búsquedas.
- Contactos y teléfono público.
- Chat con fotos y vídeos.
- Agenda y citas.
- Cobros opcionales dentro de la aplicación.
- Reseñas.
- Posibilidad de verificación independiente del pago.

### Suscripción opcional: 5 €/mes

Precio inicial provisional, pendiente de revisar costes y tratamiento fiscal.

Incluye:

1. Estadísticas de consultas y citas.
2. Exportación de agenda.
3. Plantillas de presupuestos.
4. Ventajas de posicionamiento mediante espacios «Destacados».

Reglas:

- Los destacados se identifican claramente.
- Solo van primero en búsquedas cuyo concejo está en su zona de trabajo (25-11-2026: fuera de ella aparecen por distancia, sin resalte).
- No se garantiza una posición fija, exclusiva o permanente ni un volumen de contactos.
- El reparto entre suscriptores y el detalle de las ventajas quedan pendientes.
- La suscripción es la única fuente de ingresos propia acordada inicialmente.
- No hay comisión propia por los trabajos.
- La renovación puede cancelarse en cualquier momento.
- Las ventajas se conservan hasta terminar el periodo pagado.
- Cancelar no elimina el perfil gratuito ni las citas.

La facturación de ventajas digitales en Android y el pago de servicios físicos se revisarán por separado conforme a las reglas de Google Play aplicables. No se presupone que ambos utilicen el mismo sistema.

Investigación de apoyo: [Modelo de Wallapop](modelo-wallapop.md).

## 13. Notificaciones y seguridad de uso

- Notificaciones de mensajes, solicitudes y cambios de citas.
- Contadores de lo que está sin atender (30-11-2026): cada conversación muestra la suma de mensajes sin leer y cambios de cita sin ver; al abrirla se atiende todo y ambos contadores bajan. El menú inferior muestra en «Avisos» los avisos sin leer y en «Conversaciones» la suma de los contadores de sus chats.
- Recordatorios de confirmación de finalización.
- Gestión de notificaciones desde ajustes.
- Denuncia de perfiles, mensajes y reseñas.
- Bloqueo de nuevos contactos de otra persona.
- Bloquear no borra el historial ni cancela automáticamente citas o pagos pendientes.

## 14. Administración

### Alcance aprobado para la demo

Fuente: [Decidir qué administración necesita la demo y qué queda simulado](https://github.com/DRChanca/teloarreglo/issues/9).
La aprobación exige funcionamiento real del panel y sus permisos; no significa que esté implementado. Los movimientos de dinero y la comprobación comercial siguen siendo simulados.

**Acceso y registro**

- Panel web privado con cuenta administradora del equipo, separada de las cuentas de cliente y profesional.
- La autorización se comprueba en el servidor: un usuario normal no puede concederse el rol ni ejecutar acciones administrativas aunque conozca sus rutas.
- Las decisiones quedan registradas con administrador, fecha y motivo obligatorio y se reflejan en las cuentas afectadas, con aviso a las partes.
- No se permite borrar el historial ni editar decisiones ya ejecutadas. No se promete atención comercial ni un plazo garantizado de resolución.

**Perfiles ficticios**

- El catálogo puede estar precargado y aprobado; se dispone además de un perfil de prueba para comprobar aprobación, rechazo y nueva presentación.
- Un perfil pendiente o rechazado no aparece en búsquedas. El rechazo muestra un motivo al profesional y permite corregir el perfil y solicitar nueva revisión.
- El administrador aprueba o rechaza, pero no reescribe los datos del profesional.
- Los cambios de datos públicos de un perfil aprobado requieren nueva revisión. Hasta aprobarse sigue visible la última versión aprobada; si se rechazan, esa versión permanece. Excepción de 2026-11-23: servicios, precios orientativos y foto de portada los publica el propietario sin revisión (ver «Actualización: decisiones de David del 23 de noviembre de 2026»). Excepción de 2026-11-25 ([ADR 0001](adr/0001-zona-de-trabajo-informa.md)): en un perfil publicado, añadir o quitar concejos de la zona de trabajo se aplica sin revisión y queda en un registro de solo inserción que el administrador puede consultar; aprobar una versión posterior conserva la zona vigente. La primera versión, zona incluida, sí se revisa.
- Revisar un cambio de perfil no elimina citas ni conversaciones. Los cambios de agenda no necesitan revisión administrativa. Decisión de David (#41, 24 de noviembre de 2026): el profesional rellena su agenda semanal al presentar el perfil a revisión, no después de la aprobación; se guarda con la presentación y sigue sin necesitar revisión.
- La comprobación comercial de estos perfiles es simulada y se explica por voz, sin exigir avisos globales de demo en la interfaz para la prueba universitaria. La narración no presenta una insignia como acreditación comercial auténtica. No se solicita documentación personal real.

**Incidencias y privacidad**

- El administrador puede consultar los datos de la cita, las condiciones aceptadas, los movimientos simulados y las pruebas aportadas expresamente a esa incidencia.
- No tiene acceso general a los chats. Las partes pueden aportar mensajes, fotos o vídeos concretos para revisión.
- Antes de aportar una prueba se avisa de que será visible para la otra parte y administración. Ambas partes pueden consultar las pruebas presentadas en su incidencia y añadir información mientras siga abierta, sin borrar lo ya aportado.
- Este acceso limitado es la excepción expresa al acceso privado entre las dos partes; no autoriza explorar otras conversaciones.

**Resolución**

- Sobre el importe integrado simulado que siga pendiente en esa cita, el administrador puede entregarlo al profesional, devolverlo íntegramente al cliente o repartirlo mediante devolución parcial y entrega del resto.
- Se requiere motivo y se impiden importes fuera del saldo pendiente, movimientos duplicados y modificaciones de pagos ya entregados. La resolución debe coordinarse con la confirmación y el reloj de 48 horas.
- Por separado se registra si consta que el servicio se realizó, que no se realizó o que faltan pruebas. Si consta realizado se habilita la reseña; si no se realizó no se habilita; si faltan pruebas, la disputa sobre realización sigue pendiente.
- La decisión sobre realización no se deduce del reparto del dinero: devolver un importe no significa necesariamente que el servicio no ocurriera. Una queja de calidad no bloquea por sí sola una reseña de un servicio reconocido como realizado.
- Una incidencia posterior a la entrega puede revisarse y tener una conclusión registrada, incluida la revisión de realización y posibilidad de reseñar. No se ofrecen acciones para revertir fondos ya entregados ni se simula una devolución de dinero que ya no está pendiente.
- En citas gratuitas o con pago directo no se inventa un saldo administrado por la aplicación.

**Comprobación y exclusiones**

- Se comprueban fuera del vídeo principal aprobación y rechazo de perfiles, resolución de incidencias, permisos y registro de decisiones. El guion conserva la historia aprobada con confirmación manual, sin escenas administrativas obligatorias.
- Quedan fuera de esta demo la revisión documental real, gestión de categorías, estadísticas administrativas, sanciones y moderación general. No se operan cobros reales ni se revisan negocios auténticos.

### Visión comercial posterior

La visión del producto incluye un panel privado para:

- Revisar altas y verificar negocios.
- Revisar documentación y el alcance de la verificación.
- Gestionar categorías.
- Atender denuncias e incidencias.
- Revisar disputas sobre realización de citas.
- Suspender cuentas cuando corresponda.

Los procedimientos documentales, permisos adicionales y plazos de atención comercial quedan por definir; no amplían automáticamente el alcance aprobado para la demo.

## 15. Alcance inicial y ampliaciones

El alcance funcional inicial acordado comprende las funcionalidades descritas, incluidos:

- Chat con fotos y vídeos.
- Citas telefónicas registrables.
- Pagos opcionales integrados sin comisión propia.
- Suscripción con herramientas de gestión y posicionamiento.
- Los cuatro idiomas.
- Panel de administración.

La secuencia de implementación y el lanzamiento de una prueba limitada se definirán antes de desarrollar. No se considera que una funcionalidad esté aplazada solo porque se propusiera así en un punto anterior de la conversación: los pagos se reincorporaron expresamente al alcance inicial.

Fuera del alcance inicial:

- Comisión propia por trabajo.
- Gestión de empleados y múltiples agendas por negocio.
- Traducción automática de contenido de usuarios.
- Penalizaciones económicas por cancelación o ausencia.
- Servicio de emergencias garantizado.
- Protección universal o garantía técnica financiada por la plataforma.

## 16. Decisiones pendientes antes del desarrollo o lanzamiento

### Producto y operativa

- Convertir la [arquitectura y contratos aprobados](arquitectura-demo.md) en una especificación implementable y validar concurrencia, permisos, pruebas aportadas, resoluciones administrativas y automatización de 48 horas, sin ampliar el acceso a conversaciones privadas.
- Requisitos documentales concretos de verificación y revisión periódica.
- Reglas del posicionamiento destacado y métricas de la suscripción.
- Validar la compresión Android/Media3 con JPEG/PNG y MP4 compatible. Moderación y política de conservación y borrado para el producto comercial siguen pendientes; los límites de la demo están aprobados en el apartado 1.
- Alcance y formato de exportaciones y plantillas.
- Políticas y plazos de reclamación, devolución y atención.

### Tecnología y proveedores

- Provisionar y comprobar la arquitectura elegida: Kotlin/Compose, Supabase Free, React/TypeScript y Cloudflare Pages Free; fijar versiones compatibles, sin dar por validada la implementación.
- Configurar y comprobar Supabase Auth, SMTP Brevo, FCM y Google Maps. Concejo mediante GPS/pin y polígonos IGN/CNIG con PostGIS, con confirmación en fronteras. Decisión de 2026-11-23 (#37): la dirección de casa se introduce con autocompletado de Google Places (API New, de pago por uso, con la misma clave de Maps); si Places no está disponible, pin o GPS con texto manual. El concejo se sigue obteniendo en servidor a partir del punto, no del texto.
- Proveedor de pagos apto para plataforma de profesionales.
- Flujo de liquidaciones, devoluciones, contracargos y costes asociados.
- Facturación y gestión de suscripciones conforme a las reglas de distribución de Android.
- Comprobar cuotas de Supabase Storage, automatización y disponibilidad en Free, entrega de notificaciones, remitente/dominio de correo, activación explícita de billing de Maps y costes operativos. No contratar ni degradar alcance automáticamente.

### Legal y lanzamiento

- Disponibilidad del nombre Teloarreglo, marca y dominios.
- Privacidad, protección de datos, conservación y eliminación de cuentas.
- Tratamiento seguro de direcciones, documentación y conversaciones.
- Condiciones de uso, contratación, suscripción y responsabilidades.
- Fiscalidad y facturación del profesional y de la plataforma.
- Plan de prueba en Asturias, incorporación de profesionales y criterios de éxito.

Estas cuestiones no se consideran resueltas por este documento y requerirán decisiones explícitas o revisión especializada cuando corresponda.
