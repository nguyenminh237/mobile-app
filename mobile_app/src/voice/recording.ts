import type { inspectWave } from './wave';

export type VoiceFile = Readonly<{ uri: string } & ReturnType<typeof inspectWave>>;
type Permission = { granted: boolean; canAskAgain: boolean };
export type Capture = { close(keep: boolean): Promise<void> };
export type RecordingPorts = {
  permission(): Promise<Permission>;
  request(): Promise<Permission>;
  next(): string;
  capture(uri: string, activity: () => void, interrupted: () => void): Promise<Capture>;
  check(uri: string): Promise<VoiceFile>;
  discard(uri: string): void;
};
type Snapshot = {
  phase: 'idle' | 'permission' | 'opening' | 'recording' | 'closing' | 'recorded' | 'cancelled' | 'error';
  permission?: Permission;
  seconds: number;
  file?: VoiceFile;
  message?: string;
};
type Take = {
  current: () => boolean;
  uri?: string;
  capture?: Capture;
  lastBuffer: number;
};

export class Recording {
  private state: Snapshot = { phase: 'idle', seconds: 0 };
  private listeners = new Set<() => void>();
  private take?: Take;
  private timer?: ReturnType<typeof setInterval>;
  private queue = Promise.resolve();

  constructor(private ports: RecordingPorts) {}
  snapshot = () => this.state;
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => { this.listeners.delete(listener); };
  };

  private publish(change: Partial<Snapshot>) {
    this.state = { ...this.state, ...change };
    this.listeners.forEach(listener => listener());
  }

  private enqueue(action: () => Promise<void>) {
    const next = this.queue.then(action);
    this.queue = next.catch(() => {});
    return next;
  }

  async refreshPermission(current: () => boolean) {
    try {
      const permission = await this.ports.permission();
      if (current() && this.state.phase !== 'permission') this.publish({ permission });
    } catch {
      if (current() && this.state.phase === 'idle') this.publish({ phase: 'error', message: 'Không kiểm tra được quyền microphone.' });
    }
  }

  start(current: () => boolean) {
    if (!current() || this.take || this.state.file) return Promise.resolve();
    const take: Take = { current, lastBuffer: 0 };
    this.take = take;
    this.publish({ phase: 'permission', seconds: 0, message: undefined });
    return this.enqueue(async () => {
      if (!this.active(take)) return;
      try {
        let permission = await this.ports.permission();
        if (!this.active(take)) return;
        if (!permission.granted && permission.canAskAgain) permission = await this.ports.request();
        if (!this.active(take)) return;
        this.publish({ permission, phase: permission.granted ? 'opening' : 'idle' });
        if (!permission.granted) { this.take = undefined; return; }
        take.uri = this.ports.next();
        take.capture = await this.ports.capture(take.uri, () => { take.lastBuffer = Date.now(); }, () => {
          if (this.active(take) && (this.state.phase === 'recording' || this.state.phase === 'opening')) void this.interrupt();
        });
        if (!this.active(take)) { await this.release(take); return; }
        const started = Date.now();
        take.lastBuffer = started;
        this.publish({ phase: 'recording' });
        this.timer = setInterval(() => {
          if (this.take !== take) return;
          if (!take.current()) { void this.cancel(); return; }
          const now = Date.now();
          if (now - take.lastBuffer > 2_000) { void this.interrupt(); return; }
          this.publish({ seconds: Math.min(30, Math.floor((now - started) / 1_000)) });
          if (now - started >= 29_500) void this.stop();
        }, 100);
      } catch {
        await this.release(take);
        if (this.active(take)) {
          this.take = undefined;
          this.publish({ phase: 'error', message: 'Không thể ghi WAV 16 kHz. Hãy thử ghi lại hoặc dùng nhập tay.' });
        }
      }
    });
  }

  stop() {
    const take = this.take;
    if (!take || !this.active(take) || this.state.phase !== 'recording') return Promise.resolve();
    clearInterval(this.timer);
    this.publish({ phase: 'closing' });
    return this.enqueue(async () => {
      try {
        await this.close(take, this.active(take));
        if (!this.active(take)) { await this.release(take); return; }
        const file = await this.ports.check(take.uri!);
        if (!this.active(take)) { await this.release(take); return; }
        this.take = undefined;
        this.publish({ phase: 'recorded', file, seconds: file.seconds });
      } catch {
        await this.release(take);
        if (this.active(take)) {
          this.take = undefined;
          this.publish({ phase: 'error', message: 'Không thể hoàn tất tệp WAV. Hãy ghi lại hoặc nhập tay.' });
        }
      }
    });
  }

  interrupt() {
    if (!this.take || this.state.phase === 'permission') return Promise.resolve();
    return this.cancel('Ghi âm bị gián đoạn. Hãy ghi lại khi microphone sẵn sàng.');
  }

  cancel(message?: string) {
    const take = this.take, file = this.state.file;
    this.take = undefined;
    clearInterval(this.timer);
    if (file) this.ports.discard(file.uri);
    this.publish({ phase: message ? 'error' : 'cancelled', file: undefined, seconds: 0, message });
    return this.enqueue(async () => { if (take) await this.release(take); });
  }

  discard(file: VoiceFile) {
    if (this.state.file === file) {
      this.ports.discard(file.uri);
      this.publish({ phase: 'idle', file: undefined, seconds: 0 });
    }
  }

  private active(take: Take) { return this.take === take && take.current(); }

  private async close(take: Take, keep: boolean) {
    const capture = take.capture;
    take.capture = undefined;
    await capture?.close(keep);
  }

  private async release(take: Take) {
    try { await this.close(take, false); } catch { /* native close is best effort on cancellation */ }
    if (take.uri) {
      this.ports.discard(take.uri);
      take.uri = undefined;
    }
  }
}
