# La recomendación de Avelino no se compra

Status: accepted (29-11-2026). Origen: [Fórmula de recomendación: valoración ponderada por experiencia en el problema](https://github.com/DRChanca/teloarreglo/issues/98)
y [Tipo de problema de una cita para contar la experiencia en el problema](https://github.com/DRChanca/teloarreglo/issues/97),
dentro de la especificación de Avelino (#103). Implementado en `supabase/functions/avelino/recommend.ts` y
`recommendation.ts` (#106), con los datos de `public.recommendation_facts` (#104).

Avelino se presenta como un consultor: el cliente le cuenta un problema y recibe hasta 3 profesionales con su
motivo. Si el orden dependiera de lo que paga cada profesional, sería publicidad con apariencia de consejo.
Decidimos que la Recomendación solo mida lo que el cliente necesita saber de cada perfil para ese problema: cómo lo
valoran otros clientes y cuántos trabajos de ese tipo ha cerrado con la app.

- **Puntuación** = valoración ajustada + 0,2 × min(experiencia en el problema, 3). La valoración ajustada es la
  media que tendría el perfil con 3 reseñas más de 4★, para que una sola reseña de 5★ no gane a un historial largo;
  sin reseñas vale 4,0. Desempate: puntuación a 2 decimales, distancia y `profile_id`.
- **No puntúan** el plan, «Destacado», el tiempo de respuesta, la disponibilidad ni la zona de trabajo. El plan y el
  destacado ni siquiera salen de la función; el tiempo de respuesta y la zona de trabajo se devuelven solo como datos
  del motivo.
- **La distancia solo limita y desempata**: compiten los 10 perfiles del oficio más cercanos a la casa, por distancia
  pura (sin adelantar a los destacados, a diferencia de la Búsqueda), tras la valoración mínima si el cliente la
  pide. Entre ellos, estar más cerca no suma puntos; solo decide un empate.
- **La puntuación se calcula en el servidor** con una función pura; Claude recibe los recomendados ya ordenados y
  solo puede citar sus datos.
- **Solo cuentan como experiencia en el problema las citas solicitadas con Avelino.** Únicamente esas llevan tipo de problema, y lo
  pone Avelino a partir de lo que el cliente describe, no el profesional: así nadie puede declararse experto en un
  tipo para subir en la Recomendación. Las citas manuales y las anteriores no tienen tipo y no se clasifican
  después, porque hacerlo a mano o con Claude sobre textos viejos daría una experiencia en el problema que no se puede comprobar.
  Además, solo cuentan las citas cerradas con el trabajo reconocido, las mismas que habilitan la reseña.

Compromisos aceptados: sin corte de distancia, en oficios con pocos perfiles puede salir primero alguien lejano; al
principio casi nadie tiene experiencia en el problema y el orden lo marca la valoración; en la demostración la experiencia en el problema va ligada
al plan (los planes de pago tienen más citas) y el tope de 3 citas lo limita.

## Considered Options

- Usar el orden de la Búsqueda (destacados de la zona primero y después por distancia): descartado; el primer
  puesto se compraría con la suscripción.
- Sumar puntos por cercanía o por tiempo de respuesta: descartado; la cercanía ya limita los candidatos y premiarla
  otra vez dejaría la valoración en segundo plano, y el tiempo de respuesta depende de cuánto use la app el
  profesional, no de cómo trabaja.
- Media simple de la valoración: descartada; un perfil con una sola reseña de 5★ adelantaría a otro con decenas de
  reseñas de 4,8★.
- Contar como experiencia en el problema todas las citas cerradas del oficio, o dejar que el profesional elija el tipo: descartado;
  la primera no distingue un cuadro eléctrico de una lámpara, y la segunda permitiría inflar la experiencia en el problema.
- Que Claude elija u ordene a los recomendados: descartado; el orden no se podría explicar ni probar.
