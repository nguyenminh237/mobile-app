import {test, expect} from '@playwright/test';
import type {APIRequestContext, Page} from '@playwright/test';
import {mkdirSync} from 'node:fs';

function required(name: string) {const value = process.env[name]; if (!value) throw new Error(`Run npm run test:integration; missing ${name}.`); return value;}
const backend = required('ADMIN_E2E_BACKEND');
const adminEmail = required('ADMIN_E2E_EMAIL'); const adminPassword = required('ADMIN_E2E_PASSWORD');
const memberEmail = required('ADMIN_E2E_MEMBER_EMAIL'); const memberPassword = required('ADMIN_E2E_MEMBER_PASSWORD');
const memberId = required('ADMIN_E2E_MEMBER_ID');
if (required('ADMIN_E2E_ISOLATED') !== '1' || new URL(backend).hostname !== '127.0.0.1')
  throw new Error('Acceptance tests require the disposable loopback fixture.');
const screenshots = 'test-results/screenshots';
mkdirSync(screenshots, {recursive: true});

async function login(page: Page, email = adminEmail, password = adminPassword) {
  await page.goto('/');
  await page.getByLabel('Email', {exact: true}).fill(email);
  await page.getByLabel('Mật khẩu', {exact: true}).fill(password);
  await page.getByRole('button', {name: 'Đăng nhập', exact: true}).click();
}
async function adminLogin(page: Page) {await login(page); await expect(page.getByRole('heading', {name: 'Tổng quan', exact: true})).toBeVisible();}
async function openMember(page: Page) {
  await page.getByRole('link', {name: 'Người dùng', exact: true}).click();
  await page.getByLabel('Tìm người dùng').fill(memberEmail);
  await page.getByRole('button', {name: 'Tìm kiếm', exact: true}).click();
  await page.getByRole('link', {name: 'Xem chi tiết Người dùng kiểm thử', exact: true}).click();
  await expect(page.getByRole('heading', {name: 'Chi tiết tài khoản'})).toBeVisible();
  await expect(page.getByRole('button', {name: 'Khóa tài khoản', exact: true})).toBeVisible();
}
async function adminSession(request: APIRequestContext) {
  const response = await request.post(`${backend}/api/v1/auth/login`, {data: {email: adminEmail, password: adminPassword}});
  expect(response.status()).toBe(200); const tokens = await response.json();
  return {Authorization: `Bearer ${tokens.accessToken}`};
}

test.beforeEach(async ({request}) => {
  // Restore only the disposable fixture account; never a developer account.
  const headers = await adminSession(request);
  const detail = await request.get(`${backend}/api/v1/admin/users/${memberId}`, {headers});
  expect(detail.status()).toBe(200); const member = await detail.json();
  if (member.status === 'LOCKED') {
    const response = await request.post(`${backend}/api/v1/admin/users/${memberId}/unlock`, {headers, data: {version: member.version, reason: 'Isolated browser test setup'}});
    expect(response.status()).toBe(200);
  }
  expect((await request.post(`${backend}/api/v1/auth/logout`, {headers})).status()).toBe(204);
});

test('real login, dashboard, memory-only credentials, and server-side logout', async ({page, request, browser}) => {
  test.info().annotations.push({type: 'browser-version', description: browser.version()});
  let bearer = '';
  page.on('request', req => {if (req.url().includes('/api/v1/admin/')) bearer = req.headers().authorization || bearer;});
  await page.goto('/'); await page.screenshot({path: `${screenshots}/01-login.png`, fullPage: true});
  await adminLogin(page);
  await expect(page.getByText('Tổng người dùng', {exact: true})).toBeVisible();
  await expect(page.locator('.stat-card').first().locator('strong')).toHaveText('25');
  expect(await page.evaluate(() => ({local: localStorage.length, session: sessionStorage.length}))).toEqual({local: 0, session: 0});
  expect((await page.context().cookies()).length).toBe(0);
  await page.screenshot({path: `${screenshots}/02-dashboard.png`, fullPage: true});
  await page.getByRole('button', {name: 'Đăng xuất', exact: true}).click();
  await expect(page.getByRole('heading', {name: 'Đăng nhập quản trị'})).toBeVisible();
  expect((await request.get(`${backend}/api/v1/admin/me`, {headers: {Authorization: bearer}})).status()).toBe(401);
});

