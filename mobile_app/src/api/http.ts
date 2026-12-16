import type { ApiError } from './contracts';
import { ClientError, stale } from './errors';

export type Operation = 'register' | 'login' | 'refresh' | 'logout' | 'getMe' | 'createWallet' | 'listWallets' | 'getWallet' | 'listCategories' | 'getOverview' | 'createTransaction' | 'listTransactions' | 'getTransaction' | 'updateTransaction' | 'deleteTransaction' | 'createTransfer' | 'listTransfers' | 'listActivities'
  | 'listGoals' | 'getGoal' | 'createGoal' | 'updateGoal' | 'createGoalEntry' | 'listGoalEntries' | 'archiveGoal' | 'restoreGoal' | 'getMonthlyReport' | 'parseVoice' | 'closeWallet'
  | 'listBudgets' | 'putBudget' | 'deleteBudget' | 'listRecurringExpenses' | 'createRecurringExpense' | 'updateRecurringExpense'
  | 'stopRecurringExpense' | 'confirmRecurringExpense' | 'skipRecurringExpense';
type Multipart = Readonly<{ body: () => FormData; current: () => boolean; signal: AbortSignal; timeout: number }>;
export type Request = Readonly<{ operation: Operation; method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'; path: string;
  body?: string; multipart?: Multipart; headers?: Readonly<Record<string, string>>; expectedStatus?: number }>;
export function assertRequestCurrent(request: Request) {
  if (request.multipart && (request.multipart.signal.aborted || !request.multipart.current())) throw stale();
}
export type Transport = (request: Request, accessToken?: string) => Promise<Response>;
type MultipartFetch = (url: string, init: RequestInit) => Promise<Pick<Response, 'status' | 'statusText' | 'headers' | 'text'>>;
export function fetchTransport(origin: string, timeout = 15000, multipartFetch?: MultipartFetch): Transport {
  return async (request, accessToken) => {
    assertRequestCurrent(request);
    const controller = new AbortController();
    const cancellation = request.multipart?.signal;
    const abort = () => controller.abort();
    cancellation?.addEventListener('abort', abort, { once: true });
    const timer = setTimeout(abort, request.multipart?.timeout ?? timeout);
    try {
      const body = request.multipart ? request.multipart.body() : request.body;
      assertRequestCurrent(request);
      const send = request.multipart && multipartFetch ? multipartFetch : fetch;
      const response = await send(origin + request.path, { method: request.method, body,
        headers: { Accept: 'application/json', ...(!request.multipart && request.body ? { 'Content-Type': 'application/json' } : {}),
          ...request.headers, ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}) }, signal: controller.signal });
      // Keep the deadline active through response-body consumption as well as headers.
      // Decode through the original response. React Native's Response(ArrayBuffer)
      // reads bytes as Latin-1 in text()/json(), which corrupts Vietnamese UTF-8.
      const content = response.status === 204 ? null : await response.text();
      return new Response(content, { status: response.status, statusText: response.statusText, headers: response.headers });
    } catch (error) {
      if (error instanceof ClientError) throw error;
      throw new ClientError('transport', 'Chưa xác nhận được kết quả.');
    } finally {
      clearTimeout(timer);
      cancellation?.removeEventListener('abort', abort);
    }
  };
}
export class HttpClient {
  constructor(private transport: Transport) {}
  async send<T>(request: Request, accessToken?: string): Promise<T> {
    let response: Response;
    try { response = await this.transport(request, accessToken); }
    catch (e) { if (e instanceof ClientError) throw e; throw new ClientError('transport', 'Lỗi kết nối.'); }
    if (!response.ok) {
      let detail: ApiError | undefined;
      try { detail = await response.json() as ApiError; } catch { /* no sensitive body diagnostics */ }
      const header = response.headers.get('Retry-After');
      const seconds = header ? (/^\d+$/.test(header) ? Number(header) : Math.max(0, Math.ceil((Date.parse(header) - Date.now()) / 1000))) : undefined;
      throw new ClientError('api', detail?.message || 'Máy chủ chưa thể xử lý yêu cầu.', response.status, detail, Number.isFinite(seconds) ? seconds : undefined);
    }
    if (request.expectedStatus !== undefined && response.status !== request.expectedStatus) throw new ClientError('transport', 'Chưa nhận được biên nhận đúng hợp đồng.');
    if (response.status === 204) return undefined as T;
    try { return await response.json() as T; }
    catch { throw new ClientError('transport', 'Phản hồi chưa xác nhận được.'); }
  }
}
