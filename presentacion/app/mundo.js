// El mundo continuo: valle asturiano low-poly, casa con hórreo, pueblo, carretera, cielo, lluvia y niebla.
import * as THREE from 'three';
import { C, clamp, lerp, sst, rng, mat, luz, malla, caja, cil, esfera, prisma, lienzo, placa, halo, texPunto, persona, furgoneta, F1, F2 } from './kit.js';

// ---------- relieve ----------
const hash = (i, j) => { const s = Math.sin(i * 127.1 + j * 311.7) * 43758.5453; return s - Math.floor(s); };
function ruido(x, z) {
  const i = Math.floor(x), j = Math.floor(z), fx = x - i, fz = z - j;
  const u = fx * fx * (3 - 2 * fx), v = fz * fz * (3 - 2 * fz);
  return lerp(lerp(hash(i, j), hash(i + 1, j), u), lerp(hash(i, j + 1), hash(i + 1, j + 1), u), v);
}
export function altura(x, z) {
  const d = Math.hypot(x - 14, z - 16);
  const k = sst(58, 125, d);
  let h = k * (ruido(x * 0.018, z * 0.018) * 11 + ruido(x * 0.05 + 7, z * 0.05 + 3) * 3.5);
  const m = sst(48, 210, -z + Math.abs(x - 14) * 0.22) * sst(54, 105, d);
  h += m * (22 + 40 * ruido(x * 0.013 + 5, z * 0.013) + 12 * ruido(x * 0.04, z * 0.04 + 9));
  return h;
}

// puntos clave compartidos con las escenas
export const LUGAR = {
  taller: new THREE.Vector3(38, 0, 27),
  pros: [new THREE.Vector3(31, 0, 19), new THREE.Vector3(38, 0, 27), new THREE.Vector3(48, 0, 19)],
  fuga: new THREE.Vector3(0.2, 0.6, -1.93),
  cliente: new THREE.Vector3(1.75, 0.1, -0.2),
};
const V = (x, z, y = 0.05) => new THREE.Vector3(x, y, z);
export const CARRETERA = new THREE.CatmullRomCurve3([V(-90, 26), V(-60, 17), V(-34, 13.5), V(-15, 13), V(0, 13), V(8, 15), V(14, 20.5), V(20, 27.5), V(27, 32.5), V(34, 34), V(42, 33), V(52, 36), V(70, 44), V(100, 50)]);
export const RUTA = new THREE.CatmullRomCurve3([V(39.2, 30.4), V(36.4, 32.6), V(33, 33.9), V(27, 32.5), V(20, 27.5), V(14, 20.5), V(9, 15.6), V(7.7, 12.4), V(7.5, 9)]);

function cinta(curva, ancho, n, color, y) {
  const pos = [], idx = [], p = new THREE.Vector3(), t = new THREE.Vector3();
  for (let i = 0; i <= n; i++) {
    curva.getPointAt(i / n, p); curva.getTangentAt(i / n, t);
    const nx = -t.z, nz = t.x, l = Math.hypot(nx, nz) || 1;
    pos.push(p.x + (nx / l) * ancho / 2, y, p.z + (nz / l) * ancho / 2, p.x - (nx / l) * ancho / 2, y, p.z - (nz / l) * ancho / 2);
    if (i < n) { const a = i * 2; idx.push(a, a + 2, a + 1, a + 1, a + 2, a + 3); }
  }
  const g = new THREE.BufferGeometry();
  g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3)); g.setIndex(idx); g.computeVertexNormals();
  const m = new THREE.Mesh(g, mat(color, { roughness: 0.95, flatShading: false }));
  m.receiveShadow = true;
  return m;
}