test('reloading the page requires a fresh login', async ({page}) => {
  await adminLogin(page); await page.reload();
  await expect(page.getByRole('heading', {name: 'Đăng nhập quản trị'})).toBeVisible();
  await expect(page.getByLabel('Mật khẩu', {exact: true})).toHaveValue('');
  expect(await page.evaluate(() => localStorage.length + sessionStorage.length)).toBe(0);
});

test('a USER login is rejected without showing the protected shell', async ({page}) => {
  await login(page, memberEmail, memberPassword);
  await expect(page.getByRole('alert')).toContainText('không có quyền quản trị');
  await expect(page.getByRole('navigation', {name: 'Điều hướng chính'})).toHaveCount(0);
  expect(await page.evaluate(() => localStorage.length + sessionStorage.length)).toBe(0);
});

test('search, literal wildcard escaping, pagination, filters and real empty results', async ({page}) => {
  await adminLogin(page); await page.getByRole('link', {name: 'Người dùng', exact: true}).click();
  await expect(page.locator('tbody tr')).toHaveCount(20);
  await page.screenshot({path: `${screenshots}/03-users.png`, fullPage: true});
  await page.getByRole('button', {name: 'Sau', exact: true}).click(); await expect(page.locator('tbody tr')).toHaveCount(5);
  await page.getByRole('button', {name: 'Trước', exact: true}).click(); await expect(page.locator('tbody tr')).toHaveCount(20);
  await page.getByLabel('Tìm người dùng').fill('%_!'); await page.getByRole('button', {name: 'Tìm kiếm', exact: true}).click();
  await expect(page.locator('tbody tr')).toHaveCount(1); await expect(page.getByText('Literal 50%_!', {exact: true})).toBeVisible();
  await page.getByLabel('Tìm người dùng').fill('not-a-fixture-user'); await page.getByRole('button', {name: 'Tìm kiếm', exact: true}).click();
  await expect(page.getByRole('heading', {name: 'Không tìm thấy người dùng phù hợp'})).toBeVisible();
  await page.getByRole('button', {name: 'Đặt lại', exact: true}).click(); await expect(page.locator('tbody tr')).toHaveCount(20);
});

