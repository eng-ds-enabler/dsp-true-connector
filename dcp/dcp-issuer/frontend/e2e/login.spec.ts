import { expect, test } from '@playwright/test';

const adminUsername = process.env['ISSUER_ADMIN_USERNAME'] || 'issuer-admin';
const adminPassword = process.env['ISSUER_ADMIN_PASSWORD'] || 'test-admin-password';

test.describe('DCP Issuer UI login flow', () => {
  test('redirects root and protected home route to login when unauthenticated', async ({ page }) => {
    await page.goto('/');
    await expect(page).toHaveURL(/\/ui\/login/);
    await expect(page.getByRole('heading', { name: 'DCP Issuer' })).toBeVisible();

    await page.goto('/ui/home');
    await expect(page).toHaveURL(/\/ui\/login/);
  });

  test('shows validation errors when submitting empty login form', async ({ page }) => {
    await page.goto('/ui/login');
    await page.getByTestId('login-submit').click();

    await expect(page.getByTestId('username-error')).toContainText('Username is required.');
    await expect(page.getByTestId('password-error')).toContainText('Password is required.');
    await expect(page).toHaveURL(/\/ui\/login/);
  });

  test('shows error message on invalid credentials and stays on login page', async ({ page }) => {
    await page.goto('/ui/login');

    const passwordInput = page.getByTestId('password-input');
    await page.getByTestId('username-input').fill(adminUsername);
    await passwordInput.fill('wrong-password');

    await expect(passwordInput).toHaveAttribute('type', 'password');
    await page.getByTestId('toggle-password-btn').click();
    await expect(passwordInput).toHaveAttribute('type', 'text');

    await page.getByTestId('login-submit').click();

    const errorBanner = page.getByTestId('login-error');
    await expect(errorBanner).toBeVisible();
    await expect(errorBanner).toContainText('Invalid username or password');
    await expect(page).toHaveURL(/\/ui\/login/);
  });

  test('logs in with valid credentials, displays Hello world Issuer, and logs out', async ({ page }) => {
    await page.goto('/ui/login');

    await page.getByTestId('username-input').fill(adminUsername);
    await page.getByTestId('password-input').fill(adminPassword);
    await page.getByTestId('login-submit').click();

    await expect(page).toHaveURL(/\/ui\/home/);
    await expect(page.getByTestId('welcome-heading')).toHaveText('Hello world Issuer');
    await expect(page.getByTestId('logged-in-user')).toContainText(adminUsername);

    await page.getByTestId('logout-btn').click();
    await expect(page).toHaveURL(/\/ui\/login/);

    await page.goto('/ui/home');
    await expect(page).toHaveURL(/\/ui\/login/);
  });
});
