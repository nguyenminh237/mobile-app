import { strict as assert } from 'node:assert';
import { test } from 'node:test';
import type { VoiceDraft } from '../src/api/contracts';
import { ClientError } from '../src/api/errors';
import { VoiceAnalysis } from '../src/voice/analysis';
import { voiceParseRequest } from '../src/voice/api';
import { inspectWave } from '../src/voice/wave';
import { ledgerSession, uuid } from './ledger-fixture';
import { json, tokens } from './helpers';
import { pcmWave } from './voice-fixture';
import { voiceScope } from '../src/voice/voice-scope';

const file = { uri: 'file:///test.wav', ...inspectWave(pcmWave(10)) };
const draft: VoiceDraft = { draftId: uuid, transcript: 'Âm thanh thử', transaction: null, transfer: null,
  actionType: 'UNKNOWN', status: 'NEEDS_INPUT', missingFields: ['actionType'], warnings: [] };

test('cancel a voice request waiting for refresh and prevent credential replay', async () => {
  let replay = 0, release!: (response: Response) => void, refresh!: () => void;
  const waiting = new Promise<void>(r => { refresh = r; });
  const rotation = new Promise<Response>(r => { release = r; });
  const session = await ledgerSession(async request => {
    if (request.operation === 'refresh') { refresh(); return rotation; }
    assert.equal(request.operation, 'parseVoice');
    replay++;
    return json({ code: 'TOKEN_EXPIRED', message: 'expired' }, 401);
  });
  const controller = new AbortController();
  const upload = session.request(voiceParseRequest(file, undefined, () => true, controller.signal,
    new Blob([pcmWave(10)], { type: 'audio/wav' })));
  await waiting;
  controller.abort();
  release(json(tokens('updated')));
  await assert.rejects(upload, ClientError);
  assert.equal(replay, 1);
});

test('voice retries only after a user action, discards invalid or accepted WAV and ignores late drafts', async t => {
  const clock = t.mock.method(Date, 'now', () => 1000);
  const dropped: string[] = [];
  let attempt = 0;
  const analysis = new VoiceAnalysis(async () => {
    attempt++;
    if (attempt === 1) throw new ClientError('api', '', 429, undefined, 5);
    return draft;
  }, wav => { dropped.push(wav.uri); });
  await analysis.send(file, undefined, () => true);
  await analysis.send(file, undefined, () => true);
  assert.equal(attempt, 1);
  assert.equal(analysis.snapshot().retryAt, 6000);
  clock.mock.mockImplementation(() => 6001);
  await analysis.send(file, undefined, () => true);
  assert.equal(analysis.snapshot().draft, draft);
  assert.deepEqual(dropped, [file.uri]);
  let complete!: (draft: VoiceDraft) => void;
  const response = new Promise<VoiceDraft>(r => { complete = r; });
  const delayed = new VoiceAnalysis(() => response, wav => { dropped.push(wav.uri); });
  const pending = delayed.send(file, undefined, () => true);
  delayed.cancel();
  complete(draft);
  await pending;
  assert.equal(delayed.snapshot().draft, undefined);
  const invalid = new VoiceAnalysis(async () => { throw new ClientError('api', '', 415); }, wav => { dropped.push(wav.uri); });
  await invalid.send(file, undefined, () => true);
  assert.equal(dropped.length, 2);
});

test('a live upload replays once with a fresh body after token rotation', async () => {
  const forms: FormData[] = [], seen: (string | undefined)[] = [];
  const session = await ledgerSession(async (request, bearer) => {
    if (request.operation === 'refresh') return json(tokens('new-access'));
    assert.equal(request.operation, 'parseVoice');
    forms.push(request.multipart!.body());
    seen.push(bearer);
    return forms.length === 1 ? json({ code: 'TOKEN_EXPIRED', message: 'expired' }, 401) : json(draft);
  });
  const result = await session.request(voiceParseRequest(file, undefined, () => true, new AbortController().signal,
    new Blob([pcmWave(10)], { type: 'audio/wav' })));
  assert.deepEqual(result, draft);
  assert.notEqual(forms[0], forms[1]);
  assert.deepEqual(seen, ['access', 'new-access']);
});

test('a result from owner A cannot publish after logout, including an error from the old upload', async () => {
  let settle!: () => void;
  const delayed = new Promise<void>(resolve => { settle = resolve; });
  const session = await ledgerSession(async () => json(undefined, 204));
  const opened = voiceScope(session, 'http://localhost:8081', () => true);
  const analysis = new VoiceAnalysis(async () => { await delayed; throw new ClientError('api', '', 502); },
    () => { throw new Error('an old request must not delete a new recording'); });
  const upload = analysis.send(file, undefined, opened.current);
  await session.logout();
  analysis.cancel();
  const other = await ledgerSession(async () => json(undefined, 204), undefined, '2');
  assert.equal(voiceScope(other, opened.origin, () => true).owner, '2');
  settle();
  await upload;
  assert.deepEqual(analysis.snapshot(), { busy: false });
});

test('each provider failure is recoverable in the app and invalid audio is discarded', async () => {
  for (const status of [400, 403, 404, 413, 415, 422, 429, 500, 502, 503, 504]) {
    let removed = 0;
    const analysis = new VoiceAnalysis(async () => { throw new ClientError('api', '', status); }, () => { removed++; });
    await analysis.send(file, undefined, () => true);
    assert.ok(analysis.snapshot().message);
    assert.equal(analysis.snapshot().draft, undefined);
    assert.equal(removed, [400, 413, 415].includes(status) ? 1 : 0);
  }
});