test('real lock/unlock revokes USER tokens, requires reason, blocks duplicate submission and records audit', async ({page, request}) => {
  const userLogin = await request.post(`${backend}/api/v1/auth/login`, {data: {email: memberEmail, password: memberPassword}});
  expect(userLogin.status()).toBe(200); const userTokens = await userLogin.json();
  let lockRequests = 0;
  page.on('request', req => {if (req.method() === 'POST' && req.url().endsWith(`/users/${memberId}/lock`)) lockRequests++;});
  await adminLogin(page); await openMember(page);
  await page.screenshot({path: `${screenshots}/04-user-detail.png`, fullPage: true});
  await page.getByRole('button', {name: 'Khóa tài khoản', exact: true}).click();
  const dialog = page.getByRole('dialog');
  const confirm = dialog.getByRole('button', {name: 'Xác nhận khóa', exact: true});
  await expect(confirm).toBeDisabled();
  await dialog.getByLabel(/Lý do khóa/).fill('Browser acceptance lock');
  await confirm.evaluate((button: HTMLButtonElement) => {button.click(); button.click();});
  await expect(page.getByText('Đã khóa tài khoản và thu hồi các phiên đăng nhập.', {exact: true})).toBeVisible();
  expect(lockRequests).toBe(1);
  expect((await request.get(`${backend}/api/v1/me`, {headers: {Authorization: `Bearer ${userTokens.accessToken}`}})).status()).toBe(401);
  expect((await request.post(`${backend}/api/v1/auth/refresh`, {data: {refreshToken: userTokens.refreshToken}})).status()).toBe(401);
  expect((await request.post(`${backend}/api/v1/auth/login`, {data: {email: memberEmail, password: memberPassword}})).status()).toBe(401);
  await page.getByRole('button', {name: 'Mở khóa tài khoản', exact: true}).click();
  await dialog.getByLabel(/Lý do mở khóa/).fill('Browser acceptance unlock');
  await dialog.getByRole('button', {name: 'Xác nhận mở khóa', exact: true}).click();
  await expect(page.getByText('Đã mở khóa tài khoản. Người dùng cần đăng nhập lại.', {exact: true})).toBeVisible();
  expect((await request.get(`${backend}/api/v1/me`, {headers: {Authorization: `Bearer ${userTokens.accessToken}`}})).status()).toBe(401);
  expect((await request.post(`${backend}/api/v1/auth/login`, {data: {email: memberEmail, password: memberPassword}})).status()).toBe(200);
  await page.getByRole('link', {name: 'Xem nhật ký tài khoản →'}).click();
  await expect(page.getByLabel('ID người dùng', {exact: true})).toHaveValue(memberId);
  await expect(page.getByRole('cell', {name: 'Browser acceptance lock', exact: true})).toBeVisible();
  await expect(page.getByRole('cell', {name: 'Browser acceptance unlock', exact: true})).toBeVisible();
  await page.getByLabel('Thao tác', {exact: true}).selectOption('USER_LOCKED');
  await page.getByRole('button', {name: 'Áp dụng', exact: true}).click();
  await expect(page.getByRole('cell', {name: 'Browser acceptance unlock', exact: true})).toHaveCount(0);
  await page.screenshot({path: `${screenshots}/05-audit.png`, fullPage: true});
});

test('a real concurrent status change shows 409 and requires reload without replaying the write', async ({page, request}) => {
  await adminLogin(page); await openMember(page);
  await page.getByRole('button', {name: 'Khóa tài khoản', exact: true}).click();
  const dialog = page.getByRole('dialog'); await dialog.getByLabel(/Lý do khóa/).fill('Browser stale version attempt');
  const headers = await adminSession(request);
  const snapshot = await (await request.get(`${backend}/api/v1/admin/users/${memberId}`, {headers})).json();
  expect((await request.post(`${backend}/api/v1/admin/users/${memberId}/lock`, {headers, data: {version: snapshot.version, reason: 'Concurrent API writer in isolated test'}})).status()).toBe(200);
  await dialog.getByRole('button', {name: 'Xác nhận khóa', exact: true}).click();
  await expect(dialog.getByRole('alert')).toContainText('Tài khoản đã thay đổi');
  await dialog.getByRole('button', {name: 'Tải lại tài khoản'}).click();
  await expect(dialog.getByRole('button', {name: 'Xác nhận khóa', exact: true})).toBeDisabled();
  await dialog.getByRole('button', {name: 'Hủy', exact: true}).click();
  await expect(page.getByRole('button', {name: 'Mở khóa tài khoản', exact: true})).toBeVisible();
  expect((await request.post(`${backend}/api/v1/auth/logout`, {headers})).status()).toBe(204);
});

