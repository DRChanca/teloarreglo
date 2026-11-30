// Arranque: render, postprocesado, navegación entre escenas, textos, música y HUD.
import * as THREE from 'three';
import { EffectComposer } from 'three/addons/postprocessing/EffectComposer.js';
import { RenderPass } from 'three/addons/postprocessing/RenderPass.js';
import { ShaderPass } from 'three/addons/postprocessing/ShaderPass.js';
import { UnrealBloomPass } from 'three/addons/postprocessing/UnrealBloomPass.js';
import { OutputPass } from 'three/addons/postprocessing/OutputPass.js';
import { clamp, lerp, damp, neones } from './kit.js';
import { crearMundo } from './mundo.js';
import { crearEscenas } from './escenas.js';
import { crearTelefono } from './telefono.js';
import { crearVuelo } from './vuelo.js';
import { crearMusica } from './musica.js';
import { ESCENAS, FIN } from './datos.js';
// el 3D va un 15 % más rápido que el reloj real (cámara, animaciones, píldoras y portada a la vez)
const VELOCIDAD = 1.15;

const $ = (s) => document.querySelector(s);
const W = 1190, H = 1080;
const params = new URLSearchParams(location.search);
const eio5 = (t) => (t < 0.5 ? 16 * t * t * t * t * t : 1 - Math.pow(-2 * t + 2, 5) / 2);
const letras = (el, txt) => el.replaceChildren(...[...txt].map((c, i) => { const s = document.createElement('span'); s.textContent = c; s.style.setProperty('--i', i); return s; }));

// acabado final: desenfoque de transición, foco suave bajo el titular, viñeta y un grano muy fino
const Acabado = {
  uniforms: { tDiffuse: { value: null }, uBlur: { value: 0 }, uPx: { value: new THREE.Vector2(1 / W, 1 / H) }, uT: { value: 0 }, uFundido: { value: 1 } },
  vertexShader: 'varying vec2 vUv; void main(){ vUv = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }',
  fragmentShader: `uniform sampler2D tDiffuse; uniform float uBlur, uT, uFundido; uniform vec2 uPx; varying vec2 vUv;
    void main(){
      vec3 c = texture2D(tDiffuse, vUv).rgb;
      float r = uBlur * 7.0 + smoothstep(0.38, 0.04, vUv.y) * 2.6;
      if (r > 0.05) { float a = 0.0; for (int i = 1; i <= 10; i++) { a += 2.39996; float d = sqrt(float(i) / 10.0) * r; c += texture2D(tDiffuse, vUv + vec2(cos(a), sin(a)) * d * uPx).rgb; } c /= 11.0; }
      vec2 q = vUv - 0.5; c *= 1.0 - dot(q, q) * 0.6;
      float g = fract(sin(dot(vUv * (1.0 + fract(uT)), vec2(12.9898, 78.233))) * 43758.5453);
      c += (g - 0.5) * 0.02 * (0.25 + c);
      gl_FragColor = vec4(c * (1.0 - uFundido), 1.0);
    }`,
};

// ---------- escenario 16:9 fijo, escalado para encajar ----------
const escenario = $('#escenario');
let escala = 1;
function encajar() {
  escala = Math.min(innerWidth / 1920, innerHeight / 1080);
  escenario.style.transform = `scale(${escala}) translate(-50%, -50%)`;
}

