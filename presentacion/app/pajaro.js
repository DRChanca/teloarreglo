// El pájaro carpintero de Teloarreglo, copiado de la app: los trazados de res/values/woodpecker.xml y la
// animación de avd_woodpecker (woodpecker_flight, woodpecker_wing y woodpecker_pecks, 1100 ms) con sus mismos
// fotogramas clave e interpoladores. Todo en coordenadas del icono (108×108, centro 54,54).
export const TRAZOS = {
  tronco: 'M60,18.504 A36,36 0 0,1 72,22.823 L72,85.177 A36,36 0 0,1 60,89.496 Z',
  cuerpo: 'M47,40 C53,40 59,46 59,56 L59,68 C57,72 53,72 51,70 C44,64 41,52 44,45 C45,42 46,41 47,40 Z M53,67 L59.5,84 L56.5,85 L49,70 Z M56,62 L61.5,61 L61.5,62.8 L56,64 Z M56,67 L61.5,66.5 L61.5,68.3 L56,69 Z',
  cabeza: 'M45,38 A7,7 0 1,0 59,38 A7,7 0 1,0 45,38 Z M53,36.6 A1.2,1.2 0 1,0 55.4,36.6 A1.2,1.2 0 1,0 53,36.6 Z',
  pico: 'M57,35.6 L62.5,38 L57,40.4 Z',
  cresta: 'M42.5,32 L46,34 C47,31.4 49.6,30.4 52.4,30.6 C54.4,30.8 55.8,31.6 56.6,32.4 C53,32.4 49.6,34.4 48.2,37.8 C47.2,37.2 46.2,36.2 45.6,35.2 Z',
  ala: 'M48,46 C45,52 46,60 51,66 C54,62 55,54 52,47 Z',
};
// colores del modo claro de la app (las capturas son en claro)
export const COLOR = { cuerpo: '#1C1B1F', cresta: '#C62828', tronco: '#8D6E63', fondo: '#F7F8F5' };
export const DURACION = 1100, SALIDA = 300;
// En la pantalla del móvil (1080 px de ancho) el tronco mide 83 px: 6,92 px por unidad del icono, centrado.
export const PX_UNIDAD_1080 = 6.92;

const NS = 'http://www.w3.org/2000/svg';
const el = (tag, attrs, padre) => { const e = document.createElementNS(NS, tag); for (const k in attrs) e.setAttribute(k, attrs[k]); if (padre) padre.appendChild(e); return e; };

/** El pájaro como grupo SVG; devuelve { g, ala, cabeza, poner(estado) }. */
export function crearPajaro(padre) {
  const g = el('g', {}, padre);
  el('path', { d: TRAZOS.cuerpo, fill: COLOR.cuerpo }, g);
  const ala = el('g', {}, g); el('path', { d: TRAZOS.ala, fill: COLOR.cuerpo }, ala);
  const cabeza = el('g', {}, g);
  el('path', { d: TRAZOS.cabeza, fill: COLOR.cuerpo, 'fill-rule': 'evenodd' }, cabeza);
  el('path', { d: TRAZOS.pico, fill: COLOR.cuerpo }, cabeza);
  el('path', { d: TRAZOS.cresta, fill: COLOR.cresta }, cabeza);
  const poner = ({ ala: a, cabeza: c }) => {
    ala.setAttribute('transform', `rotate(${a.toFixed(2)} 50 46.5)`);
    cabeza.setAttribute('transform', `rotate(${c.toFixed(2)} 50 45)`);
  };
  return { g, ala, cabeza, poner };
}
export { el as elSvg };

// interpoladores de Android
const lin = (t) => t, decCub = (t) => 1 - Math.pow(1 - t, 3), decQuad = (t) => 1 - (1 - t) * (1 - t), accQuad = (t) => t * t;
// [fracción, valor, interpolador del tramo que acaba en este fotograma]
const VUELO_X = [[0, -90], [0.41, 0, decCub], [0.42, -1.5], [0.465, 1, accQuad], [0.575, -1.5, decQuad], [0.62, 1, accQuad],
  [0.73, -1.5, decQuad], [0.775, 1, accQuad], [0.885, 0, decQuad], [1, 0]];
const VUELO_Y = [[0, -10], [0.41, 0, decQuad], [1, 0]];
const ALA = [[0, 130], [0.07, 60], [0.14, 130], [0.21, 60], [0.28, 130], [0.36, 80], [0.41, 0, decQuad], [1, 0]];
const PICOS = [[0, -25], [0.42, -35, decQuad], [0.465, 8, accQuad], [0.575, -35, decQuad], [0.62, 8, accQuad], [0.73, -35, decQuad],
  [0.775, 8, accQuad], [0.885, -25, decQuad], [1, -25]];
function valor(kf, f) {
  if (f <= kf[0][0]) return kf[0][1];
  for (let i = 1; i < kf.length; i++) {
    const [f1, v1, ip] = kf[i], [f0, v0] = kf[i - 1];
    if (f <= f1) { const t = (f - f0) / (f1 - f0); return v0 + (v1 - v0) * (ip || lin)(t); }
  }
  return kf[kf.length - 1][1];
}
/** Estado del pájaro del arranque en la fracción f (0..1) de los 1100 ms. */
export const estadoArranque = (f) => ({ tx: valor(VUELO_X, f), ty: valor(VUELO_Y, f), ala: valor(ALA, f), cabeza: valor(PICOS, f) });
