import { strict as assert } from 'node:assert';
import { test } from 'node:test';
import type { WalletResponse } from '../src/api/contracts';
import { fetchTransport } from '../src/api/http';
import { voiceAudioPart, voiceParseRequest } from '../src/voice/api';
import { inspectWave, maxWaveBytes } from '../src/voice/wave';
import { pcmWave } from './voice-fixture';
import { installFormDataPatch } from '../node_modules/expo/src/winter/FormData';
import { convertFormDataAsync } from '../node_modules/expo/src/winter/fetch/convertFormData';

test('Expo SDK multipart encoder can serialize the app audio part as WAV bytes', async () => {
  class ReactNativeFormData { _parts: [string, unknown][] = []; }
  const standard = globalThis.FormData;
  const native = ReactNativeFormData as unknown as typeof FormData;
  installFormDataPatch(native);
  globalThis.FormData = native;
  try {
    const samples = pcmWave(5);
    const file = { uri: 'file:///private-recording.wav', ...inspectWave(samples) };
    const request = voiceParseRequest(file, undefined, () => true, new AbortController().signal,
      voiceAudioPart(file.bytes, async () => samples));
    let uploads = 0;
    const transport = fetchTransport('http://localhost:8081', undefined, async (_url, init) => {
      uploads++;
      const { body } = await convertFormDataAsync(init.body as FormData, 'fixed-test-boundary');
      const encoded = Buffer.from(body);
      assert.match(encoded.toString('ascii'), /name="audio"; filename="audio\.wav"\r\ncontent-type: audio\/wav\r\n/i);
      assert.ok(encoded.includes(samples));
      assert.ok(!encoded.includes('private-recording'));
      return new Response('{}');
    });
    await transport(request);
    assert.equal(uploads, 1);
  } finally {
    globalThis.FormData = standard;
  }
});

test('parse creates fresh multipart with runtime boundary, file part and only an explicit open wallet hint', async t => {
  const data = pcmWave(), file = { uri: 'file:///voice.wav', ...inspectWave(data) };
  const signal = new AbortController().signal;
  const wav = new Blob([data], { type: 'audio/wav' });
  const transport = fetchTransport('http://localhost:8081');
  const requests: Request[] = [];
  t.mock.method(globalThis, 'fetch', (url: string, init: RequestInit) => {
    requests.push(new Request(url, init));
    return Promise.resolve(new Response('{"transcript":"Ăn trưa"}'));
  });
  const without = voiceParseRequest(file, undefined, () => true, signal, wav);
  assert.notEqual(without.multipart!.body(), without.multipart!.body());
  await transport(without, 'test');
  await transport(voiceParseRequest(file, { id: '1', closedAt: null } as WalletResponse, () => true, signal, wav), 'test');
  for (const [i, request] of requests.entries()) {
    const form = await request.formData() as unknown as { keys(): Iterable<string>; get(name: string): File | string | null };
    assert.match(request.headers.get('Content-Type') ?? '', /^multipart\/form-data; boundary=/);
    assert.equal(request.headers.get('Authorization'), 'Bearer test');
    assert.equal(request.headers.has('Idempotency-Key'), false);
    assert.equal(request.url, 'http://localhost:8081/api/v1/voice/parse');
    assert.deepEqual([...form.keys()], i === 0 ? ['audio'] : ['audio', 'walletId']);
    assert.equal((form.get('audio') as File).name, 'audio.wav');
    assert.equal((form.get('audio') as File).type, 'audio/wav');
    assert.equal((form.get('audio') as File).size, file.bytes);
  }
  assert.throws(() => voiceParseRequest({ ...file, bytes: maxWaveBytes + 1 }, undefined, () => true, signal, wav));
  assert.throws(() => voiceParseRequest(file, { id: '1', closedAt: '2024-01-01' } as WalletResponse, () => true, signal, wav));
});