async function iniciar() {
  encajar();
  // fuentes (para los rótulos en lienzo) y manifest; si fallan, se sigue con lo que haya
  const espera = (p, ms) => Promise.race([p, new Promise((r) => setTimeout(r, ms))]);
  await espera(Promise.all(['700 40px "Space Grotesk"', '600 40px "Space Grotesk"', '500 40px "Inter"', '600 40px "Inter"'].map((f) => document.fonts.load(f))).catch(() => {}), 3000);
  let manifest = {};
  try { const r = await fetch('media/manifest.json', { cache: 'no-store' }); if (r.ok) manifest = await r.json(); } catch { /* sin manifest: placeholders */ }

  const renderer = new THREE.WebGLRenderer({ canvas: $('#gl'), antialias: false, powerPreference: 'high-performance' });
  renderer.shadowMap.enabled = true; renderer.shadowMap.type = THREE.PCFSoftShadowMap;
  renderer.toneMapping = THREE.ACESFilmicToneMapping; renderer.toneMappingExposure = 1.12;
  const scene = new THREE.Scene();
  const cam = new THREE.PerspectiveCamera(40, W / H, 0.3, 2400);
  const objetivo = new THREE.Vector3();

  const rt = new THREE.WebGLRenderTarget(W, H, { type: THREE.HalfFloatType, samples: 4 });
  const composer = new EffectComposer(renderer, rt);
  composer.addPass(new RenderPass(scene, cam));
  composer.addPass(new UnrealBloomPass(new THREE.Vector2(W, H), 0.62, 0.7, 1.0));
  const acabado = new ShaderPass(Acabado); composer.addPass(acabado);
  composer.addPass(new OutputPass());
  function tamano() {
    encajar();
    const pr = clamp(escala * (devicePixelRatio || 1), 1, 2);
    renderer.setPixelRatio(pr); renderer.setSize(W, H, false);
    composer.setPixelRatio(pr); composer.setSize(W, H);
  }
  tamano(); addEventListener('resize', tamano);

  const mundo = crearMundo(scene);
  const E = crearEscenas(scene, mundo, cam);
  const telefono = crearTelefono(manifest, ESCENAS, crearVuelo(escenario));
  const musica = crearMusica();

  // ---------- estado ----------
  let actual = -1, medio = 0, T = 0, fin = false;
  const env = { amanecer: 0, lluvia: 1, niebla: 0.006, pared: 1, fuga: 1 };
  const trans = { k: 1, dur: 2.6, p: new THREE.Vector3(), o: new THREE.Vector3(), fov: 40, alza: 0, desp: 0, fuerza: 0 };
  let despActual = 0; // desplazamiento vertical del encuadre (px) para dejar sitio al titular
  const P = new THREE.Vector3(), O = new THREE.Vector3(), tmp = new THREE.Vector3();
  const valor = (x, t) => (typeof x === 'function' ? x(t) : x);

  const elTexto = $('#texto'), elPasos = $('#pasos'), elPortada = $('#portada'), panel = $('#panel'), hud = $('#hud'), elFin = $('#fin'), elProg = $('#progreso');
  elProg.replaceChildren(...E.map(() => document.createElement('i')));
  letras($('.f-logo'), 'teloarreglo'); $('.f-lema').textContent = FIN.lema; $('.f-pie').textContent = FIN.pie; $('.f-repo .r-url').textContent = FIN.repo;
  let pasos = [], tTexto = 0;
  function poner(i) {
    const d = ESCENAS[i];
    elPortada.classList.remove('visible');
    $('#marca').style.opacity = d.portada ? 0 : ''; $('.vineta').style.opacity = d.portada ? 0.3 : 1;
    if (d.portada) {
      $('.p-kicker').textContent = d.portada.kicker; $('.p-lema').textContent = d.portada.lema; letras($('.p-logo'), 'teloarreglo');
      elPortada.style.setProperty('--ret', `${(Math.max(0, (d.portada.retardo || 0) - E[i].t) / VELOCIDAD).toFixed(2)}s`);
      void elPortada.offsetWidth; elPortada.classList.add('visible');
    }
    elTexto.style.display = d.portada ? 'none' : '';
    const cr = $('#credito'); cr.textContent = d.credito || cr.textContent; cr.classList.toggle('visible', !!d.credito);
    $('#kicker').textContent = d.kicker || ''; $('#titulo').textContent = d.titulo || ''; $('#sub').textContent = d.sub || '';
    elPasos.replaceChildren(); pasos = [];
    (d.pasos || []).forEach((p, k) => {
      const el = document.createElement('span'); el.className = `paso ${p.cls || ''} ${p.t == null ? 'fijo' : ''}`; el.textContent = p.txt; el.style.setProperty('--i', k);
      elPasos.append(el); pasos.push({ el, t: p.t });
    });
    elTexto.classList.remove('entra', 'sale'); void elTexto.offsetWidth; elTexto.classList.add('entra');
    [...elProg.children].forEach((b, k) => { b.classList.toggle('on', k === i); b.classList.toggle('hecho', k < i); });
  }
  function textos(i, ya) {
    clearTimeout(tTexto);
    if (ya) return poner(i);
    elTexto.classList.add('sale'); elPortada.classList.remove('visible'); $('#credito').classList.remove('visible');
    tTexto = setTimeout(() => poner(i), 300);
  }
  function pintarPasos(t) {
    const d = ESCENAS[actual]; if (!pasos.length || pasos[0].t == null) return;
    const tt = d.ciclo ? t % d.ciclo : t; let ult = -1;
    pasos.forEach((p, i) => { if (tt >= p.t) ult = i; });
    pasos.forEach((p, i) => { p.el.classList.toggle('visto', i <= ult); p.el.classList.toggle('actual', i === ult); });
  }
  function ponerFin(v) { fin = v; elFin.classList.toggle('visible', v); musica.escena(v ? 13 : actual); }

  function ir(i, o = {}) {
    i = clamp(i, 0, E.length - 1);
    if (fin) ponerFin(false);
    if (i === actual && o.reinicia) { E[i].t = 0; medio = 0; textos(i, true); } // misma tecla: la escena vuelve a empezar
    else if (i !== actual) {
      actual = i; medio = o.medio || 0; E[i].t = o.t || 0;
      const d = E[i].cam(E[i].t);
      trans.p.copy(cam.position); trans.o.copy(objetivo); trans.fov = cam.fov; trans.desp = despActual;
      const dist = trans.p.distanceTo(tmp.set(...d.p));
      trans.dur = clamp(1.9 + dist * 0.022, 2.3, 4.4); trans.k = o.salto ? 1 : 0; trans.alza = Math.min(dist * 0.1, 9); trans.fuerza = clamp(dist / 22, 0.35, 1);
      if (o.salto) {
        E.forEach((e, j) => { e.v = j === i ? 1 : 0; });
        for (const k in env) env[k] = valor(E[i].env[k], E[i].t);
        env.charcoYa = env.fuga > 0.3 && i >= 1 ? 1 : 0;
      }
      textos(i, !!o.salto); musica.escena(i);
    }
    telefono.mostrar(actual, medio);
  }
  const siguiente = () => {
    if (fin) return;
    if (medio < telefono.cuantos(actual) - 1) { medio++; telefono.mostrar(actual, medio); } else if (actual < E.length - 1) ir(actual + 1); else ponerFin(true);
  };
  const anterior = () => {
    if (fin) return ponerFin(false);
    if (medio > 0) { medio--; telefono.mostrar(actual, medio); } else if (actual > 0) ir(actual - 1);
  };
  const otroMedio = (d) => { const n = telefono.cuantos(actual); if (n > 1 && !fin) { medio = clamp(medio + d, 0, n - 1); telefono.mostrar(actual, medio); } };

  // ---------- teclado ----------
  const saltos = { q: 10, w: 11, e: 12, r: 13 };
  addEventListener('keydown', (ev) => {
    if (ev.metaKey || ev.ctrlKey || ev.altKey) return;
    const k = ev.key.length === 1 ? ev.key.toLowerCase() : ev.key;
    if (k === 'ArrowRight' || k === ' ' || k === 'PageDown') { ev.preventDefault(); siguiente(); }
    else if (k === 'ArrowLeft' || k === 'PageUp') { ev.preventDefault(); anterior(); }
    else if (k === 'ArrowDown') { ev.preventDefault(); otroMedio(1); }
    else if (k === 'ArrowUp') { ev.preventDefault(); otroMedio(-1); }
    else if (/^[0-9]$/.test(k)) ir(Number(k), { reinicia: true });
    else if (k in saltos) ir(saltos[k], { reinicia: true });
    else if (k === 'f') { if (document.fullscreenElement) document.exitFullscreen(); else document.documentElement.requestFullscreen().catch(() => {}); }
    else if (k === 'h') document.body.classList.toggle('con-hud');
    else if (k === 'm') musica.alternar();
  });
  let tCursor; addEventListener('mousemove', () => { document.body.classList.remove('sin-cursor'); clearTimeout(tCursor); tCursor = setTimeout(() => document.body.classList.add('sin-cursor'), 1800); });
  if (params.get('hud')) document.body.classList.add('con-hud');

  // ---------- poses por defecto de los personajes ----------
  function reposo(i) {
    const c = mundo.cliente.userData;
    c.cuerpo.position.set(0, Math.sin(T * 1.6) * 0.008, 0); c.cuerpo.rotation.set(0, 0, 0); c.cabeza.rotation.set(0.12, Math.sin(T * 0.5) * 0.2, 0);
    c.bi.rotation.set(0, 0, -0.1); c.bd.rotation.set(-1.15, 0, -0.25);
    const f = mundo.fontanero.userData; f.cuerpo.rotation.set(0, 0, 0); f.cabeza.rotation.set(0.25, Math.sin(T * 0.4) * 0.15, 0); f.bd.rotation.set(-1.15, 0, -0.25);
    mundo.fontanero.visible = i <= 7; mundo.luzEscena.intensity = 0;
    const dentro = i === 9 || E[9].v > 0.03; mundo.fontCasa.visible = dentro; mundo.cajaHerr.visible = dentro;
    if (i < 8) mundo.ponerFurgo(0); else if (i > 8) mundo.ponerFurgo(1);
  }

  // ---------- bucle ----------
  const reloj = new THREE.Clock();
  let fps = 60, nHud = 0, tArranque = 0;
  function cuadro() {
    requestAnimationFrame(cuadro);
    const dtReal = reloj.getDelta(), dt = Math.min(dtReal, 0.05) * VELOCIDAD;
    T += dt; fps = lerp(fps, 1 / Math.max(dtReal, 1e-4), 0.05);
    const esc = E[actual]; esc.t += dt;

    // entorno hacia el de la escena
    const obj = esc.env;
    env.amanecer = damp(env.amanecer, valor(obj.amanecer, esc.t), 0.55, dt);
    env.lluvia = damp(env.lluvia, valor(obj.lluvia, esc.t), 0.9, dt);
    env.niebla = damp(env.niebla, valor(obj.niebla, esc.t), 0.8, dt);
    env.pared = damp(env.pared, valor(obj.pared, esc.t), 2.6, dt);
    env.fuga = valor(obj.fuga, esc.t);
    panel.classList.toggle('dia', env.amanecer > 0.5);

    // cámara: la mirada llega antes que el cuerpo, con arco, algo más de campo a mitad de vuelo
    // y un desenfoque que se cierra al llegar; después, una respiración suave
    const d = esc.cam(esc.t);
    P.set(...d.p); O.set(...d.o); let fov = d.fov, desp = esc.desp == null ? 170 : esc.desp, blur = 0;
    if (trans.k < 1) {
      trans.k = Math.min(1, trans.k + dt / trans.dur);
      const k = eio5(trans.k), ko = eio5(Math.min(1, trans.k * 1.22)), arco = Math.sin(Math.PI * k);
      P.lerpVectors(trans.p, P, k); O.lerpVectors(trans.o, O, ko); fov = lerp(trans.fov, fov, k) + arco * 5 * trans.fuerza; desp = lerp(trans.desp, desp, k);
      P.y += arco * trans.alza; blur = Math.pow(arco, 1.4) * 0.8 * trans.fuerza;
    }
    const a = P.distanceTo(O) * 0.006;
    P.x += Math.sin(T * 0.31) * a; P.y += Math.sin(T * 0.23 + 1) * a * 0.6; P.z += Math.cos(T * 0.27) * a;
    cam.position.copy(P); objetivo.copy(O); cam.lookAt(O);
    if (Math.abs(cam.fov - fov) > 1e-3 || Math.abs(despActual - desp) > 0.01) { cam.fov = fov; despActual = desp; cam.setViewOffset(W, H, 0, desp, W, H); }
    cam.updateMatrixWorld();
    tArranque += dt;
    const u = acabado.uniforms; u.uBlur.value = blur; u.uT.value = T; u.uFundido.value = 1 - clamp(tArranque / 1.8);

    reposo(actual);
    for (const m of neones) m.uniforms.uT.value = T;
    E.forEach((e, i) => {
      e.v = damp(e.v, i === actual ? 1 : 0, i === actual ? 3.2 : 5, dt);
      if (i !== actual) e.t += dt;
      const vis = e.v > 0.004; e.g.visible = vis;
      if (vis) e.upd(e.t, dt, e.v, i === actual);
    });
    mundo.actualizar(T, dt, env, cam, objetivo);
    env.charcoYa = null;

    composer.render();
    telefono.animar(T);
    pintarPasos(esc.t);
    if (++nHud % 10 === 0 && document.body.classList.contains('con-hud')) {
      const n = telefono.cuantos(actual);
      hud.textContent = `${esc.id} · medio ${n ? medio + 1 : 0}/${n} · ${esc.t.toFixed(0)} s · ${fps.toFixed(0)} fps${musica.activa ? ' · ♪' : ''}${fin ? ' · FIN' : ''}`;
    }
  }

  const s0 = Number(params.get('s')) || 0;
  cam.position.set(128, 172, 214);
  ir(s0, { salto: true, t: Number(params.get('t')) || 0, medio: Number(params.get('m')) || 0 });
  if (params.get('fin')) ponerFin(true);
  if (params.get('t') || params.get('s')) tArranque = 9;
  cuadro();
  $('#cargando').classList.add('fuera');
  window.__tla = { ir, E, env, mundo, musica, listo: true };
}

iniciar().catch((e) => { console.error(e); $('#cargando span').textContent = 'No se pudo iniciar el 3D'; });
