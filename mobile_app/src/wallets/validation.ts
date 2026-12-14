import type { WalletInput } from '../api/contracts';
import { ClientError } from '../api/errors';
export function normalizeWallet(input: WalletInput): WalletInput {
  const name = input.name.trim();
  const errors: Record<string, string> = {};
  if (!name || Array.from(name).length > 80) errors.name = 'Tên ví cần từ 1 đến 80 ký tự.';
  if (!['REGULAR', 'SAVINGS'].includes(input.kind)) errors.kind = 'Chọn loại ví.';
  if (!/^\d+$/.test(input.openingBalance) || BigInt(input.openingBalance) > 999999999999999n) errors.openingBalance = 'Nhập số nguyên từ 0 đến 999.999.999.999.999, chỉ gồm chữ số.';
  if (Object.keys(errors).length) {
    const error = new ClientError('api', 'Vui lòng kiểm tra dữ liệu ví.');
    Object.assign(error, { fields: errors }); throw error;
  }
  return { name, kind: input.kind, openingBalance: BigInt(input.openingBalance).toString() };
}
