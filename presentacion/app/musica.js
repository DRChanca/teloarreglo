// Banda sonora ambiental generativa (WebAudio, sin archivos): pads suaves y notas de piano que cambian
// de ánimo con las escenas y crecen en el cierre. Desactivada por defecto; se alterna con la tecla M.
const hz = (m) => 440 * Math.pow(2, (m - 69) / 12);
const ACORDES = {
  lluvia: [[57, 60, 64, 67], [53, 57, 60, 64]],                                     // Am7 · Fmaj7
  idea: [[60, 64, 67, 71], [57, 60, 64, 67], [53, 57, 60, 64], [55, 59, 62, 67]],   // Cmaj7 · Am7 · Fmaj7 · G
  alba: [[53, 57, 60, 64], [60, 64, 67, 71], [55, 59, 62, 67], [57, 60, 64, 67]],   // Fmaj7 · Cmaj7 · G · Am7
  final: [[53, 57, 60, 65], [55, 59, 62, 67], [57, 60, 64, 69], [60, 64, 67, 72]],  // F · G · Am · C, ascendente
};
const ANIMO = (i) => (i <= 2 ? 'lluvia' : i <= 8 ? 'idea' : i <= 12 ? 'alba' : 'final');
const NIVEL = { lluvia: { notas: 2, pad: 0.5, bajo: 0, brillo: 700 }, idea: { notas: 3, pad: 0.6, bajo: 0, brillo: 1000 }, alba: { notas: 4, pad: 0.7, bajo: 0.5, brillo: 1500 }, final: { notas: 6, pad: 0.95, bajo: 0.8, brillo: 2400 } };
const COMPAS = 4.8;

export function crearMusica() {
  let ctx = null, salida, reverb, filtro, activa = false, escena = 0, sig = 0, compas = 0, reloj = null;

  function montar() {
    ctx = new (window.AudioContext || window.webkitAudioContext)();
    salida = ctx.createGain(); salida.gain.value = 0; salida.connect(ctx.destination);
    filtro = ctx.createBiquadFilter(); filtro.type = 'lowpass'; filtro.frequency.value = 900; filtro.Q.value = 0.4; filtro.connect(salida);
    // reverberación: ruido que decae
    const n = ctx.sampleRate * 3.2, buf = ctx.createBuffer(2, n, ctx.sampleRate);
    for (let c = 0; c < 2; c++) { const d = buf.getChannelData(c); for (let i = 0; i < n; i++) d[i] = (Math.random() * 2 - 1) * Math.pow(1 - i / n, 2.6); }
    reverb = ctx.createConvolver(); reverb.buffer = buf;
    const gr = ctx.createGain(); gr.gain.value = 0.55; reverb.connect(gr); gr.connect(salida);
  }
  function voz(tipo, f, t, dur, vol, ataque, destino, desafina = 0) {
    const o = ctx.createOscillator(), g = ctx.createGain();
    o.type = tipo; o.frequency.value = f; o.detune.value = desafina;
    g.gain.setValueAtTime(0.0001, t); g.gain.linearRampToValueAtTime(vol, t + ataque); g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    o.connect(g); g.connect(destino); o.start(t); o.stop(t + dur + 0.1);
  }
  function programar(t) {
    const animo = ANIMO(escena), ac = ACORDES[animo][compas % ACORDES[animo].length], n = NIVEL[animo];
    filtro.frequency.setTargetAtTime(n.brillo, t, 2);
    // pad: dos voces desafinadas por nota, con ataque lento
    for (const m of ac) { voz('sine', hz(m - 12), t, COMPAS * 1.5, 0.05 * n.pad, 1.8, filtro, -6); voz('triangle', hz(m), t, COMPAS * 1.5, 0.022 * n.pad, 2.2, filtro, 7); }
    if (n.bajo) voz('sine', hz(ac[0] - 24), t, COMPAS * 1.2, 0.09 * n.bajo, 0.6, filtro);
    // piano: notas del acorde en corcheas sueltas
    for (let k = 0; k < n.notas; k++) {
      const m = ac[Math.floor(Math.random() * ac.length)] + (Math.random() < 0.55 ? 12 : animo === 'final' ? 24 : 0);
      const tt = t + Math.floor(Math.random() * 8) * (COMPAS / 8) + 0.02, v = 0.035 + Math.random() * 0.03;
      voz('triangle', hz(m), tt, 2.6, v, 0.012, reverb); voz('sine', hz(m) * 2, tt, 1.2, v * 0.35, 0.008, reverb); voz('sine', hz(m), tt, 2.2, v * 0.6, 0.012, filtro);
    }
    compas++;
  }
  function tic() { if (!activa) return; while (sig < ctx.currentTime + 0.6) { programar(Math.max(sig, ctx.currentTime + 0.05)); sig = Math.max(sig, ctx.currentTime) + COMPAS; } }

  return {
    alternar() {
      if (!ctx) montar();
      activa = !activa; ctx.resume();
      salida.gain.cancelScheduledValues(ctx.currentTime); salida.gain.setTargetAtTime(activa ? 0.5 : 0, ctx.currentTime, activa ? 1.2 : 0.4);
      if (activa) { sig = ctx.currentTime + 0.1; reloj = setInterval(tic, 150); tic(); } else clearInterval(reloj);
      return activa;
    },
    escena(i) { escena = i; },
    get activa() { return activa; },
  };
}
