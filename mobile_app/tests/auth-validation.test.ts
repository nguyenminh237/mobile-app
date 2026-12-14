import { test } from 'node:test';
import assert from 'node:assert/strict';
import { validateRegister, validateLogin } from '../src/auth/validation';

test('registration counts Unicode code points and UTF-8 bytes without trimming passwords', () => {
  const valid = { displayName: '  Minh  ', email: 'minh@example.com', password: ' mật khẩu ' };
  assert.deepEqual(validateRegister(valid, valid.password), {});
  assert.ok(validateRegister({ ...valid, displayName: '😀'.repeat(101) }, valid.password).displayName);
  assert.ok(validateRegister({ ...valid, password: 'ắ'.repeat(25) }, 'ắ'.repeat(25)).password);
  assert.equal(validateRegister({ ...valid, password: 'ắ'.repeat(24) }, 'ắ'.repeat(24)).password, undefined);
  assert.ok(validateRegister({ ...valid, password: '1234567' }, '1234567').password);
  assert.ok(validateRegister(valid, 'different').confirmation);
  assert.ok(validateLogin({ email: 'invalid', password: '' }).email);
});
