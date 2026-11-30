// Móvil de la columna derecha: muestra media/<archivo> con fundido, o un placeholder si falta.
import { crearPajaro, elSvg, estadoArranque, TRAZOS, COLOR, DURACION, SALIDA, PX_UNIDAD_1080 } from './pajaro.js';
const $ = (s) => document.querySelector(s);
const esVideo = (f) => /\.(mp4|webm|mov|m4v)$/i.test(f);

export function crearTelefono(manifest, ESCENAS, vuelo = null) {
  const capas = [$('#medioA'), $('#medioB')];
  const rot = $('#rotulo .r-texto'), puntos = $('#puntos'), movil = $('#movil'), reflejo = $('.reflejo');
  let activa = 0, turno = 0, rotuloActual = null, previo = null;
  // '@apagado' en media/manifest.json: el móvil con la pantalla negra. Al pasar de él al medio siguiente de la
  // misma escena, el pájaro carpintero de la app (vuelo.js) entra en el móvil y arranca la app.
  const apagado = () => { const d = document.createElement('div'); d.className = 'apagado'; return d; };
  // Arranque de la app, copiado de la de verdad (pajaro.js): fondo claro y tronco; al llegar el pájaro, su vuelo
  // con frenado, tres picotazos y la salida (el icono encoge al 60 % mientras entra la app).
  function arranque() {
    const d = document.createElement('div'); d.className = 'arranque';
    const svg = elSvg('svg', { viewBox: '0 0 1080 2400', preserveAspectRatio: 'xMidYMid slice' }, d);
    elSvg('rect', { width: 1080, height: 2400, fill: COLOR.fondo }, svg);
    const icono = elSvg('g', {}, svg);
    const base = `translate(540 1200) scale(${PX_UNIDAD_1080}) translate(-54 -54)`;
    icono.setAttribute('transform', base);
    elSvg('path', { d: TRAZOS.tronco, fill: COLOR.tronco }, icono);
    const vuela = elSvg('g', {}, icono), pajaro = crearPajaro(vuela);
    const poner = (e) => { vuela.setAttribute('transform', `translate(${e.tx.toFixed(3)} ${e.ty.toFixed(3)})`); pajaro.poner(e); };
    poner(estadoArranque(0));
    let raf = 0;
    const empezar = (alSalir) => {
      const t0 = performance.now(); let avisado = false;
      const paso = (ahora) => {
        if (!d.isConnected && ahora - t0 > 100) return;
        const ms = ahora - t0;
        poner(estadoArranque(Math.min(1, ms / DURACION)));
        if (ms >= DURACION) {
          const k = Math.min(1, (ms - DURACION) / SALIDA), c = k < 1 ? 1 - Math.pow(1 - k, 2.2) : 1; // PathInterpolator(.4,0,.2,1) aprox.
          icono.setAttribute('transform', `translate(540 1200) scale(${(PX_UNIDAD_1080 * (1 - 0.4 * c)).toFixed(4)}) translate(-54 -54)`);
          if (!avisado) { avisado = true; alSalir(); }
          if (k >= 1) return;
        }
        raf = requestAnimationFrame(paso);
      };
      raf = requestAnimationFrame(paso);
    };
    return { el: d, empezar };
  }
  function pantallaEnEscenario() {
    const r = $('#pantalla').getBoundingClientRect(), e = $('#escenario').getBoundingClientRect(), k = 1920 / e.width;
    return { cx: (r.left + r.width / 2 - e.left) * k, cy: (r.top + r.height / 2 - e.top) * k, ancho: r.width * k, alto: r.height * k };
  }

  const quienCaja = $('#quien'), quienTxt = $('#quien b'); let quienActual = null;
  const NOMBRES = { u: 'Usuario', p: 'Profesional' };
  // quién usa el móvil; en un vídeo con tramos, el último tramo cuyo segundo ya pasó
  function ponerQuien(q) {
    quienCaja.classList.toggle('oculto', !q);
    if (!q || q === quienActual) return;
    const primera = quienActual === null; quienActual = q;
    quienCaja.classList.toggle('p', q === 'p');
    if (primera) { quienTxt.textContent = NOMBRES[q]; return; }
    quienTxt.classList.add('cambia');
    setTimeout(() => { quienTxt.textContent = NOMBRES[quienActual]; quienTxt.classList.remove('cambia'); }, 250);
  }
  const tramo = (q, t) => Array.isArray(q) ? q.reduce((a, [s, w]) => (t >= s ? w : a), q[0][1]) : q;

  function hueco(esc, titulo, archivo) {
    const d = document.createElement('div'); d.className = 'hueco';
    d.innerHTML = `<i class="h-aro"></i><i class="h-aro"></i><i class="h-aro"></i>
      <div class="h-logo">teloarreglo</div><div class="h-linea"></div>
      <div class="h-titulo"></div><div class="h-esc"></div><div class="h-arch"></div>`;
    d.querySelector('.h-titulo').textContent = titulo;
    d.querySelector('.h-esc').textContent = 'En la app';
    d.querySelector('.h-arch').textContent = archivo ? `media/${archivo} (pendiente)` : `${esc.id} · sin medio`;
    return d;
  }

  // tarjeta HTML para s12: el modelo de ingresos con las cifras del caso del vídeo (no es una captura de la app)
  function tarjetaIngresos() {
    const d = document.createElement('div'); d.className = 'tn';
    d.innerHTML = `
      <div class="tn-k">Caso del vídeo · dinero simulado</div>
      <div class="tn-t">Modelo de ingresos</div>
      <section><h4>El trabajo</h4>
        <div class="tn-fila grande"><span>El profesional recibe</span><b>60,00 €</b></div>
        <div class="tn-barra"><i style="--w:100%"></i></div>
        <div class="tn-nota">Íntegros · 0 % de comisión sobre el trabajo</div></section>
      <section><h4>Protección cobrada · 5 %</h4>
        <div class="tn-fila"><span>Propuesta inicial · 45 €</span><b>2,25 €</b></div>
        <div class="tn-fila"><span>Cambio pactado · + 15 €</span><b>0,75 €</b></div>
        <div class="tn-fila total"><span>Sobre 60 € de trabajo</span><b>3,00 €</b></div>
        <div class="tn-barra oro"><i style="--w:5%"></i></div>
        <div class="tn-nota">La paga la clienta · va al fondo de Protección</div></section>
      <section><h4>Suscripciones</h4>
        <div class="tn-planes"><div><span>Pro</span><b>5 €</b><em>al mes</em></div><div class="pa"><span>Pro Asistente</span><b>15 €</b><em>al mes</em></div></div></section>
      <section class="tn-fondo"><h4>Fondo de Protección</h4>
        <div class="tn-fila"><span>Entra de esta cita</span><b>+ 3,00 €</b></div>
        <div class="tn-nota">Paga garantías de 30 días y compensaciones</div></section>
      <div class="tn-pie">Protección: 5 % de cada pago integrado<br>mínimo 1,50 € · máximo 50 €</div>`;
    return d;
  }

  function mostrar(i, m) {
    const esc = ESCENAS[i], lista = manifest[esc.id] || [], archivo = lista[m];
    const arrancar = vuelo && previo && previo.i === i && previo.m === m - 1 && previo.archivo === '@apagado' && archivo && archivo !== '@apagado';
    previo = { i, m, archivo };
    if (vuelo) vuelo.parar();
    const titulo = (esc.pantallas && esc.pantallas[m]) || esc.rotulo || esc.id;
    const q = esc.quien && esc.quien[Math.min(m, esc.quien.length - 1)];
    ponerQuien(q && !arrancar ? tramo(q, 0) : null);
    const mio = ++turno, destino = capas[1 - activa], previa = capas[activa];
    let entrar = (el) => {
      if (mio !== turno) return;
      if (el.tagName === 'VIDEO') { try { el.currentTime = 0; } catch (_) {} }
      destino.replaceChildren(el);
      if (el.tagName === 'VIDEO') el.play().catch(() => {});
      destino.classList.add('visible'); previa.classList.remove('visible'); activa = 1 - activa;
      setTimeout(() => { if (mio === turno) { previa.querySelectorAll('video').forEach((v) => v.pause()); previa.replaceChildren(); } }, 800);
    };
    if (arrancar) { // el medio real espera a que el pájaro entre en el móvil y termine el arranque
      const directo = entrar; let listo = null, llegado = false, a = null;
      entrar = (el) => { listo = el; if (llegado) directo(el); };
      vuelo.lanzar(pantallaEnEscenario(), {
        encender: () => { if (mio !== turno) return; a = arranque(); directo(a.el); },
        llegar: () => {
          if (mio !== turno || !a) return;
          ponerQuien(q ? tramo(q, 0) : null);
          a.empezar(() => { llegado = true; if (listo) directo(listo); });
        },
      });
    }
    if (archivo === '@apagado') entrar(apagado());
    else if (!archivo) entrar(esc.tarjeta === 'ingresos' ? tarjetaIngresos() : hueco(esc, titulo, null));
    else if (esVideo(archivo)) {
      const v = document.createElement('video');
      Object.assign(v, { muted: true, loop: false, autoplay: true, playsInline: true, preload: 'auto' });
      v.setAttribute('muted', ''); v.setAttribute('playsinline', '');
      v.addEventListener('loadeddata', () => entrar(v), { once: true });
      if (Array.isArray(q)) v.addEventListener('timeupdate', () => { if (mio === turno) ponerQuien(tramo(q, v.currentTime)); });
      v.addEventListener('error', () => entrar(hueco(esc, titulo, archivo)), { once: true });
      v.src = `media/${archivo}`;
    } else {
      const im = new Image();
      im.onload = () => entrar(im); im.onerror = () => entrar(hueco(esc, titulo, archivo));
      im.src = `media/${archivo}`;
    }
    // rótulo y puntos
    const rk = document.querySelector('#rotulo .r-kicker'); if (rk) rk.textContent = esc.rotuloKicker || 'En la app';
    const texto = (esc.rotulos && esc.rotulos[Math.min(m, esc.rotulos.length - 1)]) || esc.rotulo || '';
    if (rotuloActual !== texto) {
      rotuloActual = texto; rot.classList.add('cambia');
      setTimeout(() => { rot.textContent = rotuloActual; rot.classList.remove('cambia'); }, 320);
    }
    puntos.replaceChildren(...(lista.length > 1 ? lista.map((_, k) => { const p = document.createElement('i'); if (k === m) p.className = 'on'; return p; }) : []));
  }

  // leve inclinación con vida propia
  function animar(T) {
    const ry = -9 + Math.sin(T * 0.33) * 3.2, rx = 2.5 + Math.sin(T * 0.27 + 1) * 1.4, y = Math.sin(T * 0.5) * 5;
    movil.style.transform = `translateY(${y.toFixed(2)}px) rotateY(${ry.toFixed(2)}deg) rotateX(${rx.toFixed(2)}deg)`;
    reflejo.style.backgroundPosition = `${(50 + Math.sin(T * 0.33) * 40).toFixed(1)}% 0`;
  }
  return { mostrar, animar, cuantos: (i) => (manifest[ESCENAS[i].id] || []).length };
}
