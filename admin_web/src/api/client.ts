import type {AdminUser, Tokens} from './types';

export class ApiFailure extends Error {
  constructor(public readonly status: number, public readonly code: string,
    public readonly traceId?: string, public readonly retryAfter?: number,
    public readonly kind: 'http' | 'network' | 'timeout' | 'cancelled' | 'auth-renewed' = 'http') {
    super(code); this.name = 'ApiFailure';
  }
}

export type AuthSnapshot = {user: AdminUser | null; notice: string};
type Fetcher = (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>;

/** Credentials live in this instance only: no storage, cookies, URL, logs, or exported token getter. */
export class AdminApi {
  #tokens: Tokens | null = null;
  #snapshot: AuthSnapshot = {user: null, notice: ''};
  #listeners = new Set<() => void>();
  #epoch = 0;
  #refresh: Promise<void> | null = null;
  #loggingOut = false;
  constructor(private readonly fetcher: Fetcher = (input, init) => globalThis.fetch(input, init), private readonly timeout = 15000) {}
  subscribe = (listener: () => void) => {this.#listeners.add(listener); return () => {this.#listeners.delete(listener);};};
  snapshot = () => this.#snapshot;
  #publish(user: AdminUser | null, notice = '') {
    this.#snapshot = {user, notice}; this.#listeners.forEach(listener => listener());
  }
  #clear(notice: string) {
    this.#epoch++; this.#tokens = null; this.#publish(null, notice);
  }
  async #raw<T>(path: string, method: string, body?: unknown, token?: string, signal?: AbortSignal): Promise<T> {
    const controller = new AbortController();
    let timedOut = false;
    const timer = setTimeout(() => {timedOut = true; controller.abort();}, this.timeout);
    const abort = () => controller.abort();
    if (signal?.aborted) abort(); else signal?.addEventListener('abort', abort, {once: true});
    try {
      const headers: Record<string, string> = {Accept: 'application/json'};
      if (body !== undefined) headers['Content-Type'] = 'application/json';
      if (token) headers.Authorization = `Bearer ${token}`;
      const response = await this.fetcher(path, {method, headers, body: body === undefined ? undefined : JSON.stringify(body),
        credentials: 'omit', cache: 'no-store', redirect: 'error', signal: controller.signal});
      let data: unknown;
      if (response.status !== 204) {
        try {data = await response.json();} catch {throw new ApiFailure(response.status, 'INVALID_RESPONSE');}
      }
      if (!response.ok) {
        const error = (data && typeof data === 'object' ? data : {}) as Record<string, unknown>;
        const seconds = Number(response.headers.get('Retry-After'));
        throw new ApiFailure(response.status, typeof error.code === 'string' ? error.code : 'REQUEST_FAILED',
          typeof error.traceId === 'string' ? error.traceId : undefined,
          response.status === 429 && Number.isFinite(seconds) && seconds > 0 ? seconds : undefined);
      }
      return data as T;
    } catch (error) {
      if (error instanceof ApiFailure) throw error;
      if (controller.signal.aborted) throw new ApiFailure(0, timedOut ? 'TIMEOUT' : 'CANCELLED', undefined, undefined, timedOut ? 'timeout' : 'cancelled');
      throw new ApiFailure(0, 'NETWORK_ERROR', undefined, undefined, 'network');
    } finally {clearTimeout(timer); signal?.removeEventListener('abort', abort);}
  }
  #validTokens(value: Tokens): boolean {
    return !!value && typeof value.accessToken === 'string' && value.accessToken.length > 0 &&
      typeof value.refreshToken === 'string' && value.refreshToken.length > 0 && value.tokenType === 'Bearer';
  }
  async login(email: string, password: string) {
    const epoch = ++this.#epoch;
    this.#tokens = null; this.#refresh = null; this.#loggingOut = false; this.#publish(null);
    let tokens: Tokens | undefined;
    try {
      tokens = await this.#raw<Tokens>('/api/v1/auth/login', 'POST', {email: email.trim(), password});
      if (!this.#validTokens(tokens)) throw new ApiFailure(0, 'INVALID_RESPONSE');
      const user = await this.#raw<AdminUser>('/api/v1/admin/me', 'GET', undefined, tokens.accessToken);
      if (user.role !== 'ADMIN' || user.status !== 'ACTIVE') throw new ApiFailure(403, 'ACCESS_DENIED');
      if (epoch !== this.#epoch) throw new ApiFailure(0, 'CANCELLED', undefined, undefined, 'cancelled');
      this.#tokens = tokens; this.#publish(user);
    } catch (error) {
      if (tokens?.accessToken) {
        try {await this.#raw('/api/v1/auth/logout', 'POST', undefined, tokens.accessToken);} catch { /* Best effort for a rejected login session. */ }
      }
      if (epoch === this.#epoch) this.#clear('');
      throw error;
    }
  }
  async #rotate(epoch: number) {
    if (this.#refresh) return this.#refresh;
    const refreshToken = this.#tokens?.refreshToken;
    if (!refreshToken) throw new ApiFailure(401, 'INVALID_TOKEN');
    const work = (async () => {
      try {
        const tokens = await this.#raw<Tokens>('/api/v1/auth/refresh', 'POST', {refreshToken});
        if (!this.#validTokens(tokens)) throw new ApiFailure(0, 'INVALID_RESPONSE');
        if (this.#epoch !== epoch) throw new ApiFailure(0, 'CANCELLED', undefined, undefined, 'cancelled');
        this.#tokens = tokens;
      } catch (error) {
        if (this.#epoch === epoch) this.#clear('Phiên đăng nhập đã kết thúc. Vui lòng đăng nhập lại.');
        throw error;
      }
    })();
    this.#refresh = work;
    try {await work;} finally {if (this.#refresh === work) this.#refresh = null;}
  }
  async request<T>(path: string, options: {method?: 'GET' | 'POST'; body?: unknown; signal?: AbortSignal} = {}): Promise<T> {
    const {method = 'GET', body, signal} = options;
    if (!path.startsWith('/api/v1/admin/')) throw new Error('Admin API path required.');
    if (!this.#tokens || this.#loggingOut) throw new ApiFailure(401, 'INVALID_TOKEN');
    const epoch = this.#epoch;
    const sentToken = this.#tokens.accessToken;
    const send = async (token: string) => {
      const result = await this.#raw<T>(path, method, body, token, signal);
      if (epoch !== this.#epoch || this.#loggingOut) throw new ApiFailure(0, 'CANCELLED', undefined, undefined, 'cancelled');
      return result;
    };
    try {return await send(sentToken);} catch (error) {
      if (epoch !== this.#epoch) throw new ApiFailure(0, 'CANCELLED', undefined, undefined, 'cancelled');
      if (!(error instanceof ApiFailure)) throw error;
      if (error.status === 401 && error.code === 'TOKEN_EXPIRED') {
        if (this.#tokens?.accessToken === sentToken) await this.#rotate(epoch);
        if (this.#epoch !== epoch || this.#loggingOut || !this.#tokens) throw new ApiFailure(0, 'CANCELLED', undefined, undefined, 'cancelled');
        // Never replay a state-changing operation, even after refreshing authentication.
        if (method !== 'GET') throw new ApiFailure(0, 'AUTH_RENEWED', undefined, undefined, 'auth-renewed');
        try {return await send(this.#tokens.accessToken);} catch (retryError) {
          if (retryError instanceof ApiFailure && (retryError.status === 401 || retryError.status === 403) && epoch === this.#epoch)
            this.#clear('Phiên đăng nhập hoặc quyền quản trị không còn hợp lệ.');
          throw retryError;
        }
      }
      if (error.status === 401 || (error.status === 403 && method === 'GET'))
        this.#clear('Phiên đăng nhập hoặc quyền quản trị không còn hợp lệ.');
      throw error;
    }
  }
  async logout() {
    if (this.#loggingOut) return;
    this.#loggingOut = true;
    let confirmed = false;
    try {
      if (this.#refresh) await this.#refresh;
      if (this.#tokens) {
        try {await this.#raw('/api/v1/auth/logout', 'POST', undefined, this.#tokens.accessToken);}
        catch (error) {
          if (!(error instanceof ApiFailure) || error.code !== 'TOKEN_EXPIRED') throw error;
          await this.#rotate(this.#epoch);
          if (this.#tokens) await this.#raw('/api/v1/auth/logout', 'POST', undefined, this.#tokens.accessToken);
        }
        confirmed = true;
      }
    } catch { /* Always clear local authentication, without claiming server revocation succeeded. */ }
    finally {
      this.#clear(confirmed ? 'Bạn đã đăng xuất.' : 'Đã thoát trên trình duyệt. Chưa xác nhận được việc thu hồi phiên trên máy chủ.');
      this.#loggingOut = false;
    }
  }
}

export function errorMessage(error: unknown): string {
  if (!(error instanceof ApiFailure)) return 'Có lỗi xảy ra. Vui lòng thử lại.';
  if (error.kind === 'timeout') return 'Yêu cầu quá thời gian chờ. Vui lòng kiểm tra lại dữ liệu.';
  if (error.kind === 'network') return 'Không kết nối được máy chủ. Vui lòng kiểm tra kết nối.';
  if (error.kind === 'auth-renewed') return 'Phiên vừa được làm mới. Hãy tải lại tài khoản trước khi xác nhận lại.';
  if (error.code === 'INVALID_CREDENTIALS') return 'Email hoặc mật khẩu không hợp lệ, hoặc tài khoản đang bị khóa.';
  if (error.status === 403) return 'Bạn không có quyền thực hiện thao tác này.';
  if (error.status === 404) return 'Không tìm thấy tài khoản hoặc dữ liệu được yêu cầu.';
  if (error.status === 409) return 'Tài khoản đã thay đổi. Hãy tải lại thông tin trước khi tiếp tục.';
  if (error.status === 429) return `Bạn thao tác quá nhanh.${error.retryAfter ? ` Thử lại sau ${error.retryAfter} giây.` : ' Vui lòng thử lại sau.'}`;
  if (error.status === 400) return 'Thông tin chưa hợp lệ. Vui lòng kiểm tra lại các trường nhập.';
  if (error.status === 401) return 'Phiên đăng nhập đã kết thúc. Vui lòng đăng nhập lại.';
  return 'Không thể hoàn tất yêu cầu. Vui lòng thử lại hoặc liên hệ người vận hành.';
}
