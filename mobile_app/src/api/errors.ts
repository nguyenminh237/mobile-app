import type { ApiError } from './contracts';

export class ClientError extends Error {
  constructor(public kind: 'api' | 'transport' | 'storage' | 'stale', message: string,
    public status = 0, public detail?: ApiError, public retryAfter?: number) { super(message); }
  get code() { return this.detail?.code; }
}
export function errorMessage(error: unknown): string {
  if (error instanceof ClientError) {
    if (error.code === 'INVALID_CREDENTIALS') return 'Email hoặc mật khẩu không đúng.';
    if (error.code === 'EMAIL_ALREADY_EXISTS') return 'Email đã được đăng ký. Đổi email hoặc chuyển sang Đăng nhập.';
    if (error.status === 429) return `Bạn đã gửi quá nhiều lần.${error.retryAfter ? ` Vui lòng chờ ${error.retryAfter} giây.` : ' Vui lòng thử lại sau.'}`;
    if (error.kind === 'transport') return 'Chưa xác nhận được kết quả. Kiểm tra kết nối và thử lại.';
    return error.message;
  }
  return 'Không thể hoàn tất. Vui lòng thử lại.';
}
export function fieldErrors(error: unknown): Record<string, string> {
  if (!(error instanceof ClientError)) return {};
  return Object.fromEntries((error.detail?.fieldErrors ?? []).map(f => [f.field, f.message]));
}
export const stale = () => new ClientError('stale', 'Phiên đã thay đổi.');
