import { expect, test } from '@playwright/test';

test('compiled JWT login and session restoration use test API responses', async ({ page }, testInfo) => {
  // Browser-level fixtures exercise the JWT UI flow, not a real Gateway or auth service.
  const errors: string[] = [];
  const calls: string[] = [];
  page.on('pageerror', (error) => errors.push(error.message));
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    calls.push(`${request.method()} ${path}`);
    const json = async (body: unknown, status = 200) => route.fulfill({ status, json: body });
    if (path === '/api/v1/auth/login' && request.method() === 'POST') {
      const body = request.postDataJSON();
      if (body.username !== 'ci-user' || body.password !== 'ci-password') return json({ detail: 'Invalid credentials' }, 401);
      return json({ accessToken: 'ci-access', refreshToken: 'ci-refresh', expiresIn: 900 });
    }
    if (path === '/api/v1/auth/refresh' && request.method() === 'POST') {
      if (request.postDataJSON().refreshToken !== 'ci-refresh') return json({ detail: 'Invalid refresh' }, 401);
      return json({ accessToken: 'ci-access-restored', refreshToken: 'ci-refresh', expiresIn: 900 });
    }
    if (path === '/api/v1/auth/me' && request.method() === 'GET') {
      if (!['Bearer ci-access', 'Bearer ci-access-restored'].includes(request.headers().authorization ?? '')) return json({ detail: 'Unauthorized' }, 401);
      return json({ username: 'ci-user', enabled: true, roles: ['ADMIN'] });
    }
    if (path === '/api/v1/risk/stats' && request.method() === 'GET') {
      if (!['Bearer ci-access', 'Bearer ci-access-restored'].includes(request.headers().authorization ?? '')) return json({ detail: 'Unauthorized' }, 401);
      return json({ total: 10, approved: 6, blocked: 1, review: 3 });
    }
    return json({ detail: 'Not available in browser fixture' }, 503);
  });
  await page.goto('/login');
  await expect(page.getByRole('heading', { name: 'Bienvenue' })).toBeVisible();
  await expect(page.getByLabel('Nom d’utilisateur')).toBeVisible();
  await page.screenshot({ path: testInfo.outputPath('login.png'), fullPage: true, animations: 'disabled' });
  await page.getByLabel('Nom d’utilisateur').fill('ci-user');
  await page.getByLabel('Mot de passe', { exact: true }).fill('ci-password');
  await page.getByRole('button', { name: 'Se connecter' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
  await expect(page.getByText('Transactions évaluées')).toBeVisible();
  await page.reload();
  await expect(page.getByRole('heading', { name: 'Vue d’ensemble' })).toBeVisible();
  await expect(page.getByText('Transactions évaluées')).toBeVisible();
  expect(calls).toContain('POST /api/v1/auth/login');
  expect(calls).toContain('POST /api/v1/auth/refresh');
  expect(calls.filter((call) => call === 'GET /api/v1/auth/me').length).toBeGreaterThanOrEqual(2);
  await expect(page.getByText('Données simulées', { exact: true })).toHaveCount(0);
  await page.screenshot({ path: testInfo.outputPath('dashboard.png'), fullPage: true, animations: 'disabled' });
  expect(errors).toEqual([]);
});

test('welcome image loads and anonymous deep link redirects to login', async ({ page }, testInfo) => {
  await page.goto('/welcome');
  const logo = page.getByRole('img', { name: /FinTech Risk Intelligence/ });
  await expect(logo).toBeVisible();
  await expect.poll(() => logo.evaluate((element) => Number(Reflect.get(element, 'naturalWidth')))).toBeGreaterThan(0);
  await page.screenshot({ path: testInfo.outputPath('welcome.png'), fullPage: true, animations: 'disabled' });
  await page.goto('/transactions');
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole('heading', { name: 'Bienvenue' })).toBeVisible();
});