export function crearMundo(scene) {
  const R = rng(20261130);
  const mundo = { tick: [] };

  // ---------- cielo ----------
  const cielo = new THREE.Mesh(new THREE.SphereGeometry(900, 32, 16), new THREE.ShaderMaterial({
    side: THREE.BackSide, depthWrite: false, fog: false,
    uniforms: { uAlto: { value: new THREE.Color() }, uHor: { value: new THREE.Color() }, uSol: { value: new THREE.Vector3(0.9, 0.12, -0.4).normalize() }, uSolCol: { value: new THREE.Color() } },
    vertexShader: 'varying vec3 vD; void main(){ vD = normalize(position); gl_Position = projectionMatrix * modelViewMatrix * vec4(position,1.0); }',
    fragmentShader: `uniform vec3 uAlto, uHor, uSol, uSolCol; varying vec3 vD;
      void main(){ vec3 d = normalize(vD); float h = pow(clamp(d.y * 1.15 + 0.04, 0.0, 1.0), 0.55);
        vec3 c = mix(uHor, uAlto, h);
        float s = max(dot(d, uSol), 0.0);
        c += uSolCol * (pow(s, 6.0) * 0.55 + pow(s, 60.0) * 0.9);
        gl_FragColor = vec4(c, 1.0); }`,
  }));
  cielo.renderOrder = -10; scene.add(cielo);

  const nEst = 900, pe = new Float32Array(nEst * 3);
  for (let i = 0; i < nEst; i++) {
    const a = R() * Math.PI * 2, y = 0.06 + R() * 0.94, r = Math.sqrt(1 - y * y);
    pe.set([Math.cos(a) * r * 820, y * 820, Math.sin(a) * r * 820], i * 3);
  }
  const ge = new THREE.BufferGeometry(); ge.setAttribute('position', new THREE.BufferAttribute(pe, 3));
  const estrellas = new THREE.Points(ge, new THREE.PointsMaterial({ color: new THREE.Color(1.5, 1.6, 1.9), size: 2.2, sizeAttenuation: false, transparent: true, depthWrite: false, fog: false, map: texPunto() }));
  scene.add(estrellas);

  const luna = new THREE.Group(); luna.position.set(-205, 262, -700); scene.add(luna);
  const lunaM = luz('#e6edff', 1.7, { transparent: true }); luna.add(new THREE.Mesh(new THREE.IcosahedronGeometry(24, 3), lunaM));
  const sol = new THREE.Mesh(new THREE.SphereGeometry(30, 20, 14), luz('#ffd9a0', 3.2, { transparent: true })); sol.position.set(760, 105, -340); scene.add(sol);

  // ---------- luces ----------
  const hemi = new THREE.HemisphereLight(0x33507a, 0x0c1a14, 0.6); scene.add(hemi);
  const dir = new THREE.DirectionalLight(0x8fb3ff, 1.2); dir.castShadow = true;
  dir.shadow.mapSize.set(2048, 2048);
  Object.assign(dir.shadow.camera, { left: -66, right: 66, top: 66, bottom: -66, near: 1, far: 260 });
  dir.shadow.bias = -0.0004; dir.shadow.normalBias = 0.35;
  dir.target.position.set(12, 0, 14); scene.add(dir, dir.target);
  scene.fog = new THREE.FogExp2(0x0d1c26, 0.006);

  // ---------- terreno ----------
  {
    let g = new THREE.PlaneGeometry(640, 640, 128, 128); g.rotateX(-Math.PI / 2); g.translate(14, 0, 0);
    const p = g.attributes.position;
    for (let i = 0; i < p.count; i++) p.setY(i, altura(p.getX(i), p.getZ(i)));
    g = g.toNonIndexed(); g.computeVertexNormals();
    const q = g.attributes.position, nrm = g.attributes.normal, col = new Float32Array(q.count * 3);
    const c = new THREE.Color(), a = new THREE.Color('#3c7a4c'), b = new THREE.Color('#2a6444'), seco = new THREE.Color('#6f8a4a'), roca = new THREE.Color('#6a6d68'), nieve = new THREE.Color('#e9eef3');
    for (let f = 0; f < q.count; f += 3) {
      const h = (q.getY(f) + q.getY(f + 1) + q.getY(f + 2)) / 3, x = q.getX(f), z = q.getZ(f), ny = nrm.getY(f);
      c.copy(a).lerp(b, ruido(x * 0.06, z * 0.06)).lerp(seco, ruido(x * 0.02 + 40, z * 0.02) * 0.35);
      c.offsetHSL(0, 0, (hash(f, 3) - 0.5) * 0.035);
      if (h > 14) c.lerp(roca, sst(0.93, 0.8, ny) * sst(14, 30, h));
      if (h > 38) c.lerp(nieve, sst(40, 54, h + ruido(x * 0.1, z * 0.1) * 8));
      for (let k = 0; k < 3; k++) col.set([c.r, c.g, c.b], (f + k) * 3);
    }
    g.setAttribute('color', new THREE.BufferAttribute(col, 3));
    const t = new THREE.Mesh(g, new THREE.MeshStandardMaterial({ vertexColors: true, flatShading: true, roughness: 0.95 }));
    t.receiveShadow = true; scene.add(t);
  }
  // carretera y accesos
  scene.add(cinta(CARRETERA, 3.1, 260, '#4b4944', 0.05));
  scene.add(cinta(RUTA, 2.5, 120, '#514e47', 0.045));
  { // línea discontinua central
    const g = new THREE.Group(), m = mat('#cfc9b4', { roughness: 0.9 }), p = new THREE.Vector3(), t = new THREE.Vector3();
    for (let i = 0; i < 120; i++) {
      const u = 0.2 + (i / 120) * 0.6; CARRETERA.getPointAt(u, p); CARRETERA.getTangentAt(u, t);
      const d = caja(0.12, 0.02, 0.8, m, p.x, 0.07, p.z, g, false); d.rotation.y = Math.atan2(t.x, t.z);
    }
    scene.add(g);
  }

  // materiales compartidos que cambian con el amanecer
  const mVentana = luz('#ffc56a', 1.7), mVentanaOff = mat('#22303a', { roughness: 0.3, flatShading: false });
  const mFarol = luz('#ffd89a', 4), mHaloFarol = halo('#ffc978', 1, 1, 0.34).material;
  const mTeja = mat('#a2482f'), mTeja2 = mat('#8b3e2b'), mMadera = mat('#5a3d28'), mMaderaOsc = mat('#3e2a1c'), mPiedra = mat('#8b8a80'), mCal = mat('#efe8d8');

  // ---------- casa principal (casa de muñecas) ----------
  const casa = new THREE.Group(); scene.add(casa);
  const paredMats = [];
  const fMat = (color, o = {}) => { const m = new THREE.MeshStandardMaterial({ color, roughness: 0.86, flatShading: true, transparent: true, ...o }); paredMats.push(m); return m; };
  {
    const mInt = mat('#e9dcc3'), mSuelo = mat('#9a6b43', { roughness: 0.7 });
    caja(9.4, 0.3, 6.4, mPiedra, 0, -0.1, 0, casa);
    caja(9, 0.1, 6, mSuelo, 0, 0.06, 0, casa);
    for (let i = 0; i < 8; i++) caja(0.03, 0.012, 6, mat('#7c5433'), -4 + i * 1.14, 0.115, 0, casa, false); // juntas de la tarima
    caja(9, 5.6, 0.25, mCal, 0, 2.8, -2.875, casa);
    caja(8.7, 2.9, 0.06, mInt, 0, 1.55, -2.72, casa);
    for (const s of [-1, 1]) { caja(0.25, 5.6, 6, mCal, 4.375 * s, 2.8, 0, casa); caja(0.06, 2.9, 5.5, mInt, 4.22 * s, 1.55, 0, casa); }
    caja(9, 0.22, 6, mMadera, 0, 3.1, 0, casa);
    for (let i = 0; i < 5; i++) caja(0.16, 0.16, 5.6, mMaderaOsc, -3.6 + i * 1.8, 2.93, 0, casa); // vigas
    // planta alta + hastiales + tejado
    caja(9, 2.4, 0.25, mCal, 0, 4.4, 2.875, casa);
    for (const s of [-1, 1]) { const h = malla(prisma(0.25, 2.3, 6), mCal, 4.375 * s, 5.6, 0, casa); h.rotation.y = 0; }
    const ang = Math.atan2(2.3, 3.2);
    for (const s of [-1, 1]) {
      const f = caja(10.4, 0.26, 5.4, mTeja, 0, 6.52, 2.15 * s, casa); f.rotation.x = ang * s;
      for (let i = 0; i < 6; i++) { const l = caja(10.42, 0.09, 0.1, mTeja2, 0, 0.14, -2.2 + i * 0.88, f, false); l.castShadow = false; }
    }
    caja(10.5, 0.2, 0.5, mTeja2, 0, 8.06, 0, casa);
    caja(0.9, 2.2, 0.9, mPiedra, 2.6, 7.6, -1.3, casa); caja(1.1, 0.16, 1.1, mTeja2, 2.6, 8.75, -1.3, casa);
    // corredor de madera
    caja(9.9, 0.16, 1.3, mMadera, 0, 3.1, 3.6, casa);
    caja(9.9, 0.1, 0.1, mMaderaOsc, 0, 4.05, 4.18, casa);
    for (let i = 0; i < 24; i++) caja(0.07, 0.86, 0.07, mMadera, -4.8 + i * 0.417, 3.6, 4.18, casa, false);
    for (const x of [-4.85, -1.6, 1.6, 4.85]) caja(0.2, 1.9, 0.2, mMaderaOsc, x, 4.1, 4.18, casa);
    for (const x of [-4.85, 4.85]) caja(0.24, 3.05, 0.24, mMaderaOsc, x, 1.5, 4.1, casa);
    // ventanas planta alta
    for (const x of [-2.9, 0, 2.9]) {
      caja(1.3, 1.7, 0.1, mMaderaOsc, x, 4.25, 3.0, casa, false);
      const v = new THREE.Mesh(new THREE.PlaneGeometry(1.05, 1.45), x === 0 ? mVentanaOff : mVentana); v.position.set(x, 4.25, 3.06); casa.add(v);
    }
    for (const s of [-1, 1]) { const v = new THREE.Mesh(new THREE.PlaneGeometry(1.1, 1.2), mVentana); v.position.set(4.51 * s, 1.8, 0.4); v.rotation.y = (Math.PI / 2) * s; casa.add(v); }
    // fachada baja: se desvanece para ver el interior
    const frente = new THREE.Group(); casa.add(frente); mundo.frente = frente;
    const mf = fMat('#efe8d8'), mfm = fMat('#3e2a1c'), mfv = new THREE.MeshBasicMaterial({ color: new THREE.Color('#ffc56a').multiplyScalar(1.7), transparent: true, fog: false }); paredMats.push(mfv);
    caja(9, 2.99, 0.25, mf, 0, 1.5, 2.875, frente);
    caja(1.3, 2.3, 0.12, mfm, -0.2, 1.2, 3.0, frente);
    for (const x of [-2.9, 2.7]) { caja(1.5, 1.4, 0.1, mfm, x, 1.75, 3.0, frente, false); const v = new THREE.Mesh(new THREE.PlaneGeometry(1.25, 1.15), mfv); v.position.set(x, 1.75, 3.06); frente.add(v); }
    caja(9.2, 0.5, 0.3, fMat('#8b8a80'), 0, 0.25, 2.95, frente);

    // --- cocina ---
    const mMueble = mat('#5f8a75', { roughness: 0.6 }), mEnc = mat('#e6e1d4', { roughness: 0.4 }), mAcero = mat('#b8c0c4', { metalness: 0.7, roughness: 0.3 });
    caja(2.5, 0.9, 0.65, mMueble, -1.85, 0.56, -2.37, casa);
    caja(1.9, 0.9, 0.65, mMueble, 1.75, 0.56, -2.37, casa);
    caja(1.1, 0.12, 0.65, mMueble, 0.2, 0.95, -2.37, casa); // travesaño sobre el hueco del fregadero
    caja(1.1, 0.8, 0.05, mat('#1c2422'), 0.2, 0.5, -2.66, casa, false);
    const puerta = caja(0.52, 0.76, 0.04, mMueble, 0.82, 0.5, -1.82, casa); puerta.rotation.y = -1.25;
    caja(5.6, 0.08, 0.75, mEnc, -0.1, 1.05, -2.35, casa);
    caja(0.8, 0.03, 0.45, mat('#39423f', { roughness: 0.3 }), 0.2, 1.095, -2.35, casa, false);
    cil(0.03, 0.03, 0.34, 6, mAcero, 0.2, 1.27, -2.6, casa); const cano = cil(0.025, 0.025, 0.24, 6, mAcero, 0.2, 1.43, -2.49, casa); cano.rotation.x = Math.PI / 2;
    for (const [x, c2] of [[-2.5, '#d9a441'], [-2.1, '#c9573c'], [2.2, '#e6e1d4']]) cil(0.13, 0.11, 0.2, 8, mat(c2), x, 1.19, -2.4, casa);
    caja(0.7, 0.03, 0.5, mat('#1b1d1f', { roughness: 0.3 }), -1.25, 1.1, -2.35, casa, false);
    cil(0.16, 0.14, 0.2, 10, mAcero, -1.25, 1.21, -2.35, casa);
    // tubería: bajante + codo + tramo a la pared
    const mCobre = mat('#d58a55', { metalness: 0.75, roughness: 0.28 });
    cil(0.055, 0.055, 0.5, 8, mCobre, 0.2, 0.74, -1.95, casa);
    malla(new THREE.SphereGeometry(0.085, 10, 8), mCobre, 0.2, 0.46, -1.95, casa);
    const tr = cil(0.055, 0.055, 0.7, 8, mCobre, 0.2, 0.46, -2.3, casa); tr.rotation.x = Math.PI / 2;
    cil(0.075, 0.075, 0.07, 8, mAcero, 0.2, 0.62, -1.95, casa);
    // muebles altos, ventana trasera, nevera, reloj
    caja(2.6, 0.8, 0.4, mMueble, -1.9, 2.25, -2.5, casa);
    caja(1.5, 1.2, 0.08, mMaderaOsc, 1.5, 2.05, -2.7, casa, false);
    const mCristal = new THREE.MeshBasicMaterial({ color: 0x1a2c44, fog: false });
    const cristal = new THREE.Mesh(new THREE.PlaneGeometry(1.3, 1.0), mCristal); cristal.position.set(1.5, 2.05, -2.65); casa.add(cristal); mundo.cristal = mCristal;
    caja(0.05, 1.0, 0.03, mMaderaOsc, 1.5, 2.05, -2.63, casa, false); caja(1.3, 0.05, 0.03, mMaderaOsc, 1.5, 2.05, -2.63, casa, false);
    caja(0.95, 2.05, 0.75, mat('#eef0ee', { roughness: 0.35 }), -3.65, 1.13, -2.3, casa); caja(0.04, 0.5, 0.05, mAcero, -3.25, 1.5, -1.9, casa, false);
    const reloj = placa(lienzo(128, 128, (g) => {
      g.fillStyle = '#F7F7F2'; g.beginPath(); g.arc(64, 64, 58, 0, 7); g.fill(); g.lineWidth = 7; g.strokeStyle = '#3e2a1c'; g.stroke();
      g.strokeStyle = '#1b1b1f'; g.lineCap = 'round'; g.lineWidth = 7; g.beginPath(); g.moveTo(64, 64); g.lineTo(48, 36); g.stroke();
      g.lineWidth = 5; g.beginPath(); g.moveTo(64, 64); g.lineTo(26, 76); g.stroke();
    }), 0.55, 0.55, { fog: true }); reloj.position.set(3.2, 2.25, -2.68); casa.add(reloj);
    // mesa con sidra, taburetes, alfombra, estantería
    const mesa = new THREE.Group(); mesa.position.set(-2.7, 0.1, 0.5); casa.add(mesa);
    cil(0.85, 0.85, 0.08, 10, mMadera, 0, 0.86, 0, mesa); cil(0.1, 0.16, 0.84, 6, mMaderaOsc, 0, 0.42, 0, mesa);
    cil(0.07, 0.085, 0.36, 8, mat('#2d6b3f', { roughness: 0.2, metalness: 0.2 }), 0.15, 1.08, 0.05, mesa); cil(0.03, 0.05, 0.16, 8, mat('#2d6b3f', { roughness: 0.2 }), 0.15, 1.33, 0.05, mesa);
    cil(0.07, 0.05, 0.14, 8, mat('#dfe9ea', { roughness: 0.1, transparent: true, opacity: 0.6 }), -0.2, 0.97, 0.2, mesa, false);
    for (const [x, z] of [[-1.1, 0.5], [0.9, 0.9]]) { cil(0.3, 0.3, 0.07, 8, mMadera, x, 0.55, z, mesa); cil(0.05, 0.08, 0.52, 5, mMaderaOsc, x, 0.27, z, mesa); }
    const alf = malla(new THREE.CircleGeometry(1.5, 12), mat('#a34b3a', { roughness: 1 }), 2.6, 0.118, 1.2, casa, false); alf.rotation.x = -Math.PI / 2; alf.receiveShadow = true;
    caja(0.4, 1.9, 1.5, mMadera, 3.95, 1.06, -1.2, casa);
    for (let i = 0; i < 3; i++) for (let j = 0; j < 4; j++) caja(0.22, 0.34, 0.1, mat(['#c9573c', '#e9b949', '#3f7d6a', '#e6e1d4'][(i + j) % 4]), 3.76, 0.55 + i * 0.55, -1.75 + j * 0.3 + (i % 2) * 0.1, casa, false);
    // lámpara colgante
    cil(0.012, 0.012, 0.55, 4, mat('#222'), -0.3, 2.72, 0.2, casa, false);
    const pant = malla(new THREE.ConeGeometry(0.38, 0.3, 10, 1, true), mat(C.oro, { side: THREE.DoubleSide, roughness: 0.5 }), -0.3, 2.42, 0.2, casa, false);
    malla(new THREE.SphereGeometry(0.09, 10, 8), luz('#ffe2b0', 3.5), -0.3, 2.32, 0.2, casa, false);
    const li = new THREE.PointLight(0xffc98a, 26, 14, 1.8); li.position.set(-0.3, 2.25, 0.3); casa.add(li); mundo.luzInterior = li;
    const li3 = new THREE.PointLight(0xffe0b8, 0, 16, 1.6); li3.position.set(2.5, 2.3, 5.2); casa.add(li3); mundo.luzFrente = li3;
    const li2 = new THREE.PointLight(0x9fd0ff, 0, 5, 2); li2.position.set(0.3, 0.6, -1.2); casa.add(li2); mundo.luzAgua = li2;
    void pant;
    // jardín: camino de losas, arbustos, muro
    for (let i = 0; i < 6; i++) { const l = cil(0.45, 0.5, 0.08, 6, mPiedra, -0.2 + Math.sin(i * 1.7) * 0.25, 0.05, 4.9 + i * 1.25, scene); l.rotation.y = i; }
    for (const [x, z, s] of [[-5.6, 3.6, 0.9], [-6.4, 2.4, 0.6], [5.7, 3.4, 0.8], [5.4, -3.8, 1], [-5.3, -3.9, 0.8]]) esfera(s, mat('#2f6b45'), x, s * 0.6, z, scene, 1).scale.y = 0.75;
    for (let i = 0; i < 9; i++) caja(1.5, 0.7 + (i % 2) * 0.1, 0.5, mPiedra, -12.6 + i * 1.55, 0.35, -5.8 + Math.sin(i) * 0.1, scene).rotation.y = Math.sin(i * 3) * 0.06;
  }
  // cubo bajo el tubo que gotea
  {
    const cubo = new THREE.Group(); cubo.position.set(0.2, 0.11, -1.9); scene.add(cubo);
    const mC = mat('#3f86c9', { roughness: 0.45, side: THREE.DoubleSide });
    malla(new THREE.CylinderGeometry(0.23, 0.17, 0.32, 14, 1, true), mC, 0, 0.16, 0, cubo);
    malla(new THREE.CylinderGeometry(0.17, 0.17, 0.02, 14), mC, 0, 0.01, 0, cubo);
    malla(new THREE.TorusGeometry(0.23, 0.014, 5, 18), mat('#dfe4e8', { metalness: 0.7, roughness: 0.3 }), 0, 0.32, 0, cubo, false).rotation.x = Math.PI / 2;
    const asa = malla(new THREE.TorusGeometry(0.235, 0.008, 4, 16, Math.PI), mat('#cfd4d8', { metalness: 0.7, roughness: 0.3 }), 0, 0.32, 0, cubo, false); asa.rotation.x = -1.1;
    const nivel = new THREE.Mesh(new THREE.CircleGeometry(0.205, 16), new THREE.MeshBasicMaterial({ color: new THREE.Color(0.35, 0.7, 1.1), transparent: true, opacity: 0.85 })); nivel.rotation.x = -Math.PI / 2; nivel.position.y = 0.24; cubo.add(nivel);
    mundo.ondasCubo = [0, 1].map(() => { const a = new THREE.Mesh(new THREE.RingGeometry(0.85, 1, 20), new THREE.MeshBasicMaterial({ color: new THREE.Color(1.3, 1.7, 2.2), transparent: true, side: THREE.DoubleSide, depthWrite: false })); a.rotation.x = -Math.PI / 2; a.position.y = 0.245; cubo.add(a); return a; });
    // luz cálida que se derrama por las ventanas hacia la lluvia
    mundo.derrames = [[-2.9, 5.6, 5, 4], [2.7, 5.6, 5, 4], [0, 6.2, 9, 5]].map(([x, z, w, d]) => { const h = halo('#ffb866', 1, 1, 0.22); h.scale.set(w, d, 1); h.position.set(x, 0.07, z); scene.add(h); return h; });
    // haz de sol que entra por la ventana al amanecer
    const haz = new THREE.Mesh(new THREE.PlaneGeometry(1.5, 4.6), new THREE.MeshBasicMaterial({ map: texPunto(), color: new THREE.Color(1.6, 1.15, 0.6), transparent: true, opacity: 0, depthWrite: false, blending: THREE.AdditiveBlending, side: THREE.DoubleSide, fog: false }));
    haz.position.set(1.1, 1.25, -1.2); haz.rotation.set(-0.95, 0, 0.35); scene.add(haz); mundo.hazSol = haz;
  }
  // humo de la chimenea
  const humo = [];
  for (let i = 0; i < 9; i++) { const m = new THREE.MeshStandardMaterial({ color: '#b9c2c8', transparent: true, opacity: 0.4, flatShading: true, depthWrite: false }); const h = new THREE.Mesh(new THREE.IcosahedronGeometry(0.42, 0), m); scene.add(h); humo.push(h); }

  // agua de la fuga
  const NA = 90, aPos = new Float32Array(NA * 3).fill(-20), aVel = new Float32Array(NA * 3);
  const gAgua = new THREE.BufferGeometry(); gAgua.setAttribute('position', new THREE.BufferAttribute(aPos, 3));
  const agua = new THREE.Points(gAgua, new THREE.PointsMaterial({ color: new THREE.Color(0.55, 0.9, 1.45), size: 0.085, map: texPunto(), transparent: true, opacity: 0.95, depthWrite: false, fog: false }));
  agua.frustumCulled = false; scene.add(agua);
  const charco = new THREE.Mesh(new THREE.CircleGeometry(1, 14), new THREE.MeshStandardMaterial({ color: '#58b4e6', transparent: true, opacity: 0.62, roughness: 0.3, metalness: 0.1, flatShading: true, emissive: '#0d3a55', emissiveIntensity: 0.5 }));
  charco.rotation.x = -Math.PI / 2; charco.position.set(0.62, 0.125, -1.55); scene.add(charco);
  let nivelCharco = 0, tGota = 0, tOnda = 9; const aTipo = new Uint8Array(NA);

  // personajes del interior
  const cliente = persona({ ropa: '#c9573c', pelo: '#4a2c1e', melena: true }); cliente.position.copy(LUGAR.cliente); cliente.rotation.y = -1.0; scene.add(cliente); mundo.cliente = cliente;
  const fontCasa = persona({ ropa: '#2c5aa0', pantalon: '#24487f', gorra: C.verde, movil: false, piel: '#e2b08a' }); fontCasa.position.set(0.45, 0.1, -0.95); fontCasa.rotation.y = Math.PI + 0.5; fontCasa.visible = false; scene.add(fontCasa); mundo.fontCasa = fontCasa;
  { // llave inglesa y caja de herramientas
    const ll = new THREE.Group(); ll.position.set(0, -0.62, 0.05); ll.rotation.x = 1.2; fontCasa.userData.bd.add(ll);
    caja(0.05, 0.42, 0.03, mat('#c7ccd0', { metalness: 0.8, roughness: 0.3 }), 0, 0.1, 0, ll); caja(0.14, 0.1, 0.035, mat('#c7ccd0', { metalness: 0.8, roughness: 0.3 }), 0, 0.33, 0, ll);
    const cj = new THREE.Group(); cj.position.set(1.8, 0.1, -1.3); scene.add(cj); mundo.cajaHerr = cj; cj.visible = false;
    caja(0.6, 0.3, 0.3, mat('#c23b2e', { roughness: 0.4 }), 0, 0.15, 0, cj); caja(0.3, 0.05, 0.05, mat('#222'), 0, 0.36, 0, cj);
  }

  // ---------- hórreo ----------
  {
    const h = new THREE.Group(); h.position.set(-10.5, 0, 1.5); h.rotation.y = 0.25; scene.add(h);
    for (const x of [-1.5, 1.5]) for (const z of [-1.5, 1.5]) {
      cil(0.2, 0.42, 1.7, 4, mPiedra, x, 0.85, z, h).rotation.y = Math.PI / 4;
      cil(0.62, 0.62, 0.12, 8, mPiedra, x, 1.76, z, h);
    }
    caja(4.3, 0.22, 4.3, mMaderaOsc, 0, 1.94, 0, h);
    caja(3.7, 1.9, 3.7, mMadera, 0, 3.0, 0, h);
    for (let i = 0; i < 9; i++) for (const s of [-1, 1]) { caja(0.06, 1.9, 0.05, mMaderaOsc, -1.6 + i * 0.4, 3.0, 1.87 * s, h, false); caja(0.05, 1.9, 0.06, mMaderaOsc, 1.87 * s, 3.0, -1.6 + i * 0.4, h, false); }
    caja(4.7, 0.12, 4.7, mMaderaOsc, 0, 2.1, 0, h); // corredor
    caja(0.8, 1.4, 0.06, mMaderaOsc, 0.3, 2.9, 1.9, h, false);
    const t = malla(new THREE.ConeGeometry(3.75, 2.1, 4), mTeja, 0, 5.0, 0, h); t.rotation.y = Math.PI / 4;
    malla(new THREE.ConeGeometry(0.2, 0.5, 4), mPiedra, 0, 6.2, 0, h);
    for (let i = 0; i < 4; i++) caja(1.1, 0.3, 0.5, mPiedra, 0.3, 0.15 + i * 0.3, 3.6 - i * 0.5, h);
    for (let i = 0; i < 7; i++) esfera(0.1, mat('#e3b23c'), -1.5 + i * 0.32, 2.75 - (i % 2) * 0.12, 1.96, h, 0); // ristra de maíz
    const hal = halo('#ffc978', 5, 1, 0.16); hal.position.set(0, 0.08, 3); h.add(hal);
  }

  // ---------- pueblo ----------
  const colCasa = ['#efe6d2', '#e8d9b8', '#d9c6a0', '#c9d6d8', '#e6c9b5', '#f2efe6', '#d7b98e'];
  function casita(x, z, w, d, h, rot) {
    const g = new THREE.Group(); g.position.set(x, altura(x, z), z); g.rotation.y = rot; scene.add(g);
    caja(w, h, d, mat(colCasa[Math.floor(R() * colCasa.length)]), 0, h / 2, 0, g);
    malla(prisma(w + 0.7, h * 0.45 + 0.9, d + 0.8), R() > 0.5 ? mTeja : mTeja2, 0, h, 0, g);
    caja(0.5, 1.1, 0.5, mPiedra, w * 0.25, h + h * 0.3 + 0.6, -d * 0.15, g);
    caja(0.9, 1.7, 0.08, mMaderaOsc, -w * 0.2, 0.85, d / 2 + 0.02, g, false);
    const n = Math.max(1, Math.round(w / 2.4));
    for (let i = 0; i < n; i++) for (let p = 0; p < (h > 4 ? 2 : 1); p++) {
      const v = new THREE.Mesh(new THREE.PlaneGeometry(0.8, 0.9), R() > 0.3 ? mVentana : mVentanaOff);
      v.position.set(-w / 2 + (w / (n + 1)) * (i + 1) + (p === 0 && i === 0 ? 0.9 : 0), 1.7 + p * 2.3 + (h > 4 ? 0 : 0.2), d / 2 + 0.03); g.add(v);
    }
    const v2 = new THREE.Mesh(new THREE.PlaneGeometry(0.8, 0.9), mVentana); v2.position.set(w / 2 + 0.03, h * 0.55, 0); v2.rotation.y = Math.PI / 2; g.add(v2);
    return g;
  }
  const casas = [[27, 23, 5, 4.5, 3.4, 0.3], [31, 19, 5.5, 5, 5.4, -0.2], [44.5, 25.5, 5, 4.5, 3.6, -0.5], [48, 19, 6, 5, 5.6, -0.3], [38.5, 16.5, 5, 4.5, 3.4, 0.1], [33, 10.5, 5.5, 4.5, 5.2, 0.2],
    [43, 10, 5, 4.5, 3.6, -0.1], [53, 28, 5, 4.5, 3.6, -0.7], [24, 15.5, 4.5, 4, 3.2, 0.5], [43, 41, 5, 4.5, 3.4, 2.9], [51, 43.5, 5.5, 4.5, 5, 3.3], [56, 20, 5, 4.5, 3.4, -0.4], [-30, 22, 5, 4.5, 3.4, 2.6], [-38, 6, 5.5, 4.5, 5, 0.3], [62, 34, 4.5, 4, 3.2, -1]];
  casas.forEach((c) => casita(...c));
  { // iglesia
    const g = new THREE.Group(); g.position.set(40, 0, 3.5); g.rotation.y = -0.15; scene.add(g);
    caja(5.5, 5.5, 10, mat('#e6dfcf'), 0, 2.75, 0, g); const r = malla(prisma(11, 2.6, 6.3), mTeja2, 0, 5.5, 0, g); r.rotation.y = Math.PI / 2;
    caja(3, 10, 3, mat('#ddd5c2'), 0, 5, 6, g); const p = malla(new THREE.ConeGeometry(2.5, 3.4, 4), mTeja, 0, 11.7, 6, g); p.rotation.y = Math.PI / 4;
    const v = new THREE.Mesh(new THREE.PlaneGeometry(0.9, 1.6), mVentana); v.position.set(0, 7.6, 7.52); g.add(v);
    for (const z of [-2.5, 0.5]) { const w = new THREE.Mesh(new THREE.PlaneGeometry(0.8, 2), mVentana); w.position.set(-2.77, 3, z); w.rotation.y = -Math.PI / 2; g.add(w); }
  }
  { // taller del fontanero
    const g = new THREE.Group(); g.position.copy(LUGAR.taller); scene.add(g);
    caja(7.4, 3.6, 5, mat('#ddd6c6'), 0, 1.8, 0, g); malla(prisma(8.2, 1.5, 5.9), mTeja, 0, 3.6, 0, g);
    caja(3.3, 2.6, 0.1, mat('#2a1f18'), -1.5, 1.3, 2.47, g, false);
    const luzT = new THREE.Mesh(new THREE.PlaneGeometry(3.0, 2.4), luz('#ffb45e', 1.25)); luzT.position.set(-1.5, 1.25, 2.53); g.add(luzT);
    for (let i = 0; i < 3; i++) caja(0.9, 0.1, 0.5, mMadera, -2.4 + i * 0.9, 0.8 + i * 0.5, 2.3, g, false);
    caja(1, 2, 0.08, mMaderaOsc, 2.2, 1, 2.52, g, false);
    const rot = placa(lienzo(640, 150, (c, W, H) => {
      c.fillStyle = '#1F5C46'; c.fillRect(0, 0, W, H); c.strokeStyle = '#E9B949'; c.lineWidth = 6; c.strokeRect(8, 8, W - 16, H - 16);
      c.fillStyle = '#F7F7F2'; c.font = `700 76px ${F1}`; c.textAlign = 'center'; c.textBaseline = 'middle'; c.fillText('Fontanería Nalón', W / 2, H / 2 + 4);
    }), 4.2, 0.98, { fog: true, transparent: false, depthWrite: true, color: 0x9a9a9a }); rot.position.set(0, 3.15, 2.56); g.add(rot);
    malla(new THREE.SphereGeometry(0.14, 8, 6), mFarol, 3.2, 2.7, 2.7, g, false);
    const pl = new THREE.PointLight(0xffb060, 34, 20, 1.7); pl.position.set(-2.2, 2.9, 7.5); g.add(pl); mundo.luzTaller = pl;
    const hal = new THREE.Mesh(new THREE.PlaneGeometry(9, 7), mHaloFarol); hal.rotation.x = -Math.PI / 2; hal.position.set(-1, 0.09, 5); g.add(hal);
  }
  // farolas
  {
    const p = new THREE.Vector3(), t = new THREE.Vector3(), mPoste = mat('#2a2f33', { roughness: 0.5 });
    for (let i = 0; i < 26; i++) {
      const u = 0.17 + i * 0.026; CARRETERA.getPointAt(u, p); CARRETERA.getTangentAt(u, t);
      const s = i % 2 ? 1 : -1, x = p.x - t.z * 2.4 * s, z = p.z + t.x * 2.4 * s;
      if (Math.hypot(x - 7.5, z - 11) < 3 || Math.hypot(x - 37, z - 31) < 3) continue;
      // sin farolas delante de las cámaras de s06 y s07
      const seg = (ax, az, bx, bz) => { const k = clamp(((x - ax) * (bx - ax) + (z - az) * (bz - az)) / ((bx - ax) ** 2 + (bz - az) ** 2)); return Math.hypot(x - ax - (bx - ax) * k, z - az - (bz - az) * k); };
      if (seg(27.5, 44.5, 39, 30.5) < 4.2 || seg(21, 27, 14.6, 10) < 4.2) continue;
      cil(0.06, 0.09, 3.6, 6, mPoste, x, 1.8, z, scene);
      malla(new THREE.SphereGeometry(0.17, 8, 6), mFarol, x, 3.68, z, scene, false);
      const h = new THREE.Mesh(new THREE.PlaneGeometry(8, 8), mHaloFarol); h.rotation.x = -Math.PI / 2; h.position.set(x, 0.09 + i * 0.0005, z); scene.add(h);
    }
  }
  // vacas
  for (const [x, z, r] of [[15, -9, 0.6], [19.5, -11, 2.2], [11, -12.5, -1.2]]) {
    const g = new THREE.Group(); g.position.set(x, 0, z); g.rotation.y = r; scene.add(g);
    const b = mat('#f3efe6'), n = mat('#2a2523');
    caja(0.9, 0.85, 1.7, b, 0, 1.05, 0, g); caja(0.92, 0.5, 0.6, n, 0, 1.2, -0.3, g, false); caja(0.5, 0.5, 0.6, b, 0, 1.25, 1.1, g); caja(0.52, 0.25, 0.3, mat('#e7b0a4'), 0, 1.12, 1.33, g, false);
    for (const [lx, lz] of [[-0.3, 0.6], [0.3, 0.6], [-0.3, -0.6], [0.3, -0.6]]) caja(0.18, 0.7, 0.18, lz > 0 ? b : n, lx, 0.35, lz, g);
  }

  // ---------- árboles (instanciados) ----------
  {
    const pts = [];
    const cerca = (x, z) => {
      for (const c of casas) if (Math.hypot(x - c[0], z - c[1]) < 5.5) return true;
      const p = new THREE.Vector3();
      for (let i = 0; i <= 60; i++) { CARRETERA.getPointAt(i / 60, p); if (Math.hypot(x - p.x, z - p.z) < 4.5) return true; }
      return false;
    };
    // a mano, cerca de la casa y el pueblo (sin tapar las cámaras)
    for (const [x, z] of [[-7, -8], [-3, -9.5], [3, -8.5], [7.5, -7], [-15, -4], [-17, 3], [-14, -9], [10, -4], [24, 6], [28, 3], [48, 4], [52, 9], [58, 14], [22, 9], [58, 25], [60, 40], [-22, 6], [-26, 10], [-9, -13], [0, -14], [34, 3], [46, -2], [20, -3], [-20, -12], [64, 22], [58, 49], [-30, 30], [-40, 26], [14, -16], [28, -8], [-36, -6], [66, 6]]) pts.push([x, z, 0.9 + R() * 0.7]);
    let guard = 0;
    while (pts.length < 520 && guard++ < 6000) {
      const x = 14 + (R() - 0.5) * 420, z = (R() - 0.5) * 380 - 10, d = Math.hypot(x - 14, z - 16), h = altura(x, z);
      if (d < 52 || h > 34 || cerca(x, z)) continue;
      if (z > 40 && Math.abs(x - 14) < 60) continue; // pasillo de cámara despejado
      if (ruido(x * 0.03 + 11, z * 0.03) < 0.42) continue; // bosques a manchas
      pts.push([x, z, 0.9 + R() * 1.3]);
    }
    const n = pts.length, d = new THREE.Object3D(), col = new THREE.Color();
    const tron = new THREE.InstancedMesh(new THREE.CylinderGeometry(0.14, 0.22, 1.4, 5), mat('#4a3526'), n);
    const c1 = new THREE.InstancedMesh(new THREE.ConeGeometry(1.25, 2.4, 6), mat('#ffffff'), n);
    const c2 = new THREE.InstancedMesh(new THREE.ConeGeometry(0.9, 2.0, 6), mat('#ffffff'), n);
    const bola = new THREE.InstancedMesh(new THREE.IcosahedronGeometry(1.35, 0), mat('#ffffff'), n);
    pts.forEach(([x, z, s], i) => {
      const y = altura(x, z), con = R() > 0.42, r = R() * 6;
      d.rotation.set(0, r, 0); d.scale.setScalar(s);
      d.position.set(x, y + 0.7 * s, z); d.updateMatrix(); tron.setMatrixAt(i, d.matrix);
      col.set(con ? '#1f5a3e' : '#3a7a44').offsetHSL((R() - 0.5) * 0.04, 0, (R() - 0.5) * 0.08);
      if (con) {
        d.position.y = y + 2.3 * s; d.updateMatrix(); c1.setMatrixAt(i, d.matrix);
        d.position.y = y + 3.6 * s; d.updateMatrix(); c2.setMatrixAt(i, d.matrix);
        d.scale.setScalar(0); d.updateMatrix(); bola.setMatrixAt(i, d.matrix);
      } else {
        d.position.y = y + 2.3 * s; d.scale.set(s, s * 0.9, s); d.updateMatrix(); bola.setMatrixAt(i, d.matrix);
        d.scale.setScalar(0); d.updateMatrix(); c1.setMatrixAt(i, d.matrix); c2.setMatrixAt(i, d.matrix);
      }
      c1.setColorAt(i, col); c2.setColorAt(i, col); bola.setColorAt(i, col);
    });
    for (const m of [tron, c1, c2, bola]) { m.castShadow = true; m.receiveShadow = true; scene.add(m); }
  }

  // ---------- nubes y bancos de niebla ----------
  const nubes = [];
  const mNube = new THREE.MeshStandardMaterial({ color: '#8fa3b5', emissive: '#000000', flatShading: true, transparent: true, opacity: 0.8, roughness: 1, fog: false });
  for (let i = 0; i < 9; i++) {
    const g = new THREE.Group();
    for (let k = 0; k < 5; k++) { const e = new THREE.Mesh(new THREE.IcosahedronGeometry(6 + R() * 6, 0), mNube); e.position.set((k - 2) * 8 + R() * 3, R() * 3, R() * 6); e.scale.y = 0.45; g.add(e); }
    g.position.set(-200 + R() * 430, 62 + R() * 30, -190 + R() * 180); g.userData.v = 0.6 + R() * 0.8; scene.add(g); nubes.push(g);
  }
  const brumas = [];
  for (let i = 0; i < 7; i++) {
    const m = new THREE.MeshBasicMaterial({ map: texPunto(), color: 0x9fb6c6, transparent: true, opacity: 0.1, depthWrite: false, fog: false });
    const b = new THREE.Mesh(new THREE.PlaneGeometry(90, 26), m); b.rotation.x = -Math.PI / 2;
    b.position.set(-60 + R() * 160, 1.2 + R() * 2.5, -40 + R() * 70); b.userData = { v: 0.4 + R() * 0.6, x0: b.position.x }; scene.add(b); brumas.push(b);
  }

  // ---------- lluvia ----------
  const NL = 5200, S = 90, H = 46;
  const lp = new Float32Array(NL * 6), ls = new Float32Array(NL * 2), lt = new Float32Array(NL * 2);
  for (let i = 0; i < NL; i++) {
    const x = R() * S, y = R() * H, z = R() * S, s = R();
    lp.set([x, y, z, x, y, z], i * 6); ls.set([s, s], i * 2); lt.set([0, 1], i * 2);
  }
  const gl = new THREE.BufferGeometry();
  gl.setAttribute('position', new THREE.BufferAttribute(lp, 3)); gl.setAttribute('aS', new THREE.BufferAttribute(ls, 1)); gl.setAttribute('aT', new THREE.BufferAttribute(lt, 1));
  const lluvia = new THREE.LineSegments(gl, new THREE.ShaderMaterial({
    transparent: true, depthWrite: false,
    uniforms: { uT: { value: 0 }, uC: { value: new THREE.Vector3() }, uOp: { value: 1 }, uCol: { value: new THREE.Color(0.62, 0.78, 0.95) } },
    vertexShader: `uniform float uT; uniform vec3 uC; attribute float aS, aT; varying float vA;
      void main(){ vec3 p = position;
        p.y = mod(p.y - uT * (26.0 + aS * 14.0), ${H.toFixed(1)});
        p.xz = mod(p.xz - uC.xz + ${(S / 2).toFixed(1)}, ${S.toFixed(1)}) - ${(S / 2).toFixed(1)} + uC.xz;
        p.y += aT * (0.7 + aS * 0.5); p.x += aT * 0.09;
        float dentro = step(abs(p.x), 4.9) * step(-3.3, p.z) * step(p.z, 4.5) * step(p.y, 8.5);
        vec4 mv = modelViewMatrix * vec4(p, 1.0);
        vA = (1.0 - dentro) * (0.25 + 0.5 * aS) * smoothstep(1.0, 6.0, -mv.z) * (1.0 - smoothstep(40.0, 60.0, -mv.z));
        gl_Position = projectionMatrix * mv; }`,
    fragmentShader: 'uniform float uOp; uniform vec3 uCol; varying float vA; void main(){ gl_FragColor = vec4(uCol, vA * uOp); }',
  }));
  lluvia.frustumCulled = false; lluvia.renderOrder = 3; scene.add(lluvia);

  // ---------- pájaros al amanecer ----------
  const pajaros = [];
  const mPaj = new THREE.MeshBasicMaterial({ color: 0x1b2326, side: THREE.DoubleSide, transparent: true });
  for (let i = 0; i < 7; i++) {
    const g = new THREE.Group();
    for (const s of [-1, 1]) { const a = new THREE.Mesh(new THREE.PlaneGeometry(0.9, 0.28), mPaj); a.geometry.translate(0.45, 0, 0); a.scale.x = s; g.add(a); }
    g.userData = { f: R() * 6, r: 26 + R() * 14, h: 15 + R() * 8, v: 0.1 + R() * 0.05 }; scene.add(g); pajaros.push(g);
  }

  // ---------- furgoneta y fontanero del taller ----------
  const luzEsc = new THREE.PointLight(0xffe2b8, 0, 34, 1.6); scene.add(luzEsc); mundo.luzEscena = luzEsc;
  const furgo = furgoneta(); scene.add(furgo); mundo.furgo = furgo;
  const fontanero = persona({ ropa: '#2c5aa0', pantalon: '#24487f', gorra: C.verde, piel: '#e2b08a' }); fontanero.position.set(35.4, 0.05, 31.2); fontanero.rotation.y = -0.75; scene.add(fontanero); mundo.fontanero = fontanero;
  const _p = new THREE.Vector3(), _t = new THREE.Vector3();
  mundo.ponerFurgo = (u) => {
    RUTA.getPointAt(clamp(u), _p); RUTA.getTangentAt(clamp(u), _t);
    furgo.position.set(_p.x, 0.02, _p.z); furgo.rotation.y = Math.atan2(_t.x, _t.z);
  };
  mundo.ponerFurgo(0);

  // ---------- entorno: noche ↔ amanecer ----------
  const N = { alto: new THREE.Color('#040a17'), hor: new THREE.Color('#16304a'), niebla: new THREE.Color('#0e1f2c'), hs: new THREE.Color('#3f5f95'), hg: new THREE.Color('#0d1c16'), dir: new THREE.Color('#8fb0ff'), sol: new THREE.Color('#000000'), nube: new THREE.Color('#33465a') };
  const D = { alto: new THREE.Color('#4f8fd6'), hor: new THREE.Color('#ffc493'), niebla: new THREE.Color('#f3cfae'), hs: new THREE.Color('#cfe2ff'), hg: new THREE.Color('#5d6b45'), dir: new THREE.Color('#ffd3a1'), sol: new THREE.Color('#ff9a52'), nube: new THREE.Color('#ffe6da') };
  const pN = new THREE.Vector3(-34, 62, 44), pD = new THREE.Vector3(84, 36, 52);
  const cV = new THREE.Color('#ffc56a'), cF = new THREE.Color('#ffd89a');

  mundo.actualizar = (T, dt, env, camara, objetivo) => {
    const a = env.amanecer, a2 = a * a * (3 - 2 * a);
    const u = cielo.material.uniforms;
    u.uAlto.value.lerpColors(N.alto, D.alto, a2); u.uHor.value.lerpColors(N.hor, D.hor, a2); u.uSolCol.value.lerpColors(N.sol, D.sol, a2);
    scene.fog.color.lerpColors(N.niebla, D.niebla, a2); scene.fog.density = env.niebla;
    hemi.color.lerpColors(N.hs, D.hs, a2); hemi.groundColor.lerpColors(N.hg, D.hg, a2); hemi.intensity = lerp(0.95, 1.15, a2);
    dir.color.lerpColors(N.dir, D.dir, a2); dir.intensity = lerp(2.1, 3.0, a2);
    dir.position.lerpVectors(pN, pD, a2).add(dir.target.position);
    cielo.position.copy(camara.position); estrellas.position.copy(camara.position);
    estrellas.material.opacity = (1 - a2) * 0.9;
    lunaM.opacity = 1 - a2; luna.visible = a2 < 0.98;
    sol.material.opacity = a2; sol.visible = a2 > 0.02; sol.position.y = lerp(20, 105, a2);
    mVentana.color.copy(cV).multiplyScalar(lerp(1.7, 0.75, a2)); mFarol.color.copy(cF).multiplyScalar(lerp(4, 0.4, a2)); mHaloFarol.opacity = 0.34 * (1 - a2);
    mundo.cristal.color.setRGB(lerp(0.03, 1.3, a2), lerp(0.07, 0.95, a2), lerp(0.16, 0.7, a2));
    mNube.color.lerpColors(N.nube, D.nube, a2); mNube.emissive.copy(mNube.color).multiplyScalar(lerp(0.15, 0.6, a2));
    mundo.luzInterior.intensity = lerp(26, 14, a2);
    mundo.luzTaller.intensity = lerp(34, 5, a2);
    mundo.luzFrente.intensity = (1 - env.pared) * 30;
    furgo.userData.haz.material.opacity = 0.12 * (1 - a2); furgo.userData.charco.material.opacity = 0.3 * (1 - a2);

    // fachada
    const op = env.pared;
    mundo.frente.visible = op > 0.02;
    for (const m of paredMats) { m.opacity = op; m.depthWrite = op > 0.9; }

    // lluvia
    lluvia.visible = env.lluvia > 0.01;
    lluvia.material.uniforms.uT.value = T; lluvia.material.uniforms.uOp.value = env.lluvia * lerp(1, 0.6, a2);
    lluvia.material.uniforms.uC.value.copy(camara.position).lerp(objetivo, 0.35);

    // humo
    humo.forEach((h, i) => {
      const k = (T * 0.11 + i / humo.length) % 1;
      h.position.set(2.6 + Math.sin(k * 5 + i) * 0.5 + k * 2.2, 8.9 + k * 5.5, -1.3 + Math.cos(k * 4 + i) * 0.4);
      h.scale.setScalar(0.5 + k * 1.7); h.material.opacity = 0.42 * Math.sin(k * Math.PI); h.rotation.y = T * 0.3 + i;
    });
    nubes.forEach((n) => { n.position.x += n.userData.v * dt; if (n.position.x > 240) n.position.x = -210; });
    brumas.forEach((b, i) => { b.position.x = b.userData.x0 + Math.sin(T * 0.05 * b.userData.v + i) * 22; b.material.opacity = lerp(0.1, 0.16, a2) * (0.7 + 0.3 * Math.sin(T * 0.2 + i)); b.material.color.setRGB(lerp(0.5, 1, a2), lerp(0.62, 0.86, a2), lerp(0.72, 0.74, a2)); });
    mPaj.opacity = a2; pajaros.forEach((p, i) => {
      p.visible = a2 > 0.05; const d = p.userData, an = T * d.v + d.f;
      p.position.set(8 + Math.cos(an) * d.r, d.h + Math.sin(T * 0.7 + i) * 0.8, -6 + Math.sin(an) * d.r * 0.7);
      p.rotation.y = -an; const al = Math.sin(T * 7 + i * 2) * 0.6; p.children[0].rotation.z = al; p.children[1].rotation.z = -al;
    });

    // goteo: las gotas caen del tubo al cubo y salpican
    const f = env.fuga, o = LUGAR.fuga, SUP = 0.36;
    tGota -= dt;
    const nace = (x, y, z, vx, vy, vz, tipo) => { for (let i = 0; i < NA; i++) if (aPos[i * 3 + 1] < -5) { aPos.set([x, y, z], i * 3); aVel.set([vx, vy, vz], i * 3); aTipo[i] = tipo; return; } };
    if (f > 0.3 && tGota <= 0) { tGota = 0.16 + Math.random() * 0.2; nace(o.x + (Math.random() - 0.5) * 0.03, o.y, o.z + 0.04, 0, -0.2, 0, 0); }
    for (let i = 0; i < NA; i++) {
      const k = i * 3; if (aPos[k + 1] < -5) continue;
      aVel[k + 1] -= 9.5 * dt; aPos[k] += aVel[k] * dt; aPos[k + 1] += aVel[k + 1] * dt; aPos[k + 2] += aVel[k + 2] * dt;
      if (aPos[k + 1] < SUP && aVel[k + 1] < 0) {
        if (aTipo[i] === 0) { tOnda = 0; for (let j = 0; j < 3; j++) { const an = Math.random() * 6.28, v = 0.25 + Math.random() * 0.35; nace(aPos[k], SUP + 0.01, aPos[k + 2], Math.cos(an) * v, 0.9 + Math.random() * 0.8, Math.sin(an) * v, 1); } }
        aPos[k + 1] = -20;
      }
    }
    gAgua.attributes.position.needsUpdate = true;
    tOnda += dt;
    mundo.ondasCubo.forEach((a, i) => { const q = clamp(tOnda / 0.5 - i * 0.35); a.scale.setScalar(0.03 + q * 0.19); a.material.opacity = (1 - q) * 0.9 * (q > 0 ? 1 : 0); });
    nivelCharco += ((f > 0.3 ? 1 : 0) - nivelCharco) * Math.min(1, dt * (f > 0.3 ? 0.35 : 0.16));
    if (env.charcoYa != null) nivelCharco = env.charcoYa;
    charco.visible = nivelCharco > 0.01;
    charco.scale.set(nivelCharco * 0.62 * (1 + Math.sin(T * 1.3) * 0.02), nivelCharco * 0.42 * (1 + Math.cos(T * 1.1) * 0.02), 1);
    mundo.luzAgua.intensity = f * (1.6 + Math.sin(T * 9) * 0.3);
    for (const h of mundo.derrames) h.material.opacity = 0.22 * (1 - a2);
    mundo.hazSol.material.opacity = a2 * (1 - env.pared) * (0.5 + Math.sin(T * 0.7) * 0.06);
    mundo.nivelCharco = nivelCharco;
  };
  return mundo;
}
