// Utilidades compartidas: materiales, rótulos en lienzo, neón, personajes y furgoneta.
import * as THREE from 'three';

export const C = {
  verde: '#1F5C46', crema: '#F7F7F2', oro: '#8A5A00', oroClaro: '#E9B949',
  cian: '#22E3FF', magenta: '#FF3DCB', lila: '#B9A7F5', tinta: '#0A1512',
};

export const clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x));
export const lerp = (a, b, t) => a + (b - a) * t;
export const sst = (a, b, x) => { const t = clamp((x - a) / (b - a)); return t * t * (3 - 2 * t); };
export const eio = (t) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);
export const eout = (t) => 1 - Math.pow(1 - t, 3);
export const eback = (t) => { const c1 = 1.70158, c3 = c1 + 1; return 1 + c3 * Math.pow(t - 1, 3) + c1 * Math.pow(t - 1, 2); };
// aparición con rebote entre t0 y t0+d
export const pop = (t, t0, d = 0.7) => { const k = clamp((t - t0) / d); return k <= 0 ? 0 : eback(k); };
export const damp = (a, b, k, dt) => lerp(a, b, 1 - Math.exp(-k * dt));

export function rng(seed) {
  let a = seed >>> 0;
  return () => {
    a |= 0; a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

// ---------- materiales ----------
const cache = new Map();
export function mat(color, o = {}) {
  const k = color + JSON.stringify(o);
  if (!cache.has(k)) cache.set(k, new THREE.MeshStandardMaterial({ color, roughness: 0.86, metalness: 0, flatShading: true, ...o }));
  return cache.get(k);
}
// material sin iluminar con color HDR (lo recoge el bloom)
export function luz(color, k = 2, o = {}) {
  return new THREE.MeshBasicMaterial({ color: new THREE.Color(color).multiplyScalar(k), fog: false, ...o });
}
export function malla(geo, m, x = 0, y = 0, z = 0, padre = null, sombra = true) {
  const o = new THREE.Mesh(geo, m);
  o.position.set(x, y, z);
  o.castShadow = sombra; o.receiveShadow = sombra;
  if (padre) padre.add(o);
  return o;
}
export const caja = (w, h, d, m, x, y, z, padre, sombra) => malla(new THREE.BoxGeometry(w, h, d), m, x, y, z, padre, sombra);
export const cil = (rt, rb, h, seg, m, x, y, z, padre, sombra) => malla(new THREE.CylinderGeometry(rt, rb, h, seg), m, x, y, z, padre, sombra);
export const esfera = (r, m, x, y, z, padre, det = 1) => malla(new THREE.IcosahedronGeometry(r, det), m, x, y, z, padre);

// prisma triangular (tejado a dos aguas) con la cumbrera a lo largo de X
export function prisma(w, h, d) {
  const x = w / 2, z = d / 2;
  const v = [
    -x, 0, z, x, 0, z, x, h, 0, -x, 0, z, x, h, 0, -x, h, 0, // faldón delantero
    x, 0, -z, -x, 0, -z, -x, h, 0, x, 0, -z, -x, h, 0, x, h, 0, // faldón trasero
    -x, 0, -z, -x, 0, z, -x, h, 0, // hastial izq.
    x, 0, z, x, 0, -z, x, h, 0, // hastial der.
    -x, 0, -z, x, 0, -z, x, 0, z, -x, 0, -z, x, 0, z, -x, 0, z, // base
  ];
  const g = new THREE.BufferGeometry();
  g.setAttribute('position', new THREE.Float32BufferAttribute(v, 3));
  g.computeVertexNormals();
  return g;
}

// ---------- rótulos en lienzo ----------
export const F1 = "'Space Grotesk', 'Helvetica Neue', Arial, sans-serif";
export const F2 = "'Inter', 'Helvetica Neue', Arial, sans-serif";

export function lienzo(w, h, pintar) {
  const c = document.createElement('canvas');
  c.width = w; c.height = h;
  const g = c.getContext('2d');
  pintar(g, w, h);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  t.anisotropy = 8;
  return t;
}
export function placa(tex, ancho, alto, o = {}) {
  const m = new THREE.MeshBasicMaterial({ map: tex, transparent: true, depthWrite: false, side: THREE.DoubleSide, fog: false, ...o });
  const p = new THREE.Mesh(new THREE.PlaneGeometry(ancho, alto), m);
  p.renderOrder = 5;
  return p;
}
export function rr(g, x, y, w, h, r) {
  g.beginPath();
  g.moveTo(x + r, y); g.arcTo(x + w, y, x + w, y + h, r); g.arcTo(x + w, y + h, x, y + h, r);
  g.arcTo(x, y + h, x, y, r); g.arcTo(x, y, x + w, y, r); g.closePath();
}
// píldora de texto. `alto` es la altura en unidades de mundo.
export function pildora(texto, o = {}) {
  const { tam = 56, color = '#10231c', fondo = 'rgba(247,247,242,.95)', borde = null, peso = 600, fuente = F1, alto = 1, padX = 44, padY = 26, radio = null, sub = null, colorSub = null } = o;
  const m = document.createElement('canvas').getContext('2d');
  m.font = `${peso} ${tam}px ${fuente}`;
  let ancho = m.measureText(texto).width;
  let tamSub = Math.round(tam * 0.56);
  if (sub) { m.font = `500 ${tamSub}px ${F2}`; ancho = Math.max(ancho, m.measureText(sub).width); }
  const w = Math.ceil(ancho + padX * 2 + 8), h = Math.ceil(tam * 1.25 + padY * 2 + (sub ? tamSub * 1.5 : 0));
  const tex = lienzo(w, h, (g) => {
    const r = radio == null ? h / 2 - 4 : radio;
    if (fondo) { rr(g, 4, 4, w - 8, h - 8, r); g.fillStyle = fondo; g.fill(); }
    if (borde) { rr(g, 4, 4, w - 8, h - 8, r); g.lineWidth = 5; g.strokeStyle = borde; g.stroke(); }
    g.fillStyle = color; g.textAlign = 'center'; g.textBaseline = 'middle';
    g.font = `${peso} ${tam}px ${fuente}`;
    g.fillText(texto, w / 2, sub ? padY + tam * 0.62 : h / 2 + tam * 0.04);
    if (sub) { g.font = `500 ${tamSub}px ${F2}`; g.fillStyle = colorSub || color; g.fillText(sub, w / 2, padY + tam * 1.25 + tamSub * 0.7); }
  });
  const p = placa(tex, alto * (w / h), alto, { depthTest: false });
  p.renderOrder = 6;
  p.userData.ancho = alto * (w / h);
  return p;
}
// textura de punto suave para Points y halos
let _punto;
export function texPunto() {
  if (!_punto) _punto = lienzo(64, 64, (g) => {
    const r = g.createRadialGradient(32, 32, 0, 32, 32, 32);
    r.addColorStop(0, 'rgba(255,255,255,1)'); r.addColorStop(0.35, 'rgba(255,255,255,.55)'); r.addColorStop(1, 'rgba(255,255,255,0)');
    g.fillStyle = r; g.fillRect(0, 0, 64, 64);
  });
  return _punto;
}
export function halo(color, tam, k = 1, op = 0.6) {
  const m = new THREE.MeshBasicMaterial({ map: texPunto(), color: new THREE.Color(color).multiplyScalar(k), transparent: true, opacity: op, depthWrite: false, blending: THREE.AdditiveBlending, fog: false });
  const p = new THREE.Mesh(new THREE.PlaneGeometry(tam, tam), m);
  p.rotation.x = -Math.PI / 2;
  return p;
}

// ---------- neón «serpiente» ----------
export const neones = [];
export function matNeon(o = {}) {
  const { a = C.cian, b = C.magenta, vel = 0.35, largo = 0.45, base = 0.55, pico = 3.2, rep = 1, op = 1 } = o;
  const m = new THREE.ShaderMaterial({
    uniforms: {
      uT: { value: 0 }, uA: { value: new THREE.Color(a) }, uB: { value: new THREE.Color(b) },
      uVel: { value: vel }, uLargo: { value: largo }, uBase: { value: base }, uPico: { value: pico }, uRep: { value: rep }, uOp: { value: op },
    },
    vertexShader: 'varying vec2 vUv; void main(){ vUv = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position,1.0); }',
    fragmentShader: `
      uniform float uT, uVel, uLargo, uBase, uPico, uRep, uOp; uniform vec3 uA, uB; varying vec2 vUv;
      void main(){
        float d = fract(vUv.x * uRep - uT * uVel);
        float s = smoothstep(1.0 - uLargo, 1.0, d);
        s = s * s;
        vec3 col = mix(uA, uB, 0.5 + 0.5 * sin(6.2831 * (vUv.x - uT * 0.11)));
        gl_FragColor = vec4(col * (uBase + s * uPico), uOp);
        if (uOp < 0.01) discard;
      }`,
    transparent: true, depthWrite: false,
  });
  neones.push(m);
  return m;
}
export function tuboNeon(curva, o = {}) {
  const { radio = 0.04, seg = 160, cerrado = false } = o;
  const t = new THREE.Mesh(new THREE.TubeGeometry(curva, seg, radio, 6, cerrado), matNeon(o));
  t.renderOrder = 4;
  return t;
}

// forma de bocadillo de chat (centrada), con la colita abajo a la izquierda
export function formaBocadillo(w, h, r) {
  const s = new THREE.Shape(), x = -w / 2, y = -h / 2;
  s.moveTo(x + r, y + h);
  s.lineTo(x + w - r, y + h); s.absarc(x + w - r, y + h - r, r, Math.PI / 2, 0, true);
  s.lineTo(x + w, y + r); s.absarc(x + w - r, y + r, r, 0, -Math.PI / 2, true);
  s.lineTo(x + w * 0.42, y); s.lineTo(x + w * 0.16, y - h * 0.26); s.lineTo(x + w * 0.2, y);
  s.lineTo(x + r, y); s.absarc(x + r, y + r, r, -Math.PI / 2, -Math.PI, true);
  s.lineTo(x, y + h - r); s.absarc(x + r, y + h - r, r, Math.PI, Math.PI / 2, true);
  return s;
}
// bocadillo neón de Avelino: relleno lila, «IA» y borde serpiente cian→magenta
export function bocadilloAvelino(w = 1.6, h = 1.1) {
  const g = new THREE.Group();
  const forma = formaBocadillo(w, h, h * 0.3);
  const relleno = new THREE.Mesh(new THREE.ShapeGeometry(forma, 10), new THREE.MeshBasicMaterial({ color: new THREE.Color('#8f79e8').multiplyScalar(0.75), transparent: true, opacity: 0.9, side: THREE.DoubleSide, fog: false }));
  g.add(relleno);
  const pts = forma.getSpacedPoints(220).map((p) => new THREE.Vector3(p.x, p.y, 0));
  pts.pop();
  const curva = new THREE.CatmullRomCurve3(pts, true, 'centripetal');
  const borde = tuboNeon(curva, { radio: h * 0.04, seg: 320, cerrado: true, vel: 0.32, largo: 0.5, base: 0.5, pico: 3.4 });
  borde.position.z = 0.01; g.add(borde);
  const tex = lienzo(256, 160, (c, W, H) => {
    c.fillStyle = '#ffffff'; c.textAlign = 'center'; c.textBaseline = 'middle';
    c.font = `700 124px ${F1}`; c.fillText('IA', W / 2, H / 2 + 6);
  });
  const ia = placa(tex, h * 0.95, h * 0.6, { color: new THREE.Color(1.5, 1.5, 1.6) });
  ia.position.z = 0.03; g.add(ia);
  g.userData = { relleno, borde, ia };
  return g;
}

// escudo extruido con rótulo
export function escudo(color = C.verde, lineas = ['Protección'], o = {}) {
  const { borde = C.oroClaro, tam = 80, colorTexto = '#F7F7F2' } = o;
  const g = new THREE.Group();
  const f = (k) => {
    const s = new THREE.Shape();
    s.moveTo(-1 * k, 1.05 * k); s.quadraticCurveTo(0, 1.25 * k, 1 * k, 1.05 * k);
    s.lineTo(1 * k, 0); s.quadraticCurveTo(0.95 * k, -0.95 * k, 0, -1.45 * k);
    s.quadraticCurveTo(-0.95 * k, -0.95 * k, -1 * k, 0); s.closePath();
    return s;
  };
  const cuerpo = new THREE.Mesh(new THREE.ExtrudeGeometry(f(1), { depth: 0.22, bevelEnabled: true, bevelSize: 0.05, bevelThickness: 0.05, bevelSegments: 1, curveSegments: 6 }),
    new THREE.MeshStandardMaterial({ color, roughness: 0.45, metalness: 0.35, flatShading: true, emissive: color, emissiveIntensity: 0.35 }));
  cuerpo.castShadow = true; g.add(cuerpo);
  const aro = new THREE.Mesh(new THREE.ExtrudeGeometry(f(1.12), { depth: 0.14, bevelEnabled: false, curveSegments: 6 }),
    new THREE.MeshStandardMaterial({ color: borde, roughness: 0.3, metalness: 0.8, flatShading: true, emissive: borde, emissiveIntensity: 0.5 }));
  aro.position.z = -0.06; aro.castShadow = true; g.add(aro);
  const tex = lienzo(512, 600, (c, W, H) => {
    c.fillStyle = colorTexto; c.textAlign = 'center'; c.textBaseline = 'middle';
    const n = lineas.length;
    lineas.forEach((l, i) => {
      const t = typeof l === 'string' ? { t: l } : l;
      const px = t.tam || tam;
      c.font = `${t.peso || 700} ${px}px ${F1}`; c.fillStyle = t.color || colorTexto;
      c.fillText(t.t, W / 2, H * 0.44 + (i - (n - 1) / 2) * (tam * 1.15));
    });
  });
  const p = placa(tex, 2, 2.34); p.position.set(0, -0.05, 0.3); g.add(p);
  return g;
}

// estrella extruida de 5 puntas
export function geoEstrella(R = 1, r = 0.45, fondo = 0.25) {
  const s = new THREE.Shape();
  for (let i = 0; i < 10; i++) {
    const a = Math.PI / 2 + (i * Math.PI) / 5, q = i % 2 ? r : R;
    if (i === 0) s.moveTo(Math.cos(a) * q, Math.sin(a) * q); else s.lineTo(Math.cos(a) * q, Math.sin(a) * q);
  }
  s.closePath();
  const g = new THREE.ExtrudeGeometry(s, { depth: fondo, bevelEnabled: true, bevelSize: 0.06, bevelThickness: 0.08, bevelSegments: 1 });
  g.translate(0, 0, -fondo / 2);
  return g;
}
export function moneda(r = 0.3) {
  const m = new THREE.Mesh(new THREE.CylinderGeometry(r, r, r * 0.22, 14),
    new THREE.MeshStandardMaterial({ color: '#f2c14e', roughness: 0.25, metalness: 0.9, flatShading: true, emissive: '#b8791a', emissiveIntensity: 0.9 }));
  m.castShadow = true;
  return m;
}

// ---------- personajes ----------
export function persona(o = {}) {
  const { ropa = '#2f7a5e', pantalon = '#2b3440', piel = '#f0c4a0', pelo = '#3a2a22', gorra = null, movil = true, melena = false } = o;
  const g = new THREE.Group();
  const mr = mat(ropa, { roughness: 0.9 }), mp = mat(piel, { flatShading: false, roughness: 0.7 });
  const cuerpo = new THREE.Group(); g.add(cuerpo);
  malla(new THREE.CapsuleGeometry(0.29, 0.5, 4, 10), mr, 0, 1.02, 0, cuerpo);
  cil(0.105, 0.09, 0.6, 8, mat(pantalon), -0.14, 0.32, 0, g); cil(0.105, 0.09, 0.6, 8, mat(pantalon), 0.14, 0.32, 0, g);
  caja(0.2, 0.1, 0.3, mat('#22262b'), -0.14, 0.05, 0.05, g); caja(0.2, 0.1, 0.3, mat('#22262b'), 0.14, 0.05, 0.05, g);
  const cabeza = new THREE.Group(); cabeza.position.set(0, 1.68, 0); cuerpo.add(cabeza);
  malla(new THREE.SphereGeometry(0.27, 18, 14), mp, 0, 0, 0, cabeza);
  const mo = mat('#1b1b1f', { flatShading: false, roughness: 0.3 });
  malla(new THREE.SphereGeometry(0.035, 8, 8), mo, -0.1, 0.02, 0.245, cabeza, false);
  malla(new THREE.SphereGeometry(0.035, 8, 8), mo, 0.1, 0.02, 0.245, cabeza, false);
  if (gorra) {
    malla(new THREE.SphereGeometry(0.285, 14, 8, 0, Math.PI * 2, 0, Math.PI * 0.48), mat(gorra, { flatShading: false }), 0, 0.02, 0, cabeza);
    caja(0.3, 0.03, 0.2, mat(gorra), 0, 0.09, 0.3, cabeza);
  } else {
    const p = malla(new THREE.SphereGeometry(0.29, 14, 8, 0, Math.PI * 2, 0, Math.PI * 0.52), mat(pelo, { flatShading: false }), 0, 0.03, -0.03, cabeza);
    p.rotation.x = -0.25;
    if (melena) { // media melena
      const mm = mat(pelo, { flatShading: false });
      const m1 = malla(new THREE.SphereGeometry(0.3, 14, 10), mm, 0, -0.1, -0.1, cabeza); m1.scale.set(1.02, 1.15, 0.8);
      for (const sx of [-1, 1]) { const l = malla(new THREE.SphereGeometry(0.12, 10, 8), mm, 0.25 * sx, -0.14, 0.02, cabeza); l.scale.set(0.7, 1.7, 1); }
    }
  }
  const brazo = (lado) => {
    const b = new THREE.Group(); b.position.set(0.37 * lado, 1.3, 0); cuerpo.add(b);
    cil(0.08, 0.07, 0.52, 8, mr, 0, -0.26, 0, b);
    malla(new THREE.SphereGeometry(0.085, 10, 8), mp, 0, -0.55, 0, b);
    return b;
  };
  const bi = brazo(-1), bd = brazo(1);
  let tel = null;
  if (movil) {
    tel = new THREE.Group(); tel.position.set(0, -0.6, 0.06); tel.rotation.x = 1.3; bd.add(tel);
    caja(0.17, 0.3, 0.03, mat('#15191c'), 0, 0, 0, tel);
    const p = new THREE.Mesh(new THREE.PlaneGeometry(0.14, 0.26), luz('#cfeee0', 1.5)); p.position.z = 0.018; tel.add(p);
    bd.rotation.x = -1.15; bd.rotation.z = -0.25;
  }
  g.userData = { cuerpo, cabeza, bi, bd, tel };
  return g;
}

// ---------- furgoneta (avanza hacia +Z) ----------
export function furgoneta() {
  const g = new THREE.Group();
  const blanco = mat('#f1f0ea', { roughness: 0.5 }), verde = mat(C.verde, { roughness: 0.5 }), negro = mat('#15181a', { roughness: 0.6 });
  caja(1.9, 1.55, 2.9, blanco, 0, 1.3, -0.55, g);
  caja(1.92, 0.34, 2.92, verde, 0, 0.82, -0.55, g);
  caja(1.9, 1.0, 1.3, blanco, 0, 1.03, 1.5, g);
  const cab = caja(1.8, 0.7, 0.9, mat('#9fc6d8', { roughness: 0.15, metalness: 0.4, emissive: '#1b3a48', emissiveIntensity: 0.6 }), 0, 1.72, 1.1, g);
  cab.rotation.x = 0.0;
  caja(1.9, 0.12, 1.05, blanco, 0, 2.1, 1.02, g);
  caja(1.96, 0.2, 0.2, negro, 0, 0.5, 2.12, g);
  for (const [x, z] of [[-0.95, 1.35], [0.95, 1.35], [-0.95, -1.25], [0.95, -1.25]]) {
    const r = cil(0.38, 0.38, 0.28, 12, negro, x, 0.38, z, g); r.rotation.z = Math.PI / 2;
    const t = cil(0.17, 0.17, 0.3, 8, mat('#b9bdc0', { metalness: 0.6, roughness: 0.3 }), x, 0.38, z, g); t.rotation.z = Math.PI / 2;
  }
  // baca con tubos de cobre
  caja(1.6, 0.05, 2.4, negro, 0, 2.12, -0.6, g);
  for (const x of [-0.45, 0, 0.45]) { const t = cil(0.07, 0.07, 2.9, 8, mat('#c8794a', { metalness: 0.7, roughness: 0.3 }), x, 2.22, -0.5, g); t.rotation.x = Math.PI / 2; }
  // rótulo lateral
  const tex = lienzo(512, 200, (c, W, H) => {
    c.fillStyle = '#1F5C46'; c.font = `700 84px ${F1}`; c.textAlign = 'center'; c.textBaseline = 'middle'; c.fillText('Fontanería', W / 2, 78);
    c.font = `600 44px ${F2}`; c.fillStyle = '#8A5A00'; c.fillText('Nalón · Asturias', W / 2, 152);
  });
  for (const s of [-1, 1]) { const p = placa(tex, 2.1, 0.82, { fog: true }); p.position.set(0.962 * s, 1.5, -0.55); p.rotation.y = (Math.PI / 2) * s; g.add(p); }
  // faros y pilotos
  const faros = [];
  for (const x of [-0.65, 0.65]) {
    const f = malla(new THREE.SphereGeometry(0.13, 10, 8), luz('#fff1c4', 4), x, 0.85, 2.16, g, false); faros.push(f);
    malla(new THREE.BoxGeometry(0.22, 0.14, 0.05), luz('#ff3b2a', 2.2), x, 1.0, -2.01, g, false);
  }
  const haz = new THREE.Mesh(new THREE.ConeGeometry(2.4, 9, 16, 1, true), new THREE.MeshBasicMaterial({ color: new THREE.Color('#ffe9b0').multiplyScalar(0.5), transparent: true, opacity: 0.12, depthWrite: false, blending: THREE.AdditiveBlending, side: THREE.DoubleSide, fog: false }));
  haz.rotation.x = -Math.PI / 2 - 0.1; haz.position.set(0, 0.6, 6.6); g.add(haz);
  const charco = halo('#ffe2a0', 9, 1, 0.3); charco.position.set(0, 0.07, 6.5); g.add(charco);
  g.userData = { haz, charco, faros };
  return g;
}
