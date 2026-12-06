// Original synthesized audio. No network or third-party recordings.
import fs from 'node:fs';
const dir = new URL('./app/src/main/assets/', import.meta.url);
fs.mkdirSync(dir, { recursive: true });
const rate = 48000;
function wav(name, seconds, sample) {
  const n = rate * seconds, b = Buffer.alloc(44 + n * 2);
  b.write('RIFF'); b.writeUInt32LE(b.length - 8, 4); b.write('WAVEfmt ', 8);
  b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22);
  b.writeUInt32LE(rate, 24); b.writeUInt32LE(rate * 2, 28); b.writeUInt16LE(2, 32); b.writeUInt16LE(16, 34);
  b.write('data', 36); b.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) b.writeInt16LE(Math.round(Math.max(-1, Math.min(1, sample(i / rate))) * 32767), 44 + i * 2);
  fs.writeFileSync(new URL(name, dir), b);
}
wav('frequency-check.wav', 15, t => {
  const stage = Math.floor(t / 5), local = t % 5;
  const env = Math.min(1, local / .03, (4.5 - local) / .04);
  return local >= 4.5 ? 0 : .22 * Math.max(0, env) * Math.sin(2 * Math.PI * [100, 750, 6000][stage] * t);
});
wav('orbit.wav', 32, t => {
  const beat = t * 2, phase = beat % 1, step = Math.floor(beat);
  const notes = [261.63, 329.63, 392, 493.88, 440, 392, 329.63, 293.66];
  const lead = .12 * Math.sin(2 * Math.PI * notes[step % 8] * t) * Math.exp(-phase * 5) * Math.min(1, phase * 100);
  const bass = .13 * Math.sin(2 * Math.PI * [65.41, 65.41, 55, 49][Math.floor(t / 8)] * t) * Math.exp(-phase * 3);
  const kick = .18 * Math.sin(2 * Math.PI * (55 * phase + 9 * (1 - Math.exp(-phase * 30)))) * Math.exp(-phase * 18);
  const hatPhase = (beat * 2) % 1;
  const hat = .026 * (Math.sin(2 * Math.PI * 6200 * t) + Math.sin(2 * Math.PI * 8900 * t)) * Math.exp(-hatPhase * 35);
  return (lead + bass + kick + hat) * Math.min(1, t, (32 - t) / 2);
});
console.log('Generated original demo and 3-band verification audio.');
