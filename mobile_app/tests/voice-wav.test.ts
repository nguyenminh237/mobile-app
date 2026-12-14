import { strict as assert } from 'node:assert';
import { test } from 'node:test';
import { fitWave, inspectWave, maxWaveBytes } from '../src/voice/wave';
import { pcmWave } from './voice-fixture';

test('WAV duration follows actual mono PCM frames, including both sides of the 30-second boundary', () => {
  const exact = pcmWave(480_000), long = pcmWave(480_001);
  long[44] = 99;
  assert.equal(inspectWave(exact).frames, 480_000);
  assert.equal(inspectWave(exact).seconds, 30);
  assert.throws(() => inspectWave(long));
  const fitted = fitWave(long);
  assert.equal(inspectWave(fitted).bytes, exact.length);
  assert.equal(fitted[44], 99);
  assert.notEqual(new DataView(fitted.buffer).getUint32(4, true), long.length - 8);
});

test('rejects empty, inconsistent, truncated, odd and mismatched WAV data', () => {
  assert.throws(() => inspectWave(pcmWave(0)));
  assert.throws(() => inspectWave(new Uint8Array(maxWaveBytes + 1)));
  for (const [offset, value] of [[4, 2], [16, 0xffffffff], [20, 3], [24, 48_000], [40, 1], [40, 0xffffffff]]) {
    const wav = pcmWave(2);
    new DataView(wav.buffer).setUint32(offset, value, true);
    assert.throws(() => inspectWave(wav));
  }
  assert.throws(() => fitWave(pcmWave(2).slice(0, 45)));
});

test('walks padded chunks and preserves chunks after data when fitting a valid WAV', () => {
  const wav = pcmWave(480_001);
  const extended = new Uint8Array(wav.length + 20);
  extended.set(wav.subarray(0, 12));
  const ancillary = Uint8Array.of(74, 85, 78, 75, 1, 0, 0, 0, 7, 0);
  extended.set(ancillary, 12);
  extended.set(wav.subarray(12), 22);
  extended.set(ancillary, extended.length - 10);
  new DataView(extended.buffer).setUint32(4, extended.length - 8, true);
  const fitted = fitWave(extended);
  assert.equal(inspectWave(fitted).frames, 480_000);
  assert.deepEqual(fitted.slice(-10), ancillary);
});
