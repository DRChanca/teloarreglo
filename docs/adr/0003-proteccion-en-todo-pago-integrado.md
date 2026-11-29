# La Protección acompaña a todo pago integrado

Status: accepted (29-11-2026). Sustituye en parte la especificación §10 («No se añadirá inicialmente un recargo
al cliente» y «No se ofrece una garantía técnica universal ni cobertura económica del trabajo por parte de
Teloarreglo»). Origen: sesión de ideas de ingresos (`ideas/`), demo universitaria; el dinero sigue siendo simulado.

Hasta ahora Teloarreglo no cobraba nada por el pago integrado y no cubría nada que la retención del pago no
cubriera. Decidimos que todo pago integrado lleve la Protección: el cliente paga un 5 % del importe del trabajo
(mínimo 1,50 €, máximo 50 €), que queda para Teloarreglo en el fondo de Protección y nunca sale del importe del
profesional. Así pagar por la app tiene un motivo frente al pago directo, que sigue gratis y sin Protección.

- Cubre lo que la retención ya no puede cubrir: una reclamación de garantía en los 30 días siguientes al cierre,
  que resuelve el administrador con un importe entre 0 y el del trabajo, y la ausencia del profesional, que al
  decidirse «no realizada» devuelve la Protección y añade 10 € de compensación.
- Mientras el pago está retenido, las incidencias siguen resolviéndose con el dinero del trabajo, como hasta
  ahora; el fondo no paga en lugar de un profesional que trabajó mal.
- Los daños materiales no se simulan: se explican como cobertura de una aseguradora socia.
- Sube y baja con el precio: un aumento cobra el 5 % de la diferencia hasta el tope; una reducción devuelve la
  parte proporcional; cancelar antes de comenzar la devuelve entera.
- El fondo puede quedar en negativo; las garantías justas se pagan igualmente.
- Una reclamación de garantía no cambia reseñas ni penaliza automáticamente al profesional.

## Considered Options

- Casilla opcional al pagar: descartada; dos tipos de pago integrado complican incidencias y cuadro, y la frase
  «pagas por la app = estás protegido» se pierde.
- Cubrir solo lo retenido (ausencia y trabajo mal hecho antes de liberar): descartado; la retención ya lo hace,
  así que el cliente pagaría por nada, y pagar desde el fondo premiaría al profesional que trabaja mal.
- Venderlo como seguro: descartado para la app; distribuir seguros exige ser mediador registrado o colaborar con
  uno. Se nombra Protección y solo los daños materiales se atribuyen a una aseguradora socia.
