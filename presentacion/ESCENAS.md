# Vídeo Teloarreglo — contrato de escenas

Vídeo de hackathon (programa universitario de emprendimiento, Asturias), máx. 10 min, en español.
Layout 16:9 (1920×1080): **izquierda ~62 %** escena 3D Three.js; **derecha ~38 %** un móvil (marco) que muestra
capturas/clips reales de la app. David narra en directo leyendo `GUION.md` y graba la pantalla con OBS.

**Historia (la del guion):** lunes por la tarde, llueve en Oviedo. En casa de Marta el tubo de debajo del
fregadero **gotea sin parar** y hay un cubo debajo. Cuenta el problema a Avelino con una foto, elige a
Fontanería Nalón, paga en la app (45 € + 2,25 €), el fontanero llega esa misma tarde (19:30), descubre el tubo
agrietado y pacta el cambio (60 € + 3 € = 63 €), cobra sus 60 € íntegros y recibe una reseña de 5★.

**Controles:** → o espacio, siguiente paso (primero los medios de la escena, luego la escena siguiente; tras s13,
la tarjeta final con logo y lema); ← retrocede; ↓/↑ cambia solo de medio; 0–9 y q/w/e/r saltan a s00–s13 (la
misma tecla reinicia la escena); F pantalla completa; H HUD (escena, medio, segundos, fps); M música ambiental
generativa (desactivada por defecto).

Medios de la app: `presentacion/media/<id>.<mp4|png>` y `presentacion/media/manifest.json`
(`{"s03": ["s03a.mp4"], ...}`: lista de medios por escena). Los clips son verticales (9:20) y se paran en el
último fotograma. Si falta un medio, el móvil muestra un placeholder con el nombre de la pantalla; s12 no tiene
captura y muestra una tarjeta HTML «Modelo de ingresos». Los textos de cada escena están en `app/datos.js`.

| id | tiempo | escena 3D (izquierda) | app (derecha) |
|----|--------|------------------------|---------------|
| s00 | 0:00–0:20 | **Título**: la cámara empieza sobre un mar de nubes con luna, lo cruza y baja hacia el valle bajo la lluvia; el logo «teloarreglo» se resuelve letra a letra. | pantalla de inicio (Búsqueda) |
| s01 | 0:20–1:00 | **El problema**: primer plano del tubo que gotea en el cubo; la cámara se abre hasta la cocina con Marta y el móvil. Aparece el WhatsApp de la familia: «Llama al cuñado de Pili, que ye muy apañáu». | — (placeholder) |
| s02 | 1:00–2:00 | **El dolor y la oportunidad**: sobre la casa flotan las cuatro preguntas («¿Qué oficio necesito?», «¿Me fío?», «¿Cuánto cuesta?», «¿Cuándo viene?»); un arco une la casa con el pueblo. Los datos de mercado se dicen por voz. | Búsqueda con filtros |
| s03 | 2:00–3:00 | **Avelino (IA)**: el bocadillo neón «IA»; el texto y la foto viajan hacia él y Avelino lo entiende a la primera («Parece el sifón del fregadero», «Gotea por la unión», «Con el cubo vas bien»). Crédito de la foto en pantalla. | Avelino: el problema con foto |
| s04 | 3:00–3:45 | **Recomendación**: tres tarjetas se alzan sobre el pueblo con su motivo (Agua Clara Gijón, Fontanería Nalón —elegida—, Grifería del Avilés) y una placa «Plan / Destacado no puntúan · La recomendación no se compra». El consejo de seguridad solo se menciona por voz. | tres recomendados |
| s05 | 3:45–4:15 | **Solicitud de cita**: calendario (martes 1 de diciembre), franja de tarde y una única solicitud que vuela a Fontanería Nalón. | fecha y franja; solicitud enviada |
| s06 | 4:15–5:15 | **El profesional**: taller y furgoneta de Fontanería Nalón; aviso, solicitud, borrador del Asistente y propuesta «Hoy, 19:30 · 60 min · 45 €». | móvil del profesional: solicitud y propuesta (y, si existe `s06b`, el Asistente redactando) |
| s07 | 5:15–5:50 | **Pago integrado + Protección**: las monedas entran en la caja fuerte («Retenido hasta que el trabajo esté hecho»); escudo «5 % Protección». 45 € + 2,25 € = 47,25 €. | pagar y confirmar |
| s08 | 5:50–6:50 | **Ventana de llegada**: mapa del valle; lejos, un círculo aproximado; al acercarse, el pin exacto; a 100 m, el momento «Tu profesional está cerca». | compartir ubicación; mapa de la clienta |
| s09 | 6:50–7:30 | **El trabajo**: el fontanero trabaja agachado, propone el cambio («tubo agrietado», 45 € → 60 €), Marta lo acepta (+ 15 € + 0,75 €), deja de gotear y empieza a amanecer. | cita en curso, cambio pactado, realizada |
| s10 | 7:30–8:00 | **Reseña y garantía**: se liberan los 60 € íntegros, suben las cinco estrellas y aparece el escudo de 30 días de garantía. | confirmar y reseñar; reseña publicada |
| s11 | 8:00–8:40 | **Para el profesional**: tres pedestales (Gratis / Pro 5 € / Pro Asistente 15 €) con Estadísticas y Analíticas. | planes y Estadísticas; Analíticas |
| s12 | 8:40–9:30 | **Modelo de ingresos** (escena de negocio): un tablero holográfico que se construye por pasos: el trabajo llega íntegro al profesional; dos fuentes hacia Teloarreglo (suscripciones Pro 5 €/mes y Pro Asistente 15 €/mes; Protección = 5 % de cada pago integrado, mín. 1,50 €, máx. 50 €); el Fondo de Protección se llena y paga garantías y compensaciones; etiqueta «escenario simulado». | tarjeta HTML «Modelo de ingresos» con el caso del vídeo (Protección 2,25 € + 0,75 € = 3,00 € sobre 60 €; el profesional recibe 60 € íntegros) |
| s13 | 9:30–10:00 | **Cierre**: la casa en paz al amanecer; la cámara se aleja y el valle se llena de puntos conectados; logo y lema «Tú cuéntalo, que ya te lo arreglamos.». Un → más lleva a la tarjeta final limpia para cortar la grabación. | Búsqueda / logo |

Marca: verde oscuro `#1F5C46` (wordmark «teloarreglo»), fondo crema `#F7F7F2`, acento dorado `#8A5A00`
(«Perfil destacado»), Avelino = bocadillo de chat «IA» lila con borde neón cian→magenta animado.
Todo el dinero y los profesionales de la demo son simulados/ficticios (se dice por voz).
Crédito de la foto del sifón: «Leaking PVC Pipe Under Sink – P Trap», CC BY 2.0, Wikimedia Commons (en pantalla en s03 y s04).
