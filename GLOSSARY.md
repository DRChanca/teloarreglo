# Teloarreglo

Plataforma que conecta a una persona que necesita un arreglo en casa con un
profesional que trabaja en su zona de Asturias.

## Partes

**Profesional**:
Quien ofrece sus oficios mediante un perfil aprobado y atiende las citas.
_Evitar_: trabajador, operario, técnico

**Cliente**:
La cuenta que contacta con un profesional y le solicita citas.
_Evitar_: usuario (para esta parte), contratante

**Teléfono de contacto**:
Número privado y obligatorio del cliente; solo lo ve el profesional de una cita
confirmada, igual que la dirección exacta, para llamarle.
_Evitar_: teléfono (a secas), móvil del cliente

## Planes

**Plan**:
Nivel de suscripción de un perfil profesional: Gratis, Pro (5 €/mes) o Pro
Asistente (15 €/mes); cada uno incluye todo lo del anterior.
_Evitar_: suscripción (para el nivel), tier, premium

**Asistente**:
Ayuda del plan Pro Asistente que prepara borradores de respuestas y propuestas;
nunca envía nada: siempre lo envía el profesional.
_Evitar_: agente, bot, IA (como nombre)

**Confirmación de visita**:
Pregunta «¿Estarás en casa?» que el Asistente hace al cliente antes de una cita
confirmada; si responde que sí, sustituye al aviso para llamar.
_Evitar_: llamada del agente, recordatorio

**Estadísticas**:
Cifras de visibilidad del plan Pro: apariciones en búsquedas, conversaciones
nuevas y citas del mes.
_Evitar_: analíticas, métricas

**Analíticas del negocio**:
Cifras de rendimiento del plan Pro Asistente: ingresos, importe medio, paso de
conversación a cita, tiempo de respuesta frente a su zona y lo que más le piden.
_Evitar_: estadísticas, informes, dashboard

**Cuadro de ingresos**:
Página de administración con lo que ingresa Teloarreglo por planes y Protección,
y un escenario simulado a escala.
_Evitar_: dashboard, métricas de negocio

## Dinero

**Pago integrado**:
Pago de una cita hecho dentro de la app; Teloarreglo lo retiene hasta que el
trabajo se da por realizado.
_Evitar_: pago por la app, pago online

**Pago directo**:
Pago de una cita acordado fuera de la app (efectivo, datáfono…); la app solo
registra el acuerdo.
_Evitar_: pago en mano, pago externo

**Protección**:
Cargo que acompaña a todo pago integrado y queda para Teloarreglo; a cambio, el
cliente tiene garantía tras el cierre de la cita y compensación si el
profesional no se presenta.
_Evitar_: seguro, comisión, tasa de servicio

**Fondo de Protección**:
Lo cobrado en Protección menos lo pagado por garantías y compensaciones; nunca
sale del importe del profesional.
_Evitar_: bote, reserva

**Reclamación de garantía**:
Petición del cliente, dentro de los 30 días siguientes al cierre de una cita
con pago integrado, de que el fondo de Protección le devuelva parte o todo lo
pagado por un trabajo defectuoso.
_Evitar_: incidencia (reservada a antes de liberar el pago), queja

## Citas

**Ventana de llegada**:
La hora previa al inicio de una cita confirmada (media hora si el profesional
tiene otra cita comenzada) en la que el cliente puede ver dónde está el
profesional y recibe un aviso cuando está a 100 m de la casa. Termina al
comenzar el trabajo, al cancelar la cita o una hora después del inicio.
_Evitar_: seguimiento, tracking, zona de llegada

## Búsqueda

**Búsqueda**:
La única forma de encontrar profesionales: perfiles aprobados filtrados por
oficio, texto, distancia máxima, valoración mínima y tiempo de respuesta, con los destacados de la
zona primero y el resto por cercanía al punto de búsqueda.
_Evitar_: Cerca de mí, búsqueda por proximidad, catálogo (como pantalla distinta)

**Oficio**:
Cada una de las categorías fijas de trabajo (fontanería, electricidad…) que
elige un profesional; es lo que filtra la búsqueda.
_Evitar_: servicio, categoría (como filtro)

**Servicio**:
Lo que un profesional describe con sus palabras que hace, con o sin precio
orientativo; no es un filtro.
_Evitar_: oficio

