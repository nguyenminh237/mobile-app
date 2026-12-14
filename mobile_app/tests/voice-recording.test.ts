import { strict as assert } from 'node:assert';
import { test } from 'node:test';
import { Recording, type Capture, type RecordingPorts } from '../src/voice/recording';
import { inspectWave } from '../src/voice/wave';
import { pcmWave } from './voice-fixture';

function setup(overrides: Partial<RecordingPorts> = {}) {
  const closed: boolean[] = [], discarded: string[] = [];
  const ports: RecordingPorts = {
    permission: async () => ({ granted: true, canAskAgain: true }),
    request: async () => ({ granted: true, canAskAgain: true }),
    next: () => 'test.wav',
    capture: async () => ({ close: async keep => { closed.push(keep); } }),
    check: async uri => ({ uri, ...inspectWave(pcmWave()) }),
    discard: uri => { discarded.push(uri); },
    ...overrides,
  };
  return { recording: new Recording(ports), closed, discarded };
}

test('checks permission on entry and requests only after the record action', async () => {
  let requested = 0;
  const { recording } = setup({ permission: async () => ({ granted: false, canAskAgain: requested === 0 }),
    request: async () => { requested++; return { granted: false, canAskAgain: false }; } });
  await recording.refreshPermission(() => true);
  assert.equal(requested, 0);
  await recording.start(() => true);
  assert.equal(requested, 1);
  assert.deepEqual(recording.snapshot().permission, { granted: false, canAskAgain: false });
  await recording.start(() => true);
  assert.equal(requested, 1);
});

test('cancel during finalization closes once and prevents late WAV publication', async () => {
  let resolve!: () => void, called = 0;
  const opened = new Promise<void>(r => { resolve = r; });
  const { recording, discarded } = setup({ capture: async () => ({ close: async () => { called++; await opened; } }) });
  await recording.start(() => true);
  const stopping = recording.stop();
  await Promise.resolve();
  const cancel = recording.cancel();
  resolve();
  await Promise.all([stopping, cancel]);
  assert.equal(called, 1);
  assert.equal(recording.snapshot().file, undefined);
  assert.deepEqual(discarded, ['test.wav']);
});

test('a late native open after interruption releases the microphone and discards its own file', async () => {
  let resolve!: (capture: Capture) => void, entered!: () => void;
  const started = new Promise<void>(r => { entered = r; });
  const opened = new Promise<Capture>(r => { resolve = r; });
  const { recording, discarded } = setup({ capture: async () => { entered(); return opened; } });
  const starting = recording.start(() => true);
  await started;
  const stopped = recording.interrupt();
  const closed: boolean[] = [];
  resolve({ close: async keep => { closed.push(keep); } });
  await Promise.all([starting, stopped]);
  assert.deepEqual(closed, [false]);
  assert.deepEqual(discarded, ['test.wav']);
  assert.equal(recording.snapshot().phase, 'error');
});

test('validated output waits for explicit send and failed close discards the file', async () => {
  const success = setup();
  await success.recording.start(() => true);
  await success.recording.stop();
  assert.equal(success.recording.snapshot().file?.frames, 16_000);
  await success.recording.cancel();
  assert.deepEqual(success.discarded, ['test.wav']);
  const failure = setup({ capture: async () => ({ close: async () => { throw new Error('native'); } }) });
  await failure.recording.start(() => true);
  await failure.recording.stop();
  assert.equal(failure.recording.snapshot().phase, 'error');
  assert.deepEqual(failure.discarded, ['test.wav']);
});

test('automatically stops before thirty seconds and interrupted PCM delivery discards a take', async t => {
  t.mock.timers.enable({ apis: ['setInterval', 'Date'], now: 0 });
  let buffer!: () => void, close!: () => void, checked!: () => void;
  const closed = new Promise<void>(resolve => { close = resolve; });
  const validated = new Promise<void>(resolve => { checked = resolve; });
  const { recording, discarded } = setup({
    capture: async (_uri, activity) => {
      buffer = activity;
      return { close: async () => { close(); } };
    },
    check: async uri => { checked(); return { uri, ...inspectWave(pcmWave(471_999)) }; },
  });
  await recording.start(() => true);
  for (let seconds = 0; seconds < 29; seconds++) {
    buffer();
    t.mock.timers.tick(1000);
  }
  assert.equal(recording.snapshot().phase, 'recording');
  buffer();
  t.mock.timers.tick(500);
  await Promise.all([closed, validated]);
  assert.equal(recording.snapshot().phase, 'recorded');
  await recording.cancel();
  await recording.start(() => true);
  t.mock.timers.tick(2200);
  assert.equal(recording.snapshot().phase, 'error');
  await recording.cancel();
  assert.deepEqual(discarded, ['test.wav', 'test.wav']);
});
