// El pájaro carpintero de la app cruza el escenario por la izquierda, aleteando con un vuelo ondulado, y entra en
// el móvil apagado por el borde izquierdo de su pantalla, justo donde empieza el vuelo del arranque de la app
// (pajaro.js). Durante la entrada, este pájaro (fuera de la pantalla) y el del arranque (dentro, recortado por la
// pantalla) siguen la misma trayectoria, así cruza el borde sin saltos. SVG sobre todo el escenario (1920×1080).
import { crearPajaro, elSvg, estadoArranque, DURACION } from './pajaro.js';

const W = 1920, H = 1080;
const VUELO = 2.5;     // segundos cruzando el escenario
const ENTRADA = 0.26;  // segundos en que los dos pájaros se solapan al cruzar el borde
const ENCENDER = 0.6;  // la pantalla se enciende (arranque) este tiempo antes de que llegue
const ANCLA = [52, 55]; // centro del pájaro en coordenadas del icono

const sst = (a, b, x) => { const t = Math.min(1, Math.max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t); };

// Catmull-Rom muestreada por longitud de arco
function curva(pts) {
  const P = [pts[0], ...pts, pts[pts.length - 1]], muestras = [];
  for (let i = 1; i < P.length - 2; i++) {
    const [p0, p1, p2, p3] = [P[i - 1], P[i], P[i + 1], P[i + 2]];
    for (let k = 0; k < 40; k++) {
      const t = k / 40, t2 = t * t, t3 = t2 * t;
      const f = (a, b, c, d) => 0.5 * (2 * b + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3);
      muestras.push([f(p0[0], p1[0], p2[0], p3[0]), f(p0[1], p1[1], p2[1], p3[1])]);
    }
  }
  muestras.push(pts[pts.length - 1]);
  const largo = [0];
  for (let i = 1; i < muestras.length; i++) largo.push(largo[i - 1] + Math.hypot(muestras[i][0] - muestras[i - 1][0], muestras[i][1] - muestras[i - 1][1]));
  const total = largo[largo.length - 1];
  return (s) => {
    const d = s * total; let i = 1; while (i < largo.length - 1 && largo[i] < d) i++;
    const t = (d - largo[i - 1]) / (largo[i] - largo[i - 1] || 1), a = muestras[i - 1], b = muestras[i];
    return [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
  };
}

export function crearVuelo(escenario) {
  const svg = elSvg('svg', { id: 'vuelo', viewBox: `0 0 ${W} ${H}`, width: W, height: H });
  escenario.appendChild(svg);
  const defs = elSvg('defs', {}, svg);
  const clip = elSvg('clipPath', { id: 'vuelo-clip' }, defs);
  const rect = elSvg('rect', { x: -400, y: 0, width: 400, height: H }, clip);
  const brillo = elSvg('filter', { id: 'vuelo-brillo', x: '-50%', y: '-50%', width: '200%', height: '200%' }, defs);
  elSvg('feDropShadow', { dx: 0, dy: 0, stdDeviation: 2.2, 'flood-color': '#ffffff', 'flood-opacity': 0.95 }, brillo);
  const capa = elSvg('g', { 'clip-path': 'url(#vuelo-clip)' }, svg);
  const mover = elSvg('g', { filter: 'url(#vuelo-brillo)' }, capa);
  const pajaro = crearPajaro(mover);

  let activo = false, raf = 0, t0 = 0, geo = null, camino = null, avisos = {}, hecho = {};

  // icono → escenario, con la geometría de la pantalla del móvil
  const aEscenario = (ix, iy) => [geo.cx + (ix - 54) * geo.u, geo.cy + (iy - 54) * geo.u];

  function cuadro(ahora) {
    if (!activo) return;
    raf = requestAnimationFrame(cuadro);
    const t = (ahora - t0) / 1000;
    let est;
    if (t < VUELO) {
      const k = t / VUELO;
      // avance que acelera hacia el final para llegar al móvil a la velocidad con que arranca el vuelo de la app
      const sk = 0.35 * k + 0.65 * Math.pow(k, 2.4);
      let [x, y] = camino(sk);
      y += Math.sin((t / 0.8) * Math.PI * 2) * 16 * (1 - sst(0.7, 1, k)); // vuelo ondulado de pájaro carpintero
      const s = geo.s0 + (geo.u - geo.s0) * sst(0.15, 1, k);
      est = { ala: 95 + 35 * Math.cos((t / 0.154) * Math.PI * 2), cabeza: -25 };
      mover.setAttribute('transform', `translate(${(x - ANCLA[0] * s).toFixed(2)} ${(y - ANCLA[1] * s).toFixed(2)}) scale(${s.toFixed(4)})`);
      if (k > 0.85) mover.removeAttribute('filter');
    } else {
      // misma trayectoria que el pájaro del arranque (ya empezado dentro del móvil), recortada al borde de la pantalla
      const f = Math.min(1, ((t - VUELO) * 1000) / DURACION);
      est = estadoArranque(f);
      const [ox, oy] = aEscenario(0, 0);
      mover.setAttribute('transform', `translate(${ox.toFixed(2)} ${oy.toFixed(2)}) scale(${geo.u.toFixed(4)}) translate(${est.tx.toFixed(3)} ${est.ty.toFixed(3)})`);
    }
    pajaro.poner(est);
    if (!hecho.encender && t >= VUELO - ENCENDER) { hecho.encender = true; avisos.encender && avisos.encender(); }
    if (!hecho.llegar && t >= VUELO) { hecho.llegar = true; avisos.llegar && avisos.llegar(); }
    if (t >= VUELO + ENTRADA) parar();
  }

  /**
   * pantalla: { cx, cy, ancho, alto } de la pantalla del móvil en px del escenario.
   * avisos: { encender() — mostrar el arranque quieto (tronco), llegar() — empezar el vuelo del arranque }.
   */
  function lanzar(pantalla, a) {
    parar();
    const u = 6.92 * Math.max(pantalla.ancho / 1080, pantalla.alto / 2400);
    geo = { cx: pantalla.cx, cy: pantalla.cy, u, s0: u * 2.1 };
    // fin del vuelo = donde empieza el pájaro del arranque (translate -90, -10)
    const [hx, hy] = aEscenario(ANCLA[0] - 90, ANCLA[1] - 10);
    camino = curva([[-200, 330], [260, 250], [640, 300], [960, 380], [hx - 260, hy - 50], [hx, hy]]);
    rect.setAttribute('width', String(pantalla.cx - pantalla.ancho / 2 + 400));
    mover.setAttribute('filter', 'url(#vuelo-brillo)');
    avisos = a || {}; hecho = {};
    activo = true; t0 = performance.now();
    svg.classList.add('activo');
    raf = requestAnimationFrame(cuadro);
  }

  function parar() {
    activo = false; cancelAnimationFrame(raf);
    svg.classList.remove('activo');
  }

  return { lanzar, parar, get activo() { return activo; } };
}
