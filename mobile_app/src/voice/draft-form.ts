import type { Category, TransactionInput, TransferInput, VoiceDraft, WalletResponse } from '../api/contracts';
import { normalizeFields, validateFields, type LedgerFieldsValue } from '../transactions/ledger-validation';

type Action = 'INCOME' | 'EXPENSE' | 'TRANSFER';
export type VoiceEdit = LedgerFieldsValue & {
  type: Action; walletId: string; categoryCode: string; sourceWalletId: string; destinationWalletId: string;
};
export type VoiceCommand =
  { kind: 'transaction'; body: Omit<TransactionInput, 'source'> } |
  { kind: 'transfer'; body: TransferInput };

export function editVoiceDraft(draft: VoiceDraft): VoiceEdit | undefined {
  if (draft.actionType === 'UNKNOWN' || draft.status === 'UNSUPPORTED') return;
  const fields = draft.transfer ?? draft.transaction;
  return {
    type: draft.actionType, amount: fields.amount ?? '', occurredOn: fields.occurredOn ?? '', note: fields.note ?? '',
    walletId: draft.transaction?.walletId ?? '', categoryCode: draft.transaction?.categoryCode ?? '',
    sourceWalletId: draft.transfer?.sourceWalletId ?? '', destinationWalletId: draft.transfer?.destinationWalletId ?? '',
  };
}

export function changeVoiceType(edit: VoiceEdit, type: Action): VoiceEdit {
  if (edit.type === type) return edit;
  return { ...edit, type, walletId: type === 'TRANSFER' ? '' : edit.walletId, categoryCode: '',
    sourceWalletId: '', destinationWalletId: '' };
}

export function validateVoiceEdit(edit: VoiceEdit, wallets: readonly WalletResponse[], categories: readonly Category[]) {
  const transfer = edit.type === 'TRANSFER';
  const walletId = transfer ? edit.sourceWalletId : edit.walletId;
  const open = (id: string) => wallets.find(wallet => wallet.id === id && wallet.closedAt === null);
  const from = open(walletId);
  const errors = validateFields(edit, from, !!from && edit.type !== 'INCOME');
  if (!from) errors[transfer ? 'sourceWalletId' : 'walletId'] = 'Chọn ví đang mở.';
  if (transfer) {
    if (!open(edit.destinationWalletId)) errors.destinationWalletId = 'Chọn ví đích đang mở.';
    else if (edit.destinationWalletId === walletId) errors.destinationWalletId = 'Chọn ví đích khác ví nguồn.';
  } else if (!categories.some(category => category.type === edit.type && category.code === edit.categoryCode)) {
    errors.categoryCode = 'Chọn danh mục đúng loại giao dịch.';
  }
  let command: VoiceCommand | undefined;
  if (!Object.keys(errors).length) {
    const fields = normalizeFields(edit);
    command = edit.type === 'TRANSFER'
      ? { kind: 'transfer', body: { sourceWalletId: edit.sourceWalletId, destinationWalletId: edit.destinationWalletId, ...fields } }
      : { kind: 'transaction', body: { walletId, type: edit.type, categoryCode: edit.categoryCode, ...fields } };
  }
  return { errors, command, from };
}
