import type { VoiceDraft, WalletResponse } from '../api/contracts';
import { ClientError } from '../api/errors';
import type { VoiceFile } from './recording';

type Parse = (file: VoiceFile, hint: WalletResponse | undefined, current: () => boolean, signal: AbortSignal) => Promise<VoiceDraft>;
type Snapshot = { busy: boolean; draft?: VoiceDraft; message?: string; retryAt?: number; hintError?: boolean };
const initial: Snapshot = { busy: false };

function parseFailure(error: unknown, hasHint: boolean) {
  const status = error instanceof ClientError ? error.status : 0;
  switch (status) {
    case 400: return { message: hasHint ? 'Kiểm tra ví gợi ý hoặc ghi lại bản thu.' : 'Bản thu bị từ chối. Hãy ghi lại.', hintError: hasHint, discard: !hasHint };
    case 404: return { message: 'Ví gợi ý không còn dùng được. Chọn lại hoặc bỏ gợi ý.', hintError: true };
    case 413: return { message: 'Tệp ghi âm quá lớn. Hãy ghi lại.', discard: true };
    case 415: return { message: 'Tệp ghi âm có định dạng không được hỗ trợ. Hãy ghi lại.', discard: true };
    case 429: return { message: 'Dịch vụ đang bận. Hãy chờ rồi bấm gửi lại.',
      retryAt: Date.now() + 1_000 * ((error as ClientError).retryAfter ?? 5) };
    case 502: return { message: 'Dịch vụ nhận dạng gặp lỗi. Bạn có thể gửi lại hoặc nhập tay.' };
    case 503: return { message: 'Dịch vụ nhập giọng nói chưa khả dụng. Bạn có thể nhập tay hoặc thử lại.' };
    case 504: return { message: 'Dịch vụ nhận dạng quá thời gian xử lý. Bạn có thể gửi lại.' };
    case 401: case 403: return { message: 'Phiên hiện tại không được phép phân tích giọng nói.' };
    case 422: return { message: 'Dữ liệu phân tích không hợp lệ. Hãy kiểm tra rồi thử lại.' };
    case 500: return { message: 'Máy chủ gặp lỗi khi xử lý ghi âm. Bạn có thể gửi lại hoặc nhập tay.' };
    default: return { message: error instanceof ClientError && error.kind === 'transport'
      ? 'Không nhận được kết quả. Hãy kiểm tra kết nối rồi bấm gửi lại.'
      : 'Kết quả nhận dạng không hợp lệ. Bạn có thể gửi lại hoặc nhập tay.' };
  }
}

export class VoiceAnalysis {
  private state = initial;
  private flight?: AbortController;
  private listeners = new Set<() => void>();
  constructor(private parse: Parse, private discard: (file: VoiceFile) => void) {}
  snapshot = () => this.state;
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => { this.listeners.delete(listener); };
  };
  private publish(state: Snapshot) {
    this.state = state;
    this.listeners.forEach(listener => listener());
  }
  cancel() {
    this.flight?.abort();
    this.flight = undefined;
    this.publish(initial);
  }
  async send(file: VoiceFile, hint: WalletResponse | undefined, current: () => boolean) {
    if (this.flight || !current() || (this.state.retryAt ?? 0) > Date.now()) return;
    const flight = new AbortController();
    this.flight = flight;
    const valid = () => this.flight === flight && !flight.signal.aborted && current();
    this.publish({ busy: true });
    try {
      const draft = await this.parse(file, hint, valid, flight.signal);
      if (valid()) {
        this.discard(file);
        this.publish({ busy: false, draft });
      }
    } catch (error) {
      if (valid()) {
        const { discard, ...feedback } = parseFailure(error, !!hint);
        if (discard) this.discard(file);
        this.publish({ busy: false, ...feedback });
      }
    } finally {
      if (this.flight === flight) this.flight = undefined;
    }
  }
}
