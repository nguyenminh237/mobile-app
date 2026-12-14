import type { LoginInput, TokenResponse, UserResponse } from '../api/contracts';
import { assertRequestCurrent, HttpClient, type Request } from '../api/http';
import { ClientError, errorMessage, stale } from '../api/errors';
import { authApi, meRequest } from './api';
import { SessionStore } from './session-store';

export type SessionState = { phase: 'loading' | 'anonymous' | 'profile-error' | 'ready'; user?: UserResponse; error?: unknown; notice?: string };
export class Session {
  private tokens?: TokenResponse;
  private generation = 0;
  private profileRead = 0;
  private refreshFlight?: { generation: number; promise: Promise<void> };
  private listeners = new Set<() => void>();
  state: SessionState = { phase: 'loading' };
  constructor(public http: HttpClient, private store: SessionStore) {}
  subscribe = (callback: () => void) => { this.listeners.add(callback); return () => { this.listeners.delete(callback); }; };
  snapshot = () => this.state;
  get epoch() { return this.generation; }
  assert(epoch: number) { if (epoch !== this.generation) throw stale(); }
  private publish(value: SessionState) { this.state = value; this.listeners.forEach(f => f()); }
  private async end(notice?: string) {
    this.generation++; this.tokens = undefined; this.refreshFlight = undefined;
    // Block protected routes immediately, even if durable deletion fails.
    this.publish({ phase: 'anonymous', notice });
    try { await this.store.clear(); } catch { throw new ClientError('storage', 'Không xóa được phiên bảo mật. Hãy xóa dữ liệu Expo Go trước khi dùng lại.'); }
  }
  async bootstrap() {
    const epoch = this.generation;
    this.publish({ phase: 'loading' });
    try {
      const saved = await this.store.read(); this.assert(epoch);
      if (!saved || saved.status === 'rotating' || Date.parse(saved.tokens.sessionExpiresAt) <= Date.now()) {
        await this.end(saved?.status === 'rotating' ? 'Phiên gia hạn chưa rõ kết quả. Vui lòng đăng nhập lại.' : undefined); return;
      }
      this.tokens = saved.tokens; await this.loadProfile();
    } catch (error) { if (epoch === this.generation) this.publish({ phase: 'profile-error', error }); }
  }
  async login(input: LoginInput) {
    const epoch = ++this.generation;
    this.tokens = undefined; this.publish({ phase: 'anonymous' });
    try {
      const tokens = await authApi(this.http).login(input); this.assert(epoch);
      await this.store.write(tokens); this.assert(epoch); this.tokens = tokens;
      await this.loadProfile();
    } catch (error) {
      if (epoch === this.generation) { await this.end(errorMessage(error)); throw error; }
      throw stale();
    }
  }
  async loadProfile(preserveReady = false) {
    if (!this.tokens) { this.publish({ phase: 'anonymous', notice: this.state.notice }); return; }
    const epoch = this.generation, read = ++this.profileRead;
    const previous = preserveReady && this.state.phase === 'ready' ? this.state.user : undefined;
    if (!previous) this.publish({ phase: 'loading' });
    try {
      const user = await this.request<UserResponse>(meRequest); this.assert(epoch);
      if (read === this.profileRead) {
        if (previous && previous.id !== user.id) { await this.end(); return; }
        this.publish({ phase: 'ready', user });
      }
    } catch (error) {
      if (!previous && epoch === this.generation && read === this.profileRead) this.publish({ phase: 'profile-error', error });
    }
  }
  retryProfile(preserveReady = false) { return this.tokens ? this.loadProfile(preserveReady) : this.bootstrap(); }
  private async rotate(epoch: number, usedAccess: string) {
    this.assert(epoch);
    if (this.tokens?.accessToken !== usedAccess) return;
    if (this.refreshFlight?.generation === epoch) return this.refreshFlight.promise;
    const tokens = this.tokens!;
    const promise = (async () => {
      try {
        await this.store.write(tokens, 'rotating'); this.assert(epoch);
        const replacement = await authApi(this.http).refresh(tokens.refreshToken); this.assert(epoch);
        await this.store.write(replacement); this.assert(epoch); this.tokens = replacement;
      } catch (error) {
        if (epoch === this.generation) await this.end('Phiên không còn hiệu lực hoặc gia hạn chưa rõ kết quả. Vui lòng đăng nhập lại.');
        throw error;
      }
    })();
    this.refreshFlight = { generation: epoch, promise };
    try { await promise; } finally { if (this.refreshFlight?.promise === promise) this.refreshFlight = undefined; }
  }
  async request<T>(request: Request): Promise<T> {
    const epoch = this.generation, tokens = this.tokens;
    const check = () => { this.assert(epoch); assertRequestCurrent(request); };
    check();
    if (!tokens) throw stale();
    if (Date.parse(tokens.sessionExpiresAt) <= Date.now()) { await this.end('Phiên đã hết hạn.'); throw stale(); }
    try {
      const value = await this.http.send<T>(request, tokens.accessToken); check(); return value;
    } catch (error) {
      check();
      if (!(error instanceof ClientError) || error.status !== 401) throw error;
      if (error.code !== 'TOKEN_EXPIRED') { await this.end('Phiên không còn hiệu lực. Vui lòng đăng nhập lại.'); throw error; }
      await this.rotate(epoch, tokens.accessToken); check();
      try { const value = await this.http.send<T>(request, this.tokens!.accessToken); check(); return value; }
      catch (replayError) {
        check();
        if (replayError instanceof ClientError && replayError.status === 401) await this.end('Vui lòng đăng nhập lại.');
        throw replayError;
      }
    }
  }
  async logout() {
    const access = this.tokens?.accessToken;
    const localClear = this.end('Đã đăng xuất trên thiết bị. Đang xác nhận thu hồi phiên.');
    const epoch = this.generation;
    let revoked = false, localFailure = false;
    try { await localClear; } catch { localFailure = true; }
    try { if (access) { await authApi(this.http).logout(access); revoked = true; } } catch { /* local logout always wins */ }
    if (epoch === this.generation) this.publish({ phase: 'anonymous', notice: localFailure
      ? 'Không xóa được phiên bảo mật. Hãy xóa dữ liệu Expo Go trước khi mở lại.'
      : revoked ? 'Đã đăng xuất và thu hồi phiên trên máy chủ.' : 'Đã đăng xuất trên thiết bị. Chưa xác nhận thu hồi phiên trên máy chủ.' });
    return revoked;
  }
}
