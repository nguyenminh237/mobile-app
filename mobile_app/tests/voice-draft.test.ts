import { strict as assert } from 'node:assert';
import { test } from 'node:test';
import type { Category, WalletResponse } from '../src/api/contracts';
import { readVoiceDraft } from '../src/voice/draft';
import { changeVoiceType, editVoiceDraft, validateVoiceEdit } from '../src/voice/draft-form';
import { input, transferInput, uuid } from './ledger-fixture';

const transaction = { walletId: input.walletId, categoryCode: 'FOOD', amount: '50000', occurredOn: input.occurredOn, note: 'Ăn trưa' };
const base = { draftId: uuid, transcript: 'Ăn trưa hết năm mươi nghìn', warnings: [], missingFields: [] };
const expense = { ...base, status: 'READY', actionType: 'EXPENSE', transaction, transfer: null };
const transfer = { ...base, status: 'READY', actionType: 'TRANSFER', transaction: null, transfer: transferInput };
const unknown = { ...base, status: 'UNSUPPORTED', actionType: 'UNKNOWN', transaction: null, transfer: null, missingFields: ['actionType'] };

test('validates five schema branches and rejects incompatible or malformed responses', () => {
  for (const value of [expense, transfer,
    { ...expense, status: 'NEEDS_INPUT', missingFields: ['amount'], transaction: { ...transaction, amount: null } },
    { ...transfer, status: 'NEEDS_INPUT', missingFields: ['destinationWalletId'], transfer: { ...transferInput, destinationWalletId: null } },
    unknown]) assert.deepEqual(readVoiceDraft(value), value);
  for (const value of [{ ...expense, transfer: transferInput }, { ...expense, transaction: { ...transaction, amount: 50_000 } },
    { ...transfer, transfer: { ...transferInput, occurredOn: null } },
    { ...unknown, status: 'READY' }, { ...expense, missingFields: [1] }, { ...expense, transcript: undefined }]) {
    assert.throws(() => readVoiceDraft(value));
  }
});

test('a missing field stays empty, changing type clears stale roles and expense uses available savings', () => {
  const wallet = { id: input.walletId, available: '100', closedAt: null, kind: 'SAVINGS' } as WalletResponse;
  const wallets = [wallet, { ...wallet, id: '1' }];
  const categories: Category[] = [{ code: 'FOOD', type: 'EXPENSE', label: 'Ăn uống' }];
  const draft = readVoiceDraft({ ...expense, status: 'NEEDS_INPUT', missingFields: ['walletId'], transaction: { ...transaction, walletId: null } });
  const edit = editVoiceDraft(draft)!;
  assert.equal(edit.walletId, '');
  assert.ok(validateVoiceEdit(edit, wallets, categories).errors.walletId);
  const selected = { ...edit, walletId: wallet.id };
  assert.ok(validateVoiceEdit(selected, wallets, categories).errors.amount);
  const income = changeVoiceType(selected, 'INCOME');
  assert.equal(income.categoryCode, '');
  assert.equal(income.walletId, wallet.id);
  const moved = changeVoiceType(income, 'TRANSFER');
  assert.equal(moved.sourceWalletId, '');
  assert.equal(moved.destinationWalletId, '');
  assert.ok(validateVoiceEdit({ ...moved, sourceWalletId: wallet.id, destinationWalletId: wallet.id }, wallets, categories).errors.destinationWalletId);
  assert.ok(validateVoiceEdit({ ...selected, note: 'x'.repeat(256), occurredOn: '1899-12-31' }, wallets, categories).errors.note);
  assert.equal(draft.transaction?.walletId, null);
  assert.equal(editVoiceDraft(readVoiceDraft(unknown)), undefined);
  assert.equal(editVoiceDraft(readVoiceDraft({ ...expense, status: 'UNSUPPORTED' })), undefined);
});
