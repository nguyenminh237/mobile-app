import type { VersionInput, WalletList, WalletResponse } from '../api/contracts';
import type { Session } from '../auth/session';
import type { PendingCreation } from './pending-creation-store';
import { ledgerId } from '../transactions/ledger-validation';
export function walletsApi(session: Session) {
  return {
    listWallets: (includeClosed = false) => session.request<WalletList>({ operation: 'listWallets', method: 'GET', path: '/api/v1/wallets?includeClosed=' + includeClosed, expectedStatus: 200 }),
    getWallet: (id: string) => session.request<WalletResponse>({ operation: 'getWallet', method: 'GET', path: '/api/v1/wallets/' + ledgerId(id), expectedStatus: 200 }),
    closeWallet: (id: string, { version }: VersionInput) => session.request<WalletResponse>({
      operation: 'closeWallet', method: 'POST', path: '/api/v1/wallets/' + ledgerId(id) + '/close',
      body: JSON.stringify({ version }), expectedStatus: 200,
    }),
    createWallet: (pending: PendingCreation) => session.request<WalletResponse>({ operation: 'createWallet', method: pending.method, path: pending.path, body: pending.body, headers: { 'Idempotency-Key': pending.key }, expectedStatus: 201 }),
  };
}