test('an uncertain write is not retried and requires an explicit data reload', async ({page}) => {
  let attempts = 0;
  await page.route(`**/api/v1/admin/users/${memberId}/lock`, async route => {attempts++; await route.abort('failed');});
  await adminLogin(page); await openMember(page);
  await page.getByRole('button', {name: 'Khóa tài khoản', exact: true}).click();
  const dialog = page.getByRole('dialog'); await dialog.getByLabel(/Lý do khóa/).fill('Simulated transport failure, isolated test');
  await dialog.getByRole('button', {name: 'Xác nhận khóa', exact: true}).click();
  await expect(dialog.getByRole('alert')).toContainText('Chưa xác nhận được trạng thái mới');
  expect(attempts).toBe(1);
  await dialog.getByRole('button', {name: 'Tải lại tài khoản'}).click();
  await expect(dialog.getByRole('button', {name: 'Xác nhận khóa', exact: true})).toBeEnabled(); expect(attempts).toBe(1);
  await dialog.getByRole('button', {name: 'Hủy', exact: true}).click();
});

test('server errors show a retry state and return to real dashboard data', async ({page}) => {
  let first = true;
  await page.route('**/api/v1/admin/dashboard', async route => {
    if (first) {first = false; await route.fulfill({status: 500, json: {code: 'INTERNAL_ERROR', message: 'Injected test fault', fieldErrors: [], traceId: 'fixture-trace'}});}
    else await route.continue();
  });
  await adminLogin(page);
  await expect(page.getByRole('alert')).toContainText('Chưa tải được dữ liệu');
  await page.getByRole('button', {name: 'Thử lại', exact: true}).click();
  await expect(page.locator('.stat-card').first().locator('strong')).toHaveText('25');
});

test('token expiry triggers exactly one real refresh and the GET succeeds', async ({page}) => {
  let refreshes = 0; let first = true;
  page.on('request', req => {if (req.url().endsWith('/api/v1/auth/refresh')) refreshes++;});
  await page.route('**/api/v1/admin/dashboard', async route => {
    if (first) {first = false; await route.fulfill({status: 401, json: {code: 'TOKEN_EXPIRED', message: 'Injected expiry', fieldErrors: [], traceId: 'fixture-expiry'}});}
    else await route.continue();
  });
  await adminLogin(page); await expect(page.locator('.stat-card').first().locator('strong')).toHaveText('25');
  expect(refreshes).toBe(1);
});

test('a revoked session returns to login without trying refresh', async ({page, request}) => {
  let bearer = ''; let refreshes = 0;
  page.on('request', req => {
    if (req.url().includes('/api/v1/admin/')) bearer = req.headers().authorization || bearer;
    if (req.url().endsWith('/api/v1/auth/refresh')) refreshes++;
  });
  await adminLogin(page); await expect(page.locator('.stat-card')).toHaveCount(4);
  expect((await request.post(`${backend}/api/v1/auth/logout`, {headers: {Authorization: bearer}})).status()).toBe(204);
  await page.getByRole('button', {name: 'Làm mới', exact: true}).click();
  await expect(page.getByRole('heading', {name: 'Đăng nhập quản trị'})).toBeVisible(); expect(refreshes).toBe(0);
});

test('responsive layout and navigation work on a narrow browser viewport', async ({page}) => {
  await page.setViewportSize({width: 390, height: 844}); await adminLogin(page);
  await expect(page.locator('.stat-card')).toHaveCount(4);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBe(true);
  await page.getByRole('link', {name: 'Người dùng', exact: true}).click(); await expect(page.locator('tbody tr')).toHaveCount(20);
  await page.screenshot({path: `${screenshots}/06-responsive.png`, fullPage: true});
  const layout = await page.evaluate(() => ({width: innerWidth, scroll: document.documentElement.scrollWidth,
    overflowing: [...document.querySelectorAll<HTMLElement>('body *')].filter(el => el.getBoundingClientRect().right > innerWidth + 1 && !el.closest('.table-scroll'))
      .slice(0, 12).map(el => ({tag: el.tagName, className: el.className, right: el.getBoundingClientRect().right}))}));
  if (layout.scroll > layout.width + 1) console.log('Responsive layout diagnostics:', JSON.stringify(layout));
  expect(layout.scroll <= layout.width + 1).toBe(true);
});
