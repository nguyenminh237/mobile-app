import type { RegisterInput, LoginInput } from '../api/contracts';
export type Errors = Record<string, string>;
const length = (v: string) => Array.from(v).length;
export function utf8Bytes(value: string): number {
  return Array.from(value).reduce((n, c) => { const p = c.codePointAt(0)!; return n + (p <= 0x7f ? 1 : p <= 0x7ff ? 2 : p <= 0xffff ? 3 : 4); }, 0);
}
export function validateLogin(input: LoginInput): Errors {
  const errors: Errors = {};
  if (length(input.email.trim()) > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(input.email.trim())) errors.email = 'Nhập email hợp lệ, tối đa 254 ký tự.';
  if (!input.password) errors.password = 'Nhập mật khẩu.';
  return errors;
}
export function validateRegister(input: RegisterInput, confirmation: string): Errors {
  const errors = validateLogin(input);
  if (length(input.displayName.trim()) < 1 || length(input.displayName.trim()) > 100) errors.displayName = 'Tên cần từ 1 đến 100 ký tự.';
  if (length(input.password) < 8 || utf8Bytes(input.password) > 72) errors.password = 'Mật khẩu cần ít nhất 8 ký tự và tối đa 72 byte UTF-8.';
  if (input.password !== confirmation) errors.confirmation = 'Xác nhận mật khẩu chưa khớp.';
  return errors;
}
