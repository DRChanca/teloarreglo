// Las 14 escenas: cámara, entorno y atrezo animado de cada una.
import * as THREE from 'three';
import { C, clamp, lerp, sst, eio, eout, eback, pop, rng, mat, luz, malla, caja, cil, lienzo, placa, rr, pildora, halo, texPunto, matNeon, tuboNeon, bocadilloAvelino, escudo, geoEstrella, moneda, F1, F2 } from './kit.js';
import { LUGAR, RUTA, altura } from './mundo.js';

const v3 = (x, y, z) => new THREE.Vector3(x, y, z);
const L3 = (a, b, k) => [lerp(a[0], b[0], k), lerp(a[1], b[1], k), lerp(a[2], b[2], k)];
const orb = (p, o, an) => { const dx = p[0] - o[0], dz = p[2] - o[2], c = Math.cos(an), s = Math.sin(an); return [o[0] + dx * c - dz * s, p[1], o[2] + dx * s + dz * c]; };
const op = (o, a) => { o.material.opacity = a; o.visible = a > 0.01; };
const bez = (a, b, c, k, out) => out.set(
  (1 - k) * (1 - k) * a.x + 2 * (1 - k) * k * b.x + k * k * c.x,
  (1 - k) * (1 - k) * a.y + 2 * (1 - k) * k * b.y + k * k * c.y,
  (1 - k) * (1 - k) * a.z + 2 * (1 - k) * k * b.z + k * k * c.z);

// tarjeta de lienzo con varias líneas de texto
function tarjeta(w, h, alto, pintar, o = {}) { return placa(lienzo(w, h, pintar), alto * (w / h), alto, o); }
function burbuja(lineas, o = {}) {
  const { fondo = '#F7F7F2', color = '#10231c', borde = null, guion = false, titulo = null, colorTitulo = C.oro, ancho = 760, tam = 40, alto = 1 } = o;
  const h = 44 + lineas.length * tam * 1.3 + (titulo ? tam * 1.1 : 0) + 16;
  const p = tarjeta(ancho, h, alto, (g, W, H) => {
    rr(g, 5, 5, W - 10, H - 10, 34); g.fillStyle = fondo; g.fill();
    if (borde) { g.lineWidth = 5; g.strokeStyle = borde; if (guion) g.setLineDash([16, 11]); g.stroke(); g.setLineDash([]); }
    let y = 30; g.textBaseline = 'top'; g.textAlign = 'left';
    if (titulo) { g.font = `700 ${tam * 0.72}px ${F1}`; g.fillStyle = colorTitulo; g.fillText(titulo, 36, y); y += tam * 1.1; }
    g.font = `500 ${tam}px ${F2}`; g.fillStyle = color;
    for (const l of lineas) { g.fillText(l, 36, y); y += tam * 1.3; }
  });
  p.userData.alto = alto;
  return p;
}
function anillo(r, color, k = 2, grosor = 0.12) {
  const m = new THREE.Mesh(new THREE.RingGeometry(r - grosor, r, 48), new THREE.MeshBasicMaterial({ color: new THREE.Color(color).multiplyScalar(k), transparent: true, side: THREE.DoubleSide, depthWrite: false, fog: false }));
  m.rotation.x = -Math.PI / 2; m.renderOrder = 4;
  return m;
}

