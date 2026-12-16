import type { WalletResponse } from '../api/contracts';
import { ClientError } from '../api/errors';
import type { Session } from '../auth/session';
import { walletsApi } from './api';

export function walletCloseProblem(wallet: WalletResponse) {
  if (wallet.closedAt) return 'Ví này đã đóng.';
  if (wallet.allocated !== '0') return 'Hãy rút hết tiền đã phân bổ khỏi mục tiêu rồi chuyển số dư còn lại sang ví khác.';
  if (wallet.balance !== '0') return 'Hãy chuyển hết số dư sang ví khác trước khi đóng ví.';
  return undefined;
}

export async function closeWallet(session: Session, wallet: WalletResponse): Promise<WalletResponse> {
  const problem = walletCloseProblem(wallet);
  if (problem) throw new ClientError('api', problem, 409);
  const api = walletsApi(session), epoch = session.epoch;
  try {
    const closed = await api.closeWallet(wallet.id, { version: wallet.version });
    if (closed.id !== wallet.id || !closed.closedAt) throw new ClientError('transport', 'Chưa xác nhận được kết quả đóng ví.');
    return closed;
  } catch (error) {
    session.assert(epoch);
    if (error instanceof ClientError && error.kind === 'api' && error.status < 500 && error.code !== 'STALE_RESOURCE') throw error;
    // The server may have committed before the response was lost. Read the current wallet without replaying POST.
    const current = await api.getWallet(wallet.id);
    if (current.id === wallet.id && current.closedAt) return current;
    throw error;
  }
}