**Distancia máxima**:
Límite que elige la persona sobre el tramo de distancia al punto de búsqueda;
deja fuera a quien lo supere, destacados incluidos, y a quien no tiene
ubicación.
_Evitar_: radio, km lejos de ti

**Punto de búsqueda**:
El lugar desde el que se ordena la búsqueda: la casa por defecto; el GPS, un
concejo o una chincheta solo cuando la persona lo elige.
_Evitar_: ubicación del usuario, posición

**Casa**:
La dirección guardada de una cuenta que contrata, punto de búsqueda por defecto.
_Evitar_: domicilio (reservado al del profesional), dirección de trabajo

**Concejo**:
Municipio asturiano oficial (código INE) que contiene el punto de búsqueda.
_Evitar_: municipio, zona, ciudad

**Zona de trabajo**:
Concejos en los que un profesional trabaja habitualmente. Informa, no
restringe: se puede acordar un trabajo fuera de ella.
_Evitar_: cobertura, área de servicio, radio

**Fuera de su zona**:
Profesional cuya zona de trabajo no incluye el concejo del punto de búsqueda o
de la cita. Aparece igualmente por distancia, con un aviso, y se puede contratar.
_Evitar_: fuera de cobertura, lejano

**Destacado**:
Perfil con un plan de pago activo (Pro o Pro Asistente); solo va primero si su
zona de trabajo incluye el concejo del punto de búsqueda.
_Evitar_: patrocinado, premium

**Tramo de distancia**:
Distancia en línea recta redondeada hacia arriba a múltiplos de 500 m; nunca la
exacta.
_Evitar_: distancia exacta, kilómetros

**Avelino**:
Consultor de la app con el que el cliente habla de su problema, con texto y
fotos; le recomienda profesionales de la búsqueda y le prepara la solicitud de
cita, que siempre envía el cliente.
_Evitar_: Asistente (reservado al del profesional), bot, chat de IA

**Recomendación**:
Los 3 perfiles que Avelino propone, ordenados en el servidor por la valoración
ajustada (media como si el perfil tuviera además 3 reseñas de 4★) más la
experiencia en el problema; ni el plan ni el destacado cuentan. Cada uno lleva
su motivo, armado con datos reales.
_Evitar_: ranking, sugerencia patrocinada

**Consulta**:
Conversación de un cliente con Avelino sobre un problema; tiene una abierta a la
vez, que se cierra al empezar otra.
_Evitar_: conversación (reservada al chat cliente–profesional), sesión, chat con Avelino

**Solicitud de cita**:
Petición que el cliente envía a un profesional con el problema, la fecha, la
franja y la dirección; las fotos las aporta en su conversación. La prepare o no
Avelino, siempre es del cliente.
_Evitar_: reserva, encargo, petición de Avelino

**Experiencia en el problema**:
Citas cerradas de un perfil, con el trabajo reconocido, cuyo tipo de problema
es el mismo; solo cuentan las solicitadas con Avelino. Avelino la suma a la
valoración al recomendar: 0,2 estrellas por cita, hasta 3.
_Evitar_: experiencia (a secas), años de oficio, trabajos realizados

**Tipo de problema**:
Cada una de las clases fijas de problema dentro de un oficio (fugas, atascos,
persianas…) a la que Avelino asigna lo que cuenta el cliente.
_Evitar_: categoría, subcategoría, servicio

## Perfil

**Valoración**:
Media de las estrellas (1 a 5) de las reseñas de un perfil, junto con cuántas
son; un perfil sin reseñas no tiene valoración.
_Evitar_: rating, nota, puntuación (para la media)

**Valoración mínima**:
Filtro de la búsqueda que deja solo los perfiles cuya valoración alcanza 3 o 4
estrellas; los perfiles sin reseñas quedan fuera mientras está activo.
_Evitar_: filtro de reviews

**Foto de portada**:
La única imagen de un perfil, elegida por su propietario; sin ella se muestra
la ilustración del oficio.
_Evitar_: foto de perfil, avatar

**Tiempo de respuesta**:
Mediana de lo que tarda un profesional en contestar por primera vez en sus diez
conversaciones más recientes, contando 24 h si no contesta en ese plazo; se
muestra como tramo («Responde al instante», «en menos de 30 min»…), nunca exacto.
_Evitar_: tiempo medio, velocidad de respuesta