export function crearEscenas(scene, mundo, cam) {
  const E = [];
  const ENV = { amanecer: 0, lluvia: 1, niebla: 0.006, pared: 1, fuga: 1 };
  const def = (id, o) => { const g = new THREE.Group(); g.visible = false; scene.add(g); const e = { id, g, t: 0, v: 0, upd: () => {}, ...o, env: { ...ENV, ...(o.env || {}) } }; E.push(e); return g; };
  const mira = (o) => o.quaternion.copy(cam.quaternion);
  const R = rng(77);

  // ================= s00 · título: la cámara cruza las nubes hacia el valle =================
  {
    const g = def('s00', {
      desp: 0, env: { niebla: 0.0052, lluvia: (t) => sst(6, 10, t) },
      cam: (t) => {
        // unos segundos sobre el mar de nubes, con la luna; después, picado hacia el valle
        const k = eout(clamp(Math.max(0, t - 2.6) / 25)) * 0.97 + 0.012 * Math.min(t, 2.6), o = L3([20, 152, -120], [2, 10.5, 2], eio(clamp((t - 1.2) / 11)));
        return { p: orb(L3([128, 172, 214], [25, 9, 49], k), o, -0.2 + t * 0.006), o, fov: lerp(46, 40, clamp(t / 12)) };
      },
    });
    const texNube = lienzo(256, 256, (c) => {
      const r0 = rng(9);
      for (let i = 0; i < 26; i++) {
        const x = 128 + (r0() - 0.5) * 116, y = 130 + (r0() - 0.5) * 60, r = 28 + r0() * 34, gr = c.createRadialGradient(x, y, 0, x, y, r);
        gr.addColorStop(0, 'rgba(255,255,255,.34)'); gr.addColorStop(1, 'rgba(255,255,255,0)'); c.fillStyle = gr; c.fillRect(0, 0, 256, 256);
      }
    });
    const nubes = [], Rn = rng(31), A = [128, 172, 214], B = [25, 9, 49];
    const nube = (x, y, z, s, op) => {
      const sp = new THREE.Sprite(new THREE.SpriteMaterial({ map: texNube, color: new THREE.Color(0.62 + Rn() * 0.2, 0.76 + Rn() * 0.16, 1.08), transparent: true, opacity: op, depthWrite: false, fog: false, rotation: (Rn() - 0.5) * 0.3 }));
      sp.position.set(x, y, z); sp.scale.set(s * (Rn() < 0.5 ? -1 : 1), s * (y < 114 ? 0.4 : 0.62), 1); sp.userData = { op, x, v: 0.6 + Rn() * 1.4 }; sp.renderOrder = 8; g.add(sp); nubes.push(sp);
    };
    for (let i = 0; i < 80; i++) { const an = Rn() * 6.28, r = 40 + Rn() * 420; nube(60 + Math.cos(an) * r, 90 + Rn() * 22, 40 + Math.sin(an) * r * 1.3, 120 + Rn() * 130, 0.55 + Rn() * 0.3); } // mar de nubes
    for (let i = 0; i < 16; i++) { const k = 0.2 + Rn() * 0.24, q = L3(A, B, k); nube(q[0] + (Rn() - 0.5) * 60, 115 + (q[1] - 115) * 0.9 + (Rn() - 0.5) * 12, q[2] + (Rn() - 0.5) * 60, 60 + Rn() * 70, 0.45 + Rn() * 0.3); } // las que se cruzan
    E.at(-1).upd = (t, dt, v) => {
      const f = (1 - sst(6.2, 10.5, t)) * v;
      for (const n of nubes) { n.visible = f > 0.01; n.material.opacity = n.userData.op * f; n.position.x = n.userData.x + t * n.userData.v; }
    };
  }

  // ================= s01 · el problema: el tubo gotea, hay un cubo debajo =================
  {
    const g = def('s01', {
      env: { pared: 0, niebla: 0.006 },
      cam: (t) => {
        // empieza en primer plano del cubo y se abre hasta ver a Marta en la cocina
        const k = eio(clamp((t - 3.5) / 7));
        return { p: L3([1.35, 0.8, 0.9], [1.9 + Math.sin(t * 0.17) * 0.8, 1.9 + Math.sin(t * 0.11) * 0.1, 11.2 - sst(10, 45, t) * 1.4], k), o: L3([0.2, 0.62, -1.9], [0.5, 1.5, -1.2], k), fov: 30 };
      },
    });
    const ex = pildora('?', { tam: 110, fondo: '#E9B949', color: '#2b1c00', padX: 46, padY: 14, alto: 0.56, peso: 700 }); g.add(ex);
    const plic = pildora('plic', { tam: 60, fondo: null, color: '#d9f2ff', alto: 0.075, padX: 6, padY: 0, peso: 500 }); g.add(plic);
    const wasap = burbuja(['«Llama al cuñado de Pili,', 'que ye muy apañáu»'], { alto: 0.6, ancho: 600, titulo: 'GRUPO DE LA FAMILIA', fondo: '#e7f6df', color: '#173f31', colorTitulo: '#3f8f5a' }); wasap.material.depthTest = false; g.add(wasap);
    E.at(-1).upd = (t, dt, v) => {
      const c = mundo.cliente, u = c.userData;
      ex.position.set(c.position.x + 0.05, 2.6 + Math.abs(Math.sin(t * 2.2)) * 0.08, c.position.z); mira(ex);
      ex.scale.setScalar(v * pop(t, 9.5, 0.7) * (1 + Math.sin(t * 4) * 0.04));
      const q = (t * 1.1) % 1; plic.position.set(0.47 + q * 0.04, 0.5 + q * 0.12, -1.8); mira(plic); plic.material.opacity = Math.sin(q * Math.PI) * v * (1 - sst(4, 8, t)); plic.scale.setScalar(1);
      wasap.position.set(0.25, 2.35 + Math.sin(t * 1.1) * 0.03, 0.4); mira(wasap); wasap.scale.setScalar(pop(t, 19, 0.7) * v);
      // nervios contenidos: mira al cubo y al móvil
      u.cuerpo.rotation.z = Math.sin(t * 1.7) * 0.04;
      u.cabeza.rotation.y = Math.sin(t * 0.9) * 0.45 - 0.2; u.cabeza.rotation.x = 0.2 + Math.sin(t * 1.9) * 0.07;
      u.bi.rotation.z = -2.5 + Math.sin(t * 3) * 0.05; u.bi.rotation.x = -0.3; // mano a la cabeza
    };
  }

  // ================= s02 · el dolor =================
  {
    const g = def('s02', {
      env: { niebla: 0.0058 },
      cam: (t) => { const o = [2.2, 7.0, 0]; return { p: orb([13.5, 6.2, 26], o, Math.sin(t * 0.07) * 0.16), o, fov: 42 }; },
    });
    const qs = [['¿Qué oficio necesito?', -4.6, 10.3, 2.5], ['¿Me fío?', 4.8, 12.2, 1], ['¿Cuánto cuesta?', 6.4, 8.9, 3.5], ['¿Cuándo viene?', -1.6, 12.8, 0]].map(([txt, x, y, z], i) => {
      const p = pildora(txt, { alto: 1.25, tam: 60, color: '#123d2e' }); p.position.set(x, y, z); p.userData = { x, y, z, i }; g.add(p); return p;
    });
    const texQ = pildora('?', { tam: 90, fondo: null, color: '#E9B949', alto: 1, padX: 10, padY: 0 }).material.map;
    const sig = Array.from({ length: 12 }, (_, i) => { const p = placa(texQ, 0.55, 0.8); p.userData = { f: R(), x: (R() - 0.5) * 9, z: (R() - 0.5) * 4, s: 0.6 + R() * 0.9 }; g.add(p); return p; });
    const arco = tuboNeon(new THREE.QuadraticBezierCurve3(v3(0.5, 8.2, 1), v3(16, 17, 14), v3(34, 5, 26)), { radio: 0.09, a: '#7dffb8', b: C.oroClaro, vel: 0.45, largo: 0.35, base: 0.25, pico: 3, rep: 2 }); g.add(arco);
    E.at(-1).upd = (t, dt, v) => {
      qs.forEach((p) => { const d = p.userData, k = pop(t, 1.2 + d.i * 1.6, 0.8); p.scale.setScalar(k * v); p.position.set(d.x + Math.sin(t * 0.5 + d.i * 2) * 0.35, d.y + Math.sin(t * 0.8 + d.i) * 0.3, d.z); mira(p); p.rotateZ(Math.sin(t * 0.6 + d.i * 1.3) * 0.05); });
      sig.forEach((p) => { const d = p.userData, k = (t * 0.09 * (0.6 + d.f) + d.f) % 1; p.position.set(d.x + Math.sin(k * 6 + d.f * 9) * 0.6, 7.5 + k * 8, d.z); p.scale.setScalar(d.s); mira(p); p.material.opacity = Math.sin(k * Math.PI) * 0.75 * v; });
      arco.material.uniforms.uOp.value = sst(12, 15, t) * v;
    };
  }

  // ================= s03 · Avelino =================
  {
    const g = def('s03', {
      env: { pared: 0 },
      cam: (t) => ({ p: [1.3 + Math.sin(t * 0.15) * 0.5, 1.85 + Math.sin(t * 0.21) * 0.06, 9.6], o: [0.2, 1.75, 0], fov: 30 }),
    });
    const B = v3(-0.95, 2.12, 1.0), S = v3(1.25, 1.42, 0.3);
    const boc = bocadilloAvelino(1.55, 1.02); g.add(boc);
    const hal = halo(C.magenta, 5.4, 0.6, 0.3); hal.rotation.x = 0; g.add(hal);
    const txt = burbuja(['El tubo de debajo del fregadero', 'gotea mucho. Te mando una foto.'], { alto: 0.42, ancho: 720 }); g.add(txt);
    const foto = tarjeta(300, 340, 0.62, (c, W, H) => {
      rr(c, 4, 4, W - 8, H - 8, 16); c.fillStyle = '#fff'; c.fill();
      c.fillStyle = '#26332f'; c.fillRect(22, 22, W - 44, H - 100);
      c.strokeStyle = '#d58a55'; c.lineWidth = 26; c.lineCap = 'round'; c.beginPath(); c.moveTo(150, 22); c.lineTo(150, 150); c.lineTo(256, 150); c.stroke();
      c.fillStyle = '#6cc7f5'; for (const [x, y, r] of [[120, 190, 12], [160, 215, 9], [100, 232, 8], [180, 180, 7], [140, 246, 6]]) { c.beginPath(); c.arc(x, y, r, 0, 7); c.fill(); }
      c.fillStyle = '#5a6763'; c.font = `500 30px ${F2}`; c.textAlign = 'center'; c.fillText('foto.jpg', W / 2, H - 34);
    }); g.add(foto);
    const pregs = ['Parece el sifón del fregadero', 'Gotea por la unión', 'Con el cubo vas bien'].map((q, i) => {
      const p = pildora(q, { alto: 0.27, tam: 50, fondo: 'rgba(10,18,30,.9)', color: '#eafcff', borde: i === 2 ? '#7dffb8' : i === 1 ? C.magenta : C.cian }); p.userData.i = i; g.add(p); return p;
    });
    const tmp = v3(), ctrl = v3();
    const vuela = (o, k, lado) => {
      if (k <= 0 || k >= 1) { o.visible = false; return; }
      o.visible = true; const e = eio(k); ctrl.set((S.x + B.x) / 2 + lado * 0.5, 2.75, 0.9);
      bez(S, ctrl, B, e, o.position); o.scale.setScalar(lerp(0.25, 1, Math.sin(Math.min(k * 1.6, 1) * Math.PI / 2)) * (1 - sst(0.8, 1, k) * 0.85)); mira(o); o.rotateZ((1 - e) * 0.3 * lado); o.material.opacity = sst(0, 0.12, k) * (1 - sst(0.9, 1, k));
    };
    E.at(-1).upd = (t, dt, v) => {
      const P = 12, tt = t % P;
      const pulso = Math.exp(-Math.pow((tt - 3.0) * 2.2, 2)) + Math.exp(-Math.pow((tt - 4.6) * 2.2, 2));
      boc.position.set(B.x, B.y + Math.sin(t * 1.1) * 0.05, B.z); mira(boc); boc.rotateZ(Math.sin(t * 0.7) * 0.03);
      boc.scale.setScalar(pop(t, 0.3, 0.9) * v * 1.2 * (1 + pulso * 0.1));
      boc.userData.borde.material.uniforms.uPico.value = 3.2 + pulso * 3;
      hal.position.copy(boc.position); hal.position.z -= 0.25; mira(hal); hal.material.opacity = (0.2 + pulso * 0.25 + Math.sin(t * 2) * 0.03) * v;
      vuela(txt, (tt - 0.8) / 2.3, 1); vuela(foto, (tt - 2.4) / 2.3, -1);
      pregs.forEach((p) => { const i = p.userData.i, k = pop(tt, 5.6 + i * 1.2, 0.6) * (1 - sst(10.8, 11.6, tt)); p.scale.setScalar(k * v); p.position.set(B.x + 1.2 + p.userData.ancho / 2 + i * 0.1, B.y + 0.6 - i * 0.34 + Math.sin(t * 1.4 + i) * 0.015, B.z + 0.1); mira(p); });
      const u = mundo.cliente.userData; u.cabeza.rotation.x = -0.25; u.cabeza.rotation.y = 0.5 + Math.sin(t * 0.6) * 0.1; u.bd.rotation.x = -1.35 + Math.sin(t * 2) * 0.03;
    };
  }

  // ================= s04 · seguridad + recomendación =================
  const PROS = [
    { n: 'Agua Clara Gijón', o: 'Fontanería', v: '4,7', r: 6, m: 'A 24,5 km', d: 'No suele trabajar en Oviedo', ini: 'AC', col: '#3b7ea1' },
    { n: 'Fontanería Nalón', o: 'Fontanería', v: '5,0', r: 2, m: 'A menos de 1 km', d: 'Responde al instante', ini: 'FN', col: '#1F5C46', elegido: true },
    { n: 'Grifería del Avilés', o: 'Fontanería', v: '3,5', r: 2, m: 'A 21,5 km', d: 'Valoración 3,5', ini: 'GA', col: '#8A5A00' },
  ];
  {
    const g = def('s04', {
      env: { niebla: 0.0055, lluvia: 0.7 },
      cam: (t) => { const o = [39.5, 11, 22]; return { p: orb([38, 13, 60], o, Math.sin(t * 0.06) * 0.1), o, fov: 40 }; },
    });
    // «la recomendación no se compra»: ni el plan ni el «Destacado» puntúan
    const esc = tarjeta(640, 330, 2.15, (c, W, H) => {
      rr(c, 6, 6, W - 12, H - 12, 40); c.fillStyle = 'rgba(40,28,4,.93)'; c.fill(); c.lineWidth = 6; c.strokeStyle = '#E9B949'; c.stroke();
      c.textAlign = 'center'; c.textBaseline = 'middle';
      [['Plan', 170], ['Destacado', 430]].forEach(([tx, x]) => {
        const w = tx.length > 5 ? 290 : 190; rr(c, x - w / 2, 48, w, 88, 44); c.fillStyle = 'rgba(233,185,73,.18)'; c.fill(); c.lineWidth = 4; c.strokeStyle = '#E9B949'; c.stroke();
        c.fillStyle = '#ffe9b5'; c.font = `600 50px ${F1}`; c.fillText(tx, x, 95);
        c.strokeStyle = '#ff6b5e'; c.lineWidth = 9; c.lineCap = 'round'; c.beginPath(); c.moveTo(x - w / 2 + 14, 120); c.lineTo(x + w / 2 - 14, 68); c.stroke();
      });
      c.fillStyle = '#F7F7F2'; c.font = `700 56px ${F1}`; c.fillText('no puntúan', W / 2, 200);
      c.fillStyle = 'rgba(255,233,181,.85)'; c.font = `500 34px ${F2}`; c.fillText('La recomendación no se compra', W / 2, 266);
    }); esc.material.depthTest = false; esc.position.set(33.4, 14.75, 40); g.add(esc);
    const hE = halo(C.oroClaro, 9, 0.8, 0.3); hE.rotation.x = 0; g.add(hE);
    const cartas = PROS.map((p, i) => {
      const P = LUGAR.pros[i], grupo = new THREE.Group(); grupo.position.set(P.x - (i === 2 ? 1.2 : 0), 0, P.z); g.add(grupo);
      const c = tarjeta(560, 720, 6.4, (k, W, H) => {
        rr(k, 6, 6, W - 12, H - 12, 44); const gr = k.createLinearGradient(0, 0, 0, H); gr.addColorStop(0, 'rgba(8,32,40,.93)'); gr.addColorStop(1, 'rgba(6,20,28,.93)'); k.fillStyle = gr; k.fill();
        k.lineWidth = p.elegido ? 10 : 6; k.strokeStyle = p.elegido ? '#F2C14E' : '#5fefff'; k.stroke();
        k.fillStyle = 'rgba(95,239,255,.06)'; for (let y = 20; y < H; y += 12) k.fillRect(12, y, W - 24, 3);
        k.beginPath(); k.arc(W / 2, 150, 86, 0, 7); k.fillStyle = p.col; k.fill(); k.lineWidth = 6; k.strokeStyle = '#F7F7F2'; k.stroke();
        k.fillStyle = '#F7F7F2'; k.textAlign = 'center'; k.textBaseline = 'middle'; k.font = `700 72px ${F1}`; k.fillText(p.ini, W / 2, 156);
        k.font = `700 ${p.n.length > 17 ? 47 : 52}px ${F1}`; k.fillText(p.n, W / 2, 300);
        if (p.elegido) { rr(k, W / 2 - 100, 22, 200, 46, 23); k.fillStyle = '#F2C14E'; k.fill(); k.fillStyle = '#2b1c00'; k.font = `700 28px ${F1}`; k.fillText('ELEGIDO', W / 2, 47); k.fillStyle = '#F7F7F2'; }
        k.font = `500 34px ${F2}`; k.fillStyle = 'rgba(247,247,242,.72)'; k.fillText(p.o, W / 2, 356);
        k.font = `700 50px ${F1}`; k.fillStyle = '#F2C14E'; k.fillText(`★ ${p.v}`, W / 2 - 60, 440); k.font = `500 34px ${F2}`; k.fillStyle = 'rgba(247,247,242,.72)'; k.fillText(`(${p.r})`, W / 2 + 86, 442);
        rr(k, 44, 510, W - 88, 160, 30); k.fillStyle = 'rgba(95,239,255,.14)'; k.fill(); k.lineWidth = 3; k.strokeStyle = 'rgba(95,239,255,.6)'; k.stroke();
        k.font = `700 30px ${F1}`; k.fillStyle = '#7ff3ff'; k.fillText(p.m.toUpperCase(), W / 2, 556);
        k.font = `600 ${p.d.length > 22 ? 32 : 38}px ${F2}`; k.fillStyle = '#F7F7F2'; k.fillText(p.d, W / 2, 618);
      });
      grupo.add(c);
      const rayo = new THREE.Mesh(new THREE.CylinderGeometry(0.05, 0.5, 1, 8, 1, true), new THREE.MeshBasicMaterial({ color: new THREE.Color(C.cian).multiplyScalar(1.4), transparent: true, opacity: 0.35, depthWrite: false, blending: THREE.AdditiveBlending, side: THREE.DoubleSide, fog: false })); grupo.add(rayo);
      const a1 = anillo(1.6, C.cian, 2.4, 0.14), a2 = anillo(1.6, C.cian, 2, 0.08); a1.position.y = a2.position.y = 0.15; grupo.add(a1, a2);
      return { grupo, c, rayo, a1, a2, y: [10.9, 10.4, 12.0][i] };
    });
    E.at(-1).upd = (t, dt, v) => {
      esc.scale.setScalar(pop(t, 8.5, 0.9) * v * (1 + Math.sin(t * 2.2) * 0.015)); mira(esc); esc.rotateZ(Math.sin(t * 0.8) * 0.02); esc.position.y = 14.75 + Math.sin(t * 1.2) * 0.07;
      hE.position.copy(esc.position); hE.position.z -= 1; mira(hE); hE.material.opacity = 0.22 * v * (1 + Math.sin(t * 3) * 0.2);
      const destacado = 1; // el elegido late siempre
      cartas.forEach((k, i) => {
        const s = pop(t, 1.2 + i * 1.0, 1.0) * v, y = lerp(1, k.y, clamp(s)) + Math.sin(t * 0.9 + i * 2) * 0.18;
        const hi = t > 9 && destacado === i ? 1 + Math.sin(clamp(((t - 9) % 4) / 1.2) * Math.PI) * 0.09 : 1;
        k.c.position.y = y; k.c.scale.setScalar(Math.max(0.001, s) * hi); k.c.quaternion.copy(cam.quaternion); k.c.material.opacity = clamp(s) * (0.93 + Math.sin(t * 17 + i) * 0.03);
        const h = Math.max(0.01, y - 3.3 * s); k.rayo.scale.set(1, h, 1); k.rayo.position.y = h / 2; k.rayo.material.opacity = 0.3 * clamp(s);
        const q = (t * 0.6 + i * 0.3) % 1; k.a1.scale.setScalar(clamp(s)); k.a1.material.opacity = clamp(s); k.a2.scale.setScalar(clamp(s) * (1 + q * 1.8)); k.a2.material.opacity = (1 - q) * clamp(s);
      });
    };
  }

  // ================= s05 · solicitud de cita =================
  {
    const g = def('s05', {
      env: { niebla: 0.0055, lluvia: 0.6 },
      cam: (t) => { const o = [32.9, 6.5, 22]; return { p: orb([30, 9, 58], o, Math.sin(t * 0.06) * 0.05), o, fov: 44 }; },
    });
    const cal = new THREE.Group(); cal.position.set(27.5, 8.5, 43.2); g.add(cal);
    const W0 = 4.6, H0 = 4.9;
    cal.add(tarjeta(700, 746, H0, (c, W, H) => {
      rr(c, 6, 6, W - 12, H - 12, 40); c.fillStyle = '#F7F7F2'; c.fill();
      c.save(); rr(c, 6, 6, W - 12, H - 12, 40); c.clip(); c.fillStyle = '#1F5C46'; c.fillRect(0, 0, W, 132); c.restore();
      c.fillStyle = '#F7F7F2'; c.font = `700 60px ${F1}`; c.textAlign = 'left'; c.textBaseline = 'middle'; c.fillText('Diciembre', 44, 72);
      c.font = `500 38px ${F2}`; c.textAlign = 'right'; c.fillStyle = 'rgba(247,247,242,.75)'; c.fillText('2026', W - 44, 74);
      c.textAlign = 'center'; c.font = `600 30px ${F2}`; c.fillStyle = '#8A5A00';
      'LMXJVSD'.split('').forEach((d, i) => c.fillText(d, 80 + i * 90, 178));
      c.font = `600 40px ${F1}`;
      for (let d = 1; d <= 31; d++) { const k = d, col = k % 7, fil = Math.floor(k / 7); c.fillStyle = col >= 5 ? 'rgba(31,92,70,.45)' : '#173f31'; c.fillText(String(d), 80 + col * 90, 252 + fil * 82); }
      c.fillStyle = 'rgba(31,92,70,.1)'; c.fillRect(44, 660, W - 88, 2);
      c.font = `500 30px ${F2}`; c.fillStyle = '#5a6763'; c.fillText('Tú eliges día y franja · tú envías', W / 2, 700);
    }, { transparent: true }));
    const celda = (d) => { const col = d % 7, fil = Math.floor(d / 7); return [(-350 + 80 + col * 90) * (W0 / 700), (373 - 252 - fil * 82) * (H0 / 746)]; };
    const sel = tarjeta(120, 120, 0.56, (c) => { c.beginPath(); c.arc(60, 60, 50, 0, 7); c.lineWidth = 9; c.strokeStyle = '#E9B949'; c.stroke(); c.fillStyle = 'rgba(233,185,73,.22)'; c.fill(); }, { color: new THREE.Color(1.6, 1.6, 1.6) }); sel.position.z = 0.03; cal.add(sel);
    const franjas = ['Mañana · 9–14', 'Tarde · 15–20'].map((f, i) => {
      const a = pildora(f, { alto: 0.62, tam: 54, fondo: '#1F5C46', color: '#F7F7F2' }), b = pildora(f, { alto: 0.62, tam: 54, fondo: 'rgba(10,21,18,.82)', color: 'rgba(247,247,242,.75)', borde: 'rgba(247,247,242,.35)' });
      for (const p of [a, b]) { p.position.set(-1.3 + i * 2.55, -H0 / 2 - 0.58, 0.02); cal.add(p); }
      return { a, b };
    });
    const dias = [9, 3, 1];
    const flujos = [LUGAR.pros[1]].map((P, i) => {
      const A = v3(cal.position.x + 2.2, cal.position.y + 0.6 - i * 0.5, cal.position.z - 0.2), Bf = v3(P.x, 6.4, P.z);
      const curva = new THREE.QuadraticBezierCurve3(A, v3((A.x + Bf.x) / 2, 13.5 + i * 1.2, (A.z + Bf.z) / 2), Bf);
      const tubo = tuboNeon(curva, { radio: 0.07, a: C.cian, b: '#7dffb8', vel: 0.55, largo: 0.3, base: 0.18, pico: 3.4 }); g.add(tubo);
      const sobre = tarjeta(160, 110, 0.85, (c, W, H) => { rr(c, 4, 4, W - 8, H - 8, 14); c.fillStyle = '#F7F7F2'; c.fill(); c.strokeStyle = '#1F5C46'; c.lineWidth = 7; c.stroke(); c.beginPath(); c.moveTo(10, 12); c.lineTo(W / 2, H * 0.6); c.lineTo(W - 10, 12); c.stroke(); }); g.add(sobre);
      const pin = anillo(1.5, '#7dffb8', 2.2, 0.14); pin.position.set(P.x, 0.16, P.z); g.add(pin);
      const marca = pildora('Enviada a Fontanería Nalón ✓', { alto: 1.3, tam: 50, fondo: 'rgba(8,32,24,.92)', color: '#aaffd2', borde: '#7dffb8' }); marca.position.copy(Bf).y += 1.3; g.add(marca);
      return { curva, tubo, sobre, pin, marca };
    });
    const tmp = v3();
    E.at(-1).upd = (t, dt, v) => {
      const P = 14, tt = t % P;
      cal.scale.setScalar(pop(t, 0.3, 0.9) * v); mira(cal); cal.rotateY(0.1 + Math.sin(t * 0.5) * 0.05); cal.position.y = 8.5 + Math.sin(t * 0.8) * 0.1;
      // el selector salta por los días y se queda en el 3
      const paso = Math.min(2, Math.floor(tt / 1.3)), d0 = celda(dias[Math.max(0, paso - 1)]), d1 = celda(dias[paso]), kk = eio(clamp((tt - paso * 1.3) / 0.5));
      sel.position.x = lerp(d0[0], d1[0], kk); sel.position.y = lerp(d0[1], d1[1], kk); sel.scale.setScalar(1 + Math.sin(t * 4) * 0.06);
      const man = tt > 4.2;
      franjas.forEach((f, i) => { const on = man ? i === 1 : Math.floor(tt / 1.05) % 2 === i; f.a.visible = on; f.b.visible = !on; });
      flujos.forEach((f, i) => {
        const k = clamp((tt - 5.6 - i * 0.7) / 2.4), fin = 1 - sst(13, 13.9, tt);
        f.tubo.material.uniforms.uOp.value = sst(0, 0.2, k) * v * fin;
        if (k > 0 && k < 1) { f.sobre.visible = true; f.curva.getPoint(eio(k), tmp); f.sobre.position.copy(tmp); mira(f.sobre); f.sobre.scale.setScalar(v * (0.8 + Math.sin(k * Math.PI) * 0.5)); } else f.sobre.visible = false;
        const lleg = pop(tt, 5.6 + i * 0.7 + 2.3, 0.6) * fin; f.marca.scale.setScalar(lleg * v); mira(f.marca);
        const q = (t * 0.7 + i * 0.3) % 1; f.pin.scale.setScalar(0.6 + q * (k >= 1 ? 1.6 : 0.4)); f.pin.material.opacity = (1 - q) * v;
      });
    };
  }

  // ================= s06 · el profesional =================
  {
    const g = def('s06', {
      env: { niebla: 0.0055, lluvia: 0.5 },
      cam: (t) => { const o = [37.2, 4.1, 30]; return { p: orb([27.5, 3, 44.5], o, Math.sin(t * 0.08) * 0.09), o, fov: 40 }; },
    });
    const X0 = 39.4, Z0 = 30.8;
    const b1 = burbuja(['El tubo de debajo del fregadero', 'gotea mucho. Te mando una foto.'], { alto: 1.22, ancho: 700, titulo: 'CLIENTA', colorTitulo: '#5a6763' });
    const b2 = burbuja(['«Cambio las juntas y pruebo que', 'no gotea. Puedo pasar hoy mismo.»'], { alto: 1.22, ancho: 700, titulo: '✦ BORRADOR DEL ASISTENTE', fondo: 'rgba(40,28,4,.93)', color: '#ffe9b5', borde: '#E9B949', guion: true, colorTitulo: '#E9B949' });
    const b3 = burbuja(['Cambio las juntas y pruebo que', 'no gotea. Puedo pasar hoy mismo.'], { alto: 1.12, ancho: 700, fondo: '#1F5C46', color: '#F7F7F2' });
    const prop = tarjeta(700, 300, 1.95, (c, W, H) => {
      rr(c, 6, 6, W - 12, H - 12, 36); c.fillStyle = '#F7F7F2'; c.fill(); c.lineWidth = 6; c.strokeStyle = '#8A5A00'; c.stroke();
      c.fillStyle = '#8A5A00'; c.font = `700 30px ${F1}`; c.textBaseline = 'middle'; c.fillText('PROPUESTA', 40, 58);
      c.fillStyle = '#173f31'; c.font = `600 40px ${F2}`; c.fillText('Cambio de las juntas del tubo', 40, 122);
      c.font = `500 34px ${F2}`; c.fillStyle = '#5a6763'; c.fillText('Hoy, 19:30 · 60 min', 40, 180);
      c.fillStyle = '#1F5C46'; c.font = `700 92px ${F1}`; c.textAlign = 'right'; c.fillText('45 €', W - 44, 226);
    });
    const bs = [[b1, 35.3, 6.45, 28.57], [b2, 35.6, 4.95, 28.77], [b3, 39.8, 7.1, 31.7], [prop, 39.7, 5.3, 31.6]].map(([b, x, y, z], i) => { b.position.set(x, y, z); b.material.depthTest = false; g.add(b); return { b, y, i }; });
    const camp = pildora('Nueva solicitud', { tam: 50, fondo: '#E9B949', color: '#2b1c00', alto: 0.42, peso: 700 }); g.add(camp);
    const ondas = [0, 1].map(() => { const a = anillo(0.5, C.oroClaro, 2.5, 0.04); a.rotation.x = 0; g.add(a); return a; });
    const chispa = pildora('✦', { tam: 90, fondo: null, color: '#ffd76a', alto: 0.6, padX: 6, padY: 0 }); chispa.material.color.setScalar(2.2); g.add(chispa);
    E.at(-1).upd = (t, dt, v) => {
      const P = 20, tt = t % P, f = mundo.fontanero, fin = 1 - sst(18.6, 19.6, tt);
      const tiempos = [1.2, 5.2, 9.4, 12.6];
      bs.forEach(({ b, y, i }) => {
        let k = pop(tt, tiempos[i], 0.6) * fin;
        if (i === 1) k *= 1 - sst(9.2, 9.8, tt) * 0.0; // el borrador queda visible encima del mensaje enviado
        b.scale.setScalar(k * v); b.position.y = y + Math.sin(t * 0.9 + i) * 0.04; mira(b);
      });
      const nt = clamp(tt / 3.4); camp.position.set(f.position.x + 0.5, 2.55 + Math.abs(Math.sin(tt * 9)) * 0.12 * (1 - nt), f.position.z + 0.3); mira(camp); camp.rotateZ(Math.sin(tt * 22) * 0.25 * (1 - nt)); camp.scale.setScalar(pop(tt, 0.2, 0.5) * (1 - sst(3.6, 4.2, tt)) * v);
      ondas.forEach((a, i) => { const q = (tt * 1.1 + i * 0.5) % 1; a.position.copy(camp.position); mira(a); a.scale.setScalar(0.5 + q * 2.2); a.material.opacity = (1 - q) * (1 - sst(3, 4, tt)) * v; });
      chispa.position.set(33.7, 5.7 + Math.sin(t * 3) * 0.08, 27.2); mira(chispa); chispa.rotateZ(t * 1.5); chispa.scale.setScalar(pop(tt, 4.9, 0.5) * fin * v * (1 + Math.sin(t * 6) * 0.15));
      const u = f.userData; u.cabeza.rotation.x = 0.3 + Math.sin(t * 0.8) * 0.05; u.bd.rotation.x = -1.2 + Math.sin(t * 5) * 0.04 * (tt > 9 && tt < 12 ? 1 : 0.2); u.cuerpo.rotation.z = Math.sin(t * 0.7) * 0.03;
    };
  }

  // ================= s07 · pago integrado + Protección =================
  {
    const g = def('s07', {
      env: { niebla: 0.0055, lluvia: 0.45 },
      cam: (t) => { const o = [15.8, 4.2, 10]; return { p: orb([20.8, 2.6, 26.5], o, Math.sin(t * 0.09) * 0.13), o, fov: 38 }; },
    });
    const caf = new THREE.Group(); caf.position.set(14.6, 0.75, 10); caf.rotation.y = 0.3; caf.scale.setScalar(1.2); g.add(caf);
    cil(3.6, 4.0, 0.8, 8, mat('#77766d'), 14.6, 0.4, 10, g);
    const mMetal = new THREE.MeshStandardMaterial({ color: '#1b4a3a', roughness: 0.38, metalness: 0.75, flatShading: true }), mOro = new THREE.MeshStandardMaterial({ color: '#d9a441', roughness: 0.25, metalness: 0.9, flatShading: true, emissive: '#7a4c00', emissiveIntensity: 0.6 });
    cil(3.1, 3.4, 0.3, 8, mat('#8b8a80'), 0, 0.15, 0, caf);
    caja(3, 3, 2.4, mMetal, 0, 1.95, 0, caf);
    for (const x of [-1.2, 1.2]) for (const z of [-0.9, 0.9]) caja(0.4, 0.3, 0.4, mat('#111'), x, 0.42, z, caf);
    caja(2.5, 2.5, 0.16, new THREE.MeshStandardMaterial({ color: '#23604b', roughness: 0.32, metalness: 0.75, flatShading: true }), 0, 1.95, 1.22, caf);
    for (const [w, h, x, y] of [[2.7, 0.08, 0, 3.22], [2.7, 0.08, 0, 0.68], [0.08, 2.6, -1.33, 1.95], [0.08, 2.6, 1.33, 1.95]]) caja(w, h, 0.2, mOro, x, y, 1.22, caf);
    const rueda = new THREE.Group(); rueda.position.set(0.25, 1.85, 1.38); caf.add(rueda);
    malla(new THREE.TorusGeometry(0.55, 0.07, 6, 18), mOro, 0, 0, 0, rueda); for (let i = 0; i < 3; i++) { const r = caja(1.1, 0.07, 0.07, mOro, 0, 0, 0, rueda); r.rotation.z = (i * Math.PI) / 3; } cil(0.14, 0.14, 0.16, 10, mOro, 0, 0, 0.04, rueda).rotation.x = Math.PI / 2;
    for (const y of [1.2, 2.7]) cil(0.09, 0.09, 0.4, 8, mOro, -1.2, y, 1.32, caf);
    const led = malla(new THREE.SphereGeometry(0.07, 8, 6), luz('#7dffb8', 3), -0.75, 2.75, 1.32, caf, false);
    const logo = tarjeta(420, 90, 0.36, (c, W, H) => { c.fillStyle = '#F7F7F2'; c.font = `700 64px ${F1}`; c.textAlign = 'center'; c.textBaseline = 'middle'; c.fillText('teloarreglo', W / 2, H / 2 + 4); }, { fog: true }); logo.position.set(0.2, 2.82, 1.33); caf.add(logo);
    caja(1.3, 0.05, 0.3, mat('#060a08'), 0, 3.46, 0, caf, false);
    const brillo = halo('#ffd76a', 3.2, 1.6, 0.5); brillo.position.set(0, 3.5, 0); caf.add(brillo);
    const aro = tuboNeon(new THREE.CatmullRomCurve3(Array.from({ length: 24 }, (_, i) => v3(Math.cos((i / 24) * 6.283) * 3.9, 0.4, Math.sin((i / 24) * 6.283) * 3.9)), true), { radio: 0.05, cerrado: true, a: '#7dffb8', b: C.oroClaro, rep: 3, vel: 0.2, largo: 0.5, base: 0.3, pico: 2.4 }); caf.add(aro);
    const mons = Array.from({ length: 5 }, () => { const m = moneda(0.34); caf.add(m); return m; });
    const esc = escudo(C.verde, [{ t: '5 %', tam: 150 }, { t: 'Protección', tam: 58, peso: 600 }], { tam: 120 }); g.add(esc);
    const rot = pildora('Retenido hasta que el trabajo esté hecho', { alto: 0.82, tam: 50, fondo: 'rgba(8,32,24,.92)', color: '#F7F7F2', borde: '#E9B949' }); g.add(rot);
    const A = v3(-6.5, 1.0, 1.5), Bc = v3(-2.6, 6.6, 0.6), Cc = v3(0, 3.5, 0);
    E.at(-1).upd = (t, dt, v) => {
      mundo.luzEscena.position.set(19, 6.5, 17); mundo.luzEscena.intensity = Math.max(mundo.luzEscena.intensity, 70 * v);
      rueda.rotation.z = Math.sin(t * 0.8) * 1.4; led.material.color.setRGB(0.5, 1, 0.72).multiplyScalar(2 + Math.sin(t * 5) * 1.4);
      let golpe = 0;
      mons.forEach((m, i) => {
        const k = (t * 0.28 + i / mons.length) % 1; bez(A, Bc, Cc, k, m.position); m.rotation.set(t * 3 + i, t * 2.2 + i * 2, 0.4);
        m.scale.setScalar(v * sst(0, 0.1, k) * (1 - sst(0.94, 1, k))); golpe = Math.max(golpe, Math.exp(-Math.pow((k - 0.98) * 26, 2)) + Math.exp(-Math.pow(k * 26, 2)));
      });
      brillo.material.opacity = (0.28 + golpe * 0.6) * v; brillo.scale.setScalar(1 + golpe * 0.6);
      esc.position.set(19.6, 4.9 + Math.sin(t * 1.1) * 0.16, 11.6); mira(esc); esc.rotateY(Math.sin(t * 0.7) * 0.35); esc.scale.setScalar(pop(t, 1.6, 0.9) * v * 1.02);
      rot.position.set(16.6, 7.0 + Math.sin(t * 0.9) * 0.05, 10.4); mira(rot); rot.scale.setScalar(pop(t, 3.2, 0.8) * v);
      aro.material.uniforms.uOp.value = v;
    };
  }

  // ================= s08 · ventana de llegada / mapa =================
  {
    const g = def('s08', {
      env: { niebla: 0.0032, lluvia: 0.35 },
      cam: (t) => { const o = [18.5, 0, 13]; return { p: orb([-27, 62, 85], o, Math.sin(t * 0.05) * 0.05), o, fov: 30 }; },
      period: 28,
    });
    const linea = tuboNeon(RUTA, { radio: 0.2, seg: 200, a: C.cian, b: '#7dffb8', vel: 0.25, largo: 0.4, base: 0.3, pico: 2.4, rep: 5 }); linea.position.y = 0.3; linea.scale.y = 0.3; g.add(linea);
    const RADIO = 6;
    const disco = new THREE.Mesh(new THREE.CircleGeometry(RADIO, 48), new THREE.MeshBasicMaterial({ color: new THREE.Color(C.cian).multiplyScalar(1.1), transparent: true, opacity: 0.2, depthWrite: false, fog: false })); disco.rotation.x = -Math.PI / 2; disco.renderOrder = 3; g.add(disco);
    const borde = anillo(RADIO, C.cian, 2.6, 0.22); g.add(borde);
    const punto = new THREE.Group(); g.add(punto);
    malla(new THREE.SphereGeometry(0.95, 16, 12), luz('#7dffb8', 2.4), 0, 1.5, 0, punto, false); malla(new THREE.ConeGeometry(0.72, 1.9, 14), luz('#7dffb8', 2.4), 0, 0.1, 0, punto, false).rotation.x = Math.PI; malla(new THREE.SphereGeometry(0.36, 10, 8), luz('#0c3b2a', 1), 0, 1.6, 0.72, punto, false);
    const pAn = anillo(1.4, '#7dffb8', 2.4, 0.16); punto.add(pAn);
    const casaAn = anillo(2.2, C.oroClaro, 2.6, 0.2); casaAn.position.set(0, 0.4, 7.5); g.add(casaAn);
    const pulsos = [0, 1, 2].map(() => { const a = anillo(2, C.oroClaro, 2.6, 0.14); a.position.set(0, 0.5, 7.5); g.add(a); return a; });
    const eCasa = pildora('Tu casa', { alto: 2.7, tam: 52, fondo: 'rgba(247,247,242,.95)', color: '#173f31' }); eCasa.position.set(-1.5, 11.5, -1); g.add(eCasa);
    const eAprox = pildora('Zona aproximada · 500 m', { alto: 2.7, tam: 50, fondo: 'rgba(6,26,34,.92)', color: '#bdf6ff', borde: C.cian });
    const eExac = pildora('Posición exacta', { alto: 2.7, tam: 50, fondo: 'rgba(8,32,24,.92)', color: '#aaffd2', borde: '#7dffb8' });
    const eCerca = pildora('Tu profesional está cerca', { alto: 3.8, tam: 56, fondo: '#E9B949', color: '#2b1c00', peso: 700 });
    g.add(eAprox, eExac, eCerca);
    const p = v3(), q = v3();
    E.at(-1).upd = (t, dt, v, act) => {
      const tt = t % 28, u = eio(clamp(tt / 20)) * 0.97 + clamp((tt - 20) / 3) * 0.03;
      if (act) mundo.ponerFurgo(u);
      p.copy(mundo.furgo.position);
      const exacto = sst(0.5, 0.56, u), cerca = sst(0.955, 0.975, u);
      // el círculo no se centra en la furgoneta: es aproximado
      const of = RADIO * 0.45; q.set(p.x + Math.sin(tt * 0.35 + 1) * of, 0.5, p.z + Math.cos(tt * 0.27) * of);
      disco.position.copy(q); borde.position.copy(q); const s = (1 - exacto) * (1 + Math.sin(t * 2) * 0.03);
      disco.scale.setScalar(Math.max(0.001, s)); borde.scale.setScalar(Math.max(0.001, s)); disco.material.opacity = 0.2 * (1 - exacto) * v; borde.material.opacity = (1 - exacto) * v;
      punto.position.set(p.x, 3.4, p.z); punto.scale.setScalar(exacto * v * (1 + Math.sin(t * 5) * 0.08)); const k = (t * 0.9) % 1; pAn.position.y = -2.6; pAn.scale.setScalar(1 + k * 2); pAn.material.opacity = (1 - k) * v;
      eAprox.position.set(q.x + 0.54 * (RADIO + 1.5), 7, q.z - 0.84 * (RADIO + 1.5)); mira(eAprox); eAprox.scale.setScalar((1 - exacto) * v * pop(tt, 0.4, 0.6));
      eExac.position.set(p.x + 2.6, 9, p.z - 4); mira(eExac); eExac.scale.setScalar(exacto * (1 - cerca) * v);
      eCerca.position.set(7, 12 + Math.sin(t * 2) * 0.2, -1); mira(eCerca); eCerca.scale.setScalar(pop(tt, 0, 0.01) * cerca * v * (1 + Math.sin(t * 5) * 0.03));
      mira(eCasa); eCasa.scale.setScalar(v * (1 - cerca));
      casaAn.material.opacity = v; casaAn.scale.setScalar(1 + Math.sin(t * 3) * 0.06);
      pulsos.forEach((a, i) => { const z = (t * 0.55 + i / 3) % 1; a.scale.setScalar(1 + z * 6.5); a.material.opacity = (1 - z) * cerca * v; });
      linea.material.uniforms.uOp.value = v * 0.9;
    };
  }

  // ================= s09 · el trabajo: tubo agrietado, cambio pactado, deja de gotear =================
  {
    const g = def('s09', {
      env: { pared: 0, fuga: (t) => (t < 12.4 ? 1 : 0), amanecer: (t) => sst(15, 36, t), lluvia: (t) => 1 - sst(12, 26, t), niebla: (t) => lerp(0.006, 0.003, sst(15, 36, t)) },
      cam: (t) => ({ p: [2.2 + Math.sin(t * 0.16) * 0.7, 1.9, 10.8 - sst(0, 30, t) * 1.0], o: [0.6, 1.5, -1.0], fov: 30 }),
    });
    const cambio = burbuja(['Cambio del tubo entero · 90 min', '«Estaba agrietado»'], { alto: 0.62, ancho: 700, titulo: 'CAMBIO PROPUESTO · 45 € → 60 €', borde: '#8A5A00', colorTitulo: '#8A5A00' }); cambio.material.depthTest = false; g.add(cambio);
    const acepta = pildora('Aceptado · + 15 € + 0,75 €', { alto: 0.3, tam: 50, fondo: '#1F5C46', color: '#F7F7F2', borde: '#7dffb8' }); g.add(acepta);
    const ok = pildora('✓  Ya no gotea', { alto: 0.42, tam: 56, fondo: '#1F5C46', color: '#F7F7F2', borde: '#7dffb8' }); g.add(ok);
    E.at(-1).upd = (t, dt, v) => {
      const f = mundo.fontCasa, u = f.userData, hecho = sst(12.4, 13.8, t);
      // el fontanero trabaja agachado y, con el tubo cambiado, se incorpora
      f.scale.y = lerp(0.72, 1, hecho); u.cuerpo.rotation.x = lerp(0.45, 0, hecho); u.cabeza.rotation.x = lerp(0.3, -0.1, hecho);
      f.rotation.y = lerp(Math.PI + 0.45, 0.5, eio(sst(13.8, 15.8, t)));
      u.bd.rotation.x = lerp(-1.2 + Math.sin(t * 7) * 0.35, -2.7 + Math.sin(t * 4) * 0.1, sst(14.8, 15.8, t)); u.bd.rotation.z = -0.2; u.bi.rotation.x = lerp(-0.9, 0, hecho);
      const c = mundo.cliente.userData, alegria = sst(12.8, 14.3, t), toca = Math.exp(-Math.pow((t - 8.6) * 1.6, 2));
      c.cuerpo.position.y = alegria * Math.abs(Math.sin(t * 4.2)) * 0.1; c.cabeza.rotation.y = lerp(Math.sin(t * 1.3) * 0.4, -0.35, alegria); c.cabeza.rotation.x = lerp(0.2 + toca * 0.15, -0.15, alegria);
      c.bi.rotation.z = lerp(-0.1, -2.35 + Math.sin(t * 6) * 0.15, alegria); c.bd.rotation.x = lerp(-1.15 - toca * 0.35, -2.9 + Math.sin(t * 6 + 1) * 0.12, alegria); c.bd.rotation.z = lerp(-0.25, 0.75, alegria);
      const fuera = 1 - sst(13.2, 14, t);
      cambio.position.set(-1.7, 2.3 + Math.sin(t * 1.1) * 0.03, -0.4); mira(cambio); cambio.scale.setScalar(pop(t, 4, 0.7) * fuera * v);
      acepta.position.set(2.0, 2.68 + Math.sin(t * 1.3) * 0.03, 0.3); mira(acepta); acepta.scale.setScalar(pop(t, 8.4, 0.7) * fuera * v);
      ok.position.set(-1.0, 1.95 + Math.sin(t * 1.5) * 0.04, -1.5); mira(ok); ok.scale.setScalar(pop(t, 12.8, 0.7) * v);
    };
  }

  // ================= s10 · reseña y garantía =================
  {
    const g = def('s10', {
      env: { amanecer: 1, lluvia: 0, niebla: 0.0026, fuga: 0 },
      cam: (t) => { const o = [-1.6, 6.8, 1]; return { p: orb([-9, 3, 30], o, Math.sin(t * 0.07) * 0.14), o, fov: 42 }; },
    });
    const ge = geoEstrella(0.95, 0.42, 0.3);
    const est = Array.from({ length: 5 }, (_, i) => {
      const m = new THREE.MeshStandardMaterial({ color: '#e39a12', roughness: 0.35, metalness: 0.4, flatShading: true, emissive: '#ff8a00', emissiveIntensity: 0, fog: false });
      const s = new THREE.Mesh(ge, m); s.castShadow = true; const an = lerp(2.5, 0.64, i / 4); s.userData = { x: Math.cos(an) * 6.6 - 0.6, y: 9.6 + Math.sin(an) * 2.6, i }; g.add(s);
      const h = halo('#ffc04a', 4.6, 1.2, 0); h.rotation.x = 0; g.add(h); s.userData.h = h;
      return s;
    });
    const esc = escudo(C.verde, [{ t: '30', tam: 190 }, { t: 'días', tam: 70, peso: 600 }, { t: 'de garantía', tam: 46, peso: 600 }], { tam: 110 }); g.add(esc);
    const mons = Array.from({ length: 4 }, () => { const m = moneda(0.42); m.material = m.material.clone(); m.material.fog = false; g.add(m); return m; });
    const pago = pildora('60,00 € íntegros para el profesional', { alto: 0.8, tam: 50, fondo: '#E9B949', color: '#2b1c00', peso: 700 }); g.add(pago);
    const mA = v3(-4, 11.5, 6), mB = v3(2.4, 10.5, 8), mC = v3(-2.4, 3.4, 12);
    E.at(-1).upd = (t, dt, v) => {
      const tt = t < 5 ? 0 : (t - 5) % 14;
      mons.forEach((m, i) => { const k = (t * 0.3 + i / 4) % 1; bez(mA, mB, mC, k, m.position); m.rotation.set(t * 3 + i, t * 2 + i, 0.4); m.scale.setScalar(v * sst(0.6, 1.4, t) * sst(0, 0.1, k) * (1 - sst(0.92, 1, k))); });
      pago.position.set(-2.4, 2.6 + Math.sin(t * 1.2) * 0.06, 12); mira(pago); pago.scale.setScalar(pop(t, 1.2, 0.8) * v);
      est.forEach((s) => {
        const d = s.userData, k = pop(tt, 1 + d.i * 0.85, 0.7) * (1 - sst(13, 13.8, tt)), on = clamp((tt - 1 - d.i * 0.85) / 0.5);
        s.position.set(d.x, lerp(4.5, d.y, clamp(k)) + Math.sin(t * 1.2 + d.i) * 0.14, 4.4); s.scale.setScalar(Math.max(0.001, k) * v);
        mira(s); s.rotateY(Math.sin(t * 0.9 + d.i * 0.7) * 0.5 + (1 - on) * 6); s.material.emissiveIntensity = on * (1.15 + Math.sin(t * 3 + d.i) * 0.3);
        d.h.position.copy(s.position); d.h.position.z -= 0.4; mira(d.h); d.h.material.opacity = on * 0.4 * v * clamp(k);
      });
      esc.position.set(-7.4, 4.7 + Math.sin(t * 1.1) * 0.15, 9.5); mira(esc); esc.rotateY(Math.sin(t * 0.8) * 0.3); esc.scale.setScalar(pop(t, 3.4, 0.9) * v * 1.25);
    };
  }

  // ================= s11 · planes =================
  {
    const g = def('s11', {
      env: { amanecer: 1, lluvia: 0, niebla: 0.0026, fuga: 0 },
      cam: (t) => { const o = [-16, 4.6, 20]; return { p: orb([-16, 2.6, 44], o, Math.sin(t * 0.08) * 0.16), o, fov: 40 }; },
    });
    const planes = [
      { n: 'Gratis', p: '0 €', s: 'Para empezar', x: -20.3, h: 1.3, c: '#d9d5c7', tx: '#173f31' },
      { n: 'Pro', p: '5 €/mes', s: 'Destacado · Estadísticas', x: -16, h: 2.2, c: '#E9B949', tx: '#2b1c00' },
      { n: 'Pro Asistente', p: '15 €/mes', s: 'Asistente · Analíticas del negocio', x: -11.7, h: 3.1, c: '#1F5C46', tx: '#F7F7F2' },
    ];
    const cosas = planes.map((pl, i) => {
      const q = new THREE.Group(); q.position.set(pl.x, 0, 20); g.add(q);
      cil(1.7, 1.9, 0.3, 8, mat('#b9b6a8'), 0, 0.15, 0, q);
      cil(1.45, 1.55, pl.h, 8, mat('#efece2', { roughness: 0.6 }), 0, 0.3 + pl.h / 2, 0, q);
      cil(1.62, 1.62, 0.22, 8, new THREE.MeshStandardMaterial({ color: pl.c, roughness: 0.35, metalness: 0.5, flatShading: true, emissive: pl.c, emissiveIntensity: 0.25 }), 0, 0.3 + pl.h + 0.11, 0, q);
      const pla = tarjeta(520, 250, 1.75, (c, W, H) => {
        rr(c, 5, 5, W - 10, H - 10, 34); c.fillStyle = pl.c; c.fill();
        c.fillStyle = pl.tx; c.textAlign = 'center'; c.textBaseline = 'middle'; c.font = `600 ${pl.n.length > 8 ? 52 : 58}px ${F1}`; c.fillText(pl.n, W / 2, 78);
        c.font = `700 84px ${F1}`; c.fillText(pl.p, W / 2, 170);
      }, { fog: true }); q.add(pla); pla.position.set(0, 0.3 + pl.h + 1.0, 1.75);
      const sub = pildora(pl.s, { alto: 0.72, tam: 44, fondo: 'rgba(10,21,18,.82)', color: '#F7F7F2' }); q.add(sub);
      return { q, pla, sub, pl, i };
    });
    // Gratis: tarjeta de perfil
    const perfil = tarjeta(300, 380, 1.5, (c, W, H) => {
      rr(c, 5, 5, W - 10, H - 10, 26); c.fillStyle = '#F7F7F2'; c.fill(); c.lineWidth = 5; c.strokeStyle = 'rgba(31,92,70,.4)'; c.stroke();
      c.beginPath(); c.arc(W / 2, 108, 60, 0, 7); c.fillStyle = '#1F5C46'; c.fill();
      c.fillStyle = 'rgba(31,92,70,.75)'; rr(c, 60, 200, 180, 22, 11); c.fill(); c.fillStyle = 'rgba(31,92,70,.3)'; rr(c, 44, 246, 212, 16, 8); c.fill(); rr(c, 74, 282, 152, 16, 8); c.fill();
      c.fillStyle = '#E9B949'; c.font = '40px sans-serif'; c.textAlign = 'center'; c.fillText('★★★★★', W / 2, 348);
    }, { fog: true }); cosas[0].q.add(perfil);
    // Pro: estrella de «Destacado» + barras de Estadísticas
    const estr = new THREE.Mesh(geoEstrella(0.62, 0.28, 0.22), new THREE.MeshStandardMaterial({ color: '#f2c14e', roughness: 0.3, metalness: 0.7, flatShading: true, emissive: '#ff9d1a', emissiveIntensity: 1.1 })); estr.castShadow = true; cosas[1].q.add(estr);
    const barras = (q, n, color, x0, y0, z0) => Array.from({ length: n }, (_, i) => { const b = caja(0.26, 1, 0.26, new THREE.MeshStandardMaterial({ color, roughness: 0.4, metalness: 0.3, flatShading: true, emissive: color, emissiveIntensity: 0.5 }), x0 + i * 0.4, y0, z0, q); b.userData = { y0, a: 0.5 + ((i * 37) % 10) / 10 + i * 0.22 }; return b; });
    const b1 = barras(cosas[1].q, 5, '#E9B949', -0.8, 0.3 + 2.2 + 0.22, -0.3);
    const b2 = barras(cosas[2].q, 5, '#3f9d7c', -0.8, 0.3 + 3.1 + 0.22, -0.3);
    const pts = [[-1.0, 0.5], [-0.5, 0.9], [0, 0.75], [0.5, 1.5], [1.05, 2.15]].map(([x, y]) => v3(x, 0.3 + 3.1 + 0.3 + y, 0.25));
    const curva = new THREE.CatmullRomCurve3(pts, false, 'catmullrom', 0.2);
    const lin = tuboNeon(curva, { radio: 0.045, seg: 60, a: C.cian, b: C.magenta, vel: 0.4, largo: 0.6, base: 0.7, pico: 2.4 }); cosas[2].q.add(lin);
    const cab = malla(new THREE.SphereGeometry(0.11, 10, 8), luz(C.magenta, 3), 0, 0, 0, cosas[2].q, false);
    const asis = pildora('✦ Asistente', { alto: 0.52, tam: 54, fondo: 'rgba(40,28,4,.93)', color: '#ffe9b5', borde: '#E9B949' }); cosas[2].q.add(asis);
    const tmp = v3();
    E.at(-1).upd = (t, dt, v) => {
      cosas.forEach(({ q, pla, sub, pl, i }) => {
        const k = clamp((t - 0.4 - i * 0.9) / 1.1); q.scale.set(1, Math.max(0.001, eout(k)), 1); q.visible = v > 0.01;
        pla.scale.set(1, 1 / Math.max(0.2, eout(k)), 1); pla.position.y = 0.3 + pl.h + 1.0 + (i === 0 ? 2.6 : i === 1 ? 2.9 : 3.35) + Math.sin(t + i) * 0.05; pla.position.z = 0.2; pla.quaternion.copy(cam.quaternion);
        sub.position.set(i === 2 ? -1.0 : 0, pla.position.y + 1.45, 0.2); sub.quaternion.copy(cam.quaternion); sub.scale.setScalar(pop(t, 2.6 + i * 0.9, 0.6));
      });
      perfil.position.set(0, 0.3 + 1.3 + 1.2 + Math.sin(t * 1.2) * 0.08, 0); perfil.rotation.y = Math.sin(t * 0.6) * 0.5;
      estr.position.set(1.15, 0.3 + 2.2 + 1.85 + Math.sin(t * 1.4) * 0.08, 0.5); estr.rotation.y = t * 1.2;
      const ciclo = (t % 9) / 9;
      for (const bs of [b1, b2]) bs.forEach((b, i) => { const h = Math.max(0.02, b.userData.a * eout(clamp(ciclo * 5 - i * 0.35)) * (1 - sst(0.93, 1, ciclo))) * (bs === b2 ? 0.55 : 1); b.scale.y = h; b.position.y = b.userData.y0 + h / 2; });
      curva.getPoint(clamp((t % 9) / 4), tmp); cab.position.copy(tmp);
      asis.position.set(-0.6, 0.3 + 3.1 + 3.05, 0.6 + Math.sin(t * 1.3) * 0.03); asis.quaternion.copy(cam.quaternion); asis.visible = false;
    };
  }

  // ================= s12 · modelo de ingresos (la escena de negocio) =================
  {
    const g = def('s12', {
      env: { amanecer: 1, lluvia: 0, niebla: 0.0026, fuga: 0 },
      cam: (t) => { const o = [16, 16.3, -12], k = eout(clamp(t / 6)); return { p: orb([16, 16.5, lerp(46, 26, k)], o, Math.sin(t * 0.07) * 0.03), o, fov: 40 }; },
    });
    const O = v3(16, 17.0, -12), D = new THREE.Group(); D.position.copy(O); g.add(D);
    const panel = tarjeta(640, 400, 17.6, (c, W, H) => {
      rr(c, 4, 4, W - 8, H - 8, 26); const gr = c.createLinearGradient(0, 0, 0, H); gr.addColorStop(0, 'rgba(7,28,22,.88)'); gr.addColorStop(1, 'rgba(5,16,14,.82)'); c.fillStyle = gr; c.fill();
      c.lineWidth = 2; c.strokeStyle = 'rgba(233,185,73,.55)'; c.stroke();
      c.fillStyle = 'rgba(247,247,242,.05)'; for (let x = 30; x < W; x += 30) for (let y = 30; y < H; y += 30) c.fillRect(x, y, 2, 2);
    }); panel.position.set(0, -0.2, -0.6); panel.renderOrder = 2; D.add(panel);
    const T0 = [2.5, 7, 12, 18, 23]; // trabajo, suscripciones, Protección, al fondo, garantías
    const nodo = (txt, sub, x, y, o) => { const p = pildora(txt, { alto: 2.3, tam: 58, radio: 40, sub, padY: 30, ...o }); p.position.set(x, y, 0.2); D.add(p); p.userData.y = y; return p; };
    const claro = { fondo: 'rgba(247,247,242,.97)', color: '#173f31', colorSub: '#4d5a56' };
    const nCli = nodo('Cliente', 'paga el trabajo + la Protección', -9.4, 4.7, claro);
    const nPro = nodo('Profesional', 'recibe el trabajo íntegro', 9.4, 4.7, claro);
    // núcleo: bloque 3D de Teloarreglo con un aro de neón
    const hub = new THREE.Group(); hub.position.set(0, -1.3, 0.3); D.add(hub);
    const fH = new THREE.Shape(); { const w = 8.6, h = 3, r = 0.7, x = -w / 2, y = -h / 2; fH.moveTo(x + r, y); fH.lineTo(x + w - r, y); fH.absarc(x + w - r, y + r, r, -Math.PI / 2, 0, false); fH.lineTo(x + w, y + h - r); fH.absarc(x + w - r, y + h - r, r, 0, Math.PI / 2, false); fH.lineTo(x + r, y + h); fH.absarc(x + r, y + h - r, r, Math.PI / 2, Math.PI, false); fH.lineTo(x, y + r); fH.absarc(x + r, y + r, r, Math.PI, Math.PI * 1.5, false); }
    const mHub = new THREE.MeshStandardMaterial({ color: '#1F5C46', roughness: 0.35, metalness: 0.4, emissive: '#1F5C46', emissiveIntensity: 0.9, fog: false });
    const cuerpoHub = new THREE.Mesh(new THREE.ExtrudeGeometry(fH, { depth: 0.7, bevelEnabled: true, bevelSize: 0.12, bevelThickness: 0.12, bevelSegments: 2, curveSegments: 8 }), mHub); cuerpoHub.position.z = -0.7; hub.add(cuerpoHub);
    const ptsH = fH.getSpacedPoints(160).map((q) => v3(q.x * 1.07, q.y * 1.16, 0.1)); ptsH.pop();
    const aroHub = tuboNeon(new THREE.CatmullRomCurve3(ptsH, true), { radio: 0.07, seg: 240, cerrado: true, a: '#7dffb8', b: C.oroClaro, vel: 0.22, largo: 0.45, base: 0.35, pico: 3, rep: 2 }); hub.add(aroHub);
    const txHub = tarjeta(820, 280, 2.7, (c, W, H) => {
      c.textAlign = 'center'; c.textBaseline = 'middle'; c.fillStyle = '#F7F7F2'; c.font = `700 124px ${F1}`; c.fillText('teloarreglo', W / 2, 104);
      c.fillStyle = 'rgba(247,247,242,.85)'; c.font = `500 42px ${F2}`; c.fillText('dos fuentes · cero comisión', W / 2, 214);
    }); txHub.position.z = 0.16; txHub.material.depthTest = false; txHub.renderOrder = 6; hub.add(txHub);
    // Fondo de Protección: un tarro que se llena
    const fondo = new THREE.Group(); fondo.position.set(-1.6, -6.75, 0.6); D.add(fondo);
    const nivel = new THREE.Mesh(new THREE.CylinderGeometry(1.02, 1.02, 1, 20), new THREE.MeshStandardMaterial({ color: '#f2c14e', roughness: 0.3, metalness: 0.8, emissive: '#c98a14', emissiveIntensity: 1.1, fog: false })); fondo.add(nivel);
    fondo.add(new THREE.Mesh(new THREE.CylinderGeometry(1.2, 1.2, 2.5, 24, 1, true), new THREE.MeshStandardMaterial({ color: '#bfe9ff', transparent: true, opacity: 0.2, roughness: 0.05, metalness: 0.3, side: THREE.DoubleSide, depthWrite: false, emissive: '#3a6d8a', emissiveIntensity: 0.5, fog: false })));
    for (const y of [-1.25, 1.25]) { const a = new THREE.Mesh(new THREE.TorusGeometry(1.2, 0.06, 6, 28), luz(C.oroClaro, 1.6)); a.rotation.x = Math.PI / 2; a.position.y = y; fondo.add(a); }
    fondo.rotation.x = 0.28;
    const nFon = nodo('Fondo de Protección', 'paga garantías y compensaciones', 5.3, -6.3, { fondo: 'rgba(40,28,4,.95)', color: '#ffe9b5', colorSub: 'rgba(255,233,181,.85)', borde: '#E9B949', alto: 2.1, tam: 52 });
    const nota = pildora('Nunca sale del importe del profesional', { alto: 0.78, tam: 44, fondo: 'rgba(10,21,18,.7)', color: 'rgba(247,247,242,.92)', borde: 'rgba(247,247,242,.4)' }); nota.position.set(5.3, -8.05, 0.3); D.add(nota);
    const flujo = (a, b, c, col, et, lx, ly, n, vel) => {
      const curva = new THREE.QuadraticBezierCurve3(v3(...a, 0.25), v3(...b, 0.25), v3(...c, 0.25));
      const tubo = tuboNeon(curva, { radio: 0.1, a: col[0], b: col[1], vel: 0.6, largo: 0.35, base: 0.45, pico: 2.8, rep: 2 }); D.add(tubo);
      const ms = Array.from({ length: n }, () => { const m = moneda(0.44); m.material = m.material.clone(); m.material.fog = false; m.castShadow = false; D.add(m); return m; });
      if (et) { et.position.set(lx, ly, 0.5); D.add(et); }
      return { curva, ms, vel, et, tubo };
    };
    const eti = (t, sub, col) => pildora(t, { alto: sub ? 1.5 : 1.05, tam: 46, radio: sub ? 30 : null, sub, fondo: 'rgba(8,20,17,.92)', color: '#F7F7F2', colorSub: 'rgba(247,247,242,.8)', borde: col });
    const fl = [
      flujo([-5.6, 5.1], [0, 9.0], [5.6, 5.1], ['#F7F7F2', '#bfe9d6'], eti('Trabajo · 60 € íntegros', null, '#F7F7F2'), 0, 7.2, 5, 0.2),
      flujo([9.4, 3.3], [9.0, -1.0], [4.9, -1.3], [C.oroClaro, '#ffd76a'], eti('Suscripciones', 'Pro 5 €/mes · Pro Asistente 15 €/mes', C.oroClaro), 9.1, 1.0, 4, 0.16),
      flujo([-9.4, 3.3], [-9.0, -1.0], [-4.9, -1.3], ['#7dffb8', C.oroClaro], eti('Protección · 5 % de cada pago', 'mínimo 1,50 € · máximo 50 €', '#7dffb8'), -9.0, 1.0, 3, 0.16),
      flujo([-1.6, -3.0], [-1.2, -4.2], [-1.6, -5.2], ['#7dffb8', C.oroClaro], null, 0, 0, 2, 0.34),
      flujo([-3.0, -6.9], [-13.0, -7.4], [-11.6, 3.3], [C.cian, '#F7F7F2'], eti('Garantías y compensaciones', null, C.cian), -8.6, -7.6, 2, 0.11),
    ];
    const sim = pildora('ESCENARIO SIMULADO', { alto: 0.8, tam: 40, fondo: 'rgba(10,21,18,.6)', color: 'rgba(247,247,242,.9)', borde: 'rgba(247,247,242,.5)' }); sim.position.set(10.2, 7.5, 0.3); D.add(sim);
    const tmp = v3();
    E.at(-1).upd = (t, dt, v) => {
      D.quaternion.copy(cam.quaternion); D.position.y = O.y + Math.sin(t * 0.6) * 0.12; panel.material.opacity = sst(0, 1.4, t) * v;
      [nCli, nPro].forEach((n, i) => { n.scale.setScalar(pop(t, 0.6 + i * 0.5, 0.8) * v); n.position.y = n.userData.y + Math.sin(t * 0.9 + i * 1.7) * 0.07; });
      // el núcleo late cada vez que entra una fuente de ingresos
      const golpe = Math.exp(-Math.pow((t - T0[1] - 1.6) * 1.4, 2)) + Math.exp(-Math.pow((t - T0[2] - 1.6) * 1.4, 2));
      hub.scale.setScalar(pop(t, 1.4, 0.9) * v * (1 + golpe * 0.07 + Math.sin(t * 1.6) * 0.008)); mHub.emissiveIntensity = 0.9 + golpe * 1.6; aroHub.material.uniforms.uOp.value = v;
      const lleno = sst(T0[3], T0[3] + 9, t), paga = sst(T0[4], T0[4] + 2, t);
      const h = Math.max(0.05, lleno * 1.9 - paga * 0.35 * (0.5 + 0.5 * Math.sin((t - T0[4]) * 0.9)));
      fondo.scale.setScalar(pop(t, T0[3] - 1.2, 0.8) * v); nivel.scale.y = h; nivel.position.y = -1.2 + h / 2; fondo.rotation.y = t * 0.4;
      nFon.scale.setScalar(pop(t, T0[3] - 0.6, 0.8) * v); nota.scale.setScalar(pop(t, T0[3] + 2.5, 0.6) * v);
      fl.forEach((f, i) => {
        const ap = sst(T0[i], T0[i] + 1, t);
        f.tubo.material.uniforms.uOp.value = ap * v; if (f.et) f.et.scale.setScalar(pop(t, T0[i] + 0.3, 0.6) * v);
        f.ms.forEach((m, j) => { const k = (t * f.vel + j / f.ms.length) % 1; f.curva.getPoint(k, tmp); m.position.copy(tmp); m.position.z = 0.6; m.rotation.set(Math.PI / 2, 0, t * 2.4 + j); m.scale.setScalar(ap * v * sst(0, 0.08, k) * (1 - sst(0.92, 1, k)) * (i === 0 ? 1 : 0.85)); });
      });
      sim.scale.setScalar(pop(t, 1.8, 0.6) * v);
    };
  }

  // ================= s13 · cierre =================
  {
    const g = def('s13', {
      desp: 0, env: { amanecer: 1, lluvia: 0, niebla: 0.0021, fuga: 0 },
      cam: (t) => { const k = eio(clamp(t / 20)), o = L3([0, 4.5, 1], [14, 4, 0], k); return { p: orb(L3([-8.5, 5, 22], [18, 105, 172], k), o, t * 0.012), o, fov: 40 }; },
    });
    const Rr = rng(5), nodos = [];
    let guard = 0;
    while (nodos.length < 64 && guard++ < 4000) {
      const x = 14 + (Rr() - 0.5) * 330, z = -10 + (Rr() - 0.5) * 250, h = altura(x, z);
      if (h > 26 || nodos.some((n) => Math.hypot(n.x - x, n.z - z) < 20)) continue;
      nodos.push(v3(x, h + 1.6, z));
    }
    nodos.unshift(v3(0, 9.5, 0), v3(38, 6, 27));
    const pp = new Float32Array(nodos.length * 3), pc = new Float32Array(nodos.length * 3), cc = new THREE.Color();
    nodos.forEach((n, i) => { pp.set([n.x, n.y, n.z], i * 3); cc.set(i % 3 === 0 ? '#ffd76a' : '#aaffd2').multiplyScalar(2.6); pc.set([cc.r, cc.g, cc.b], i * 3); });
    const gp = new THREE.BufferGeometry(); gp.setAttribute('position', new THREE.BufferAttribute(pp, 3)); gp.setAttribute('color', new THREE.BufferAttribute(pc, 3));
    const puntos = new THREE.Points(gp, new THREE.PointsMaterial({ size: 7, map: texPunto(), vertexColors: true, transparent: true, depthWrite: false, fog: false, blending: THREE.AdditiveBlending })); puntos.frustumCulled = false; g.add(puntos);
    const SEG = 18, lp = [], tm = v3(), md = v3();
    const pares = new Set();
    nodos.forEach((a, i) => {
      nodos.map((b, j) => [a.distanceTo(b), j]).filter(([, j]) => j !== i).sort((x, y) => x[0] - y[0]).slice(0, 3).forEach(([d, j]) => {
        const key = i < j ? `${i}-${j}` : `${j}-${i}`; if (pares.has(key) || d > 95) return; pares.add(key);
        const b = nodos[j]; md.addVectors(a, b).multiplyScalar(0.5); md.y += d * 0.3;
        let prev = a.clone();
        for (let s = 1; s <= SEG; s++) { bez(a, md, b, s / SEG, tm); lp.push(prev.x, prev.y, prev.z, tm.x, tm.y, tm.z); prev.copy(tm); }
      });
    });
    const gl = new THREE.BufferGeometry(); gl.setAttribute('position', new THREE.Float32BufferAttribute(lp, 3));
    const lineas = new THREE.LineSegments(gl, new THREE.LineBasicMaterial({ color: new THREE.Color('#fff0c0').multiplyScalar(1.5), transparent: true, opacity: 0.8, depthWrite: false, fog: false, blending: THREE.AdditiveBlending })); lineas.frustumCulled = false; g.add(lineas);
    const total = lp.length / 3;
    E.at(-1).upd = (t, dt, v) => {
      puntos.material.opacity = sst(3, 8, t) * v; puntos.material.size = 11 + Math.sin(t * 2) * 1.5;
      lineas.geometry.setDrawRange(0, Math.floor((total * sst(5, 19, t)) / 2) * 2); lineas.material.opacity = (0.55 + Math.sin(t * 1.5) * 0.15) * v;
    };
  }

  return E;
}
