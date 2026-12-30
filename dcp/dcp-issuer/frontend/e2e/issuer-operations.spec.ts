import { expect, Page, test } from '@playwright/test';

const adminUsername = process.env['ISSUER_ADMIN_USERNAME'] || 'issuer-admin';
const adminPassword = process.env['ISSUER_ADMIN_PASSWORD'] || 'test-admin-password';

async function loginAsAdmin(page: Page): Promise<void> {
  await page.goto('/ui/login');
  await page.getByTestId('username-input').fill(adminUsername);
  await page.getByTestId('password-input').fill(adminPassword);
  await page.getByTestId('login-submit').click();
  await expect(page).toHaveURL(/\/ui\/home/);
}

test.describe('DCP Issuer DID Document, Key Management & Status Lists UI', () => {
  test('displays live Issuer DID Document from /.well-known/did.json', async ({ page }) => {
    await loginAsAdmin(page);

    await page.getByTestId('nav-did-document').click();
    await expect(page).toHaveURL(/\/ui\/did-document/);
    await expect(page.getByTestId('did-heading')).toHaveText('Issuer DID Document');
    await expect(page.getByTestId('did-id')).toContainText('did:web:');
    await expect(page.getByTestId('did-verification-methods')).toBeVisible();
    await expect(page.getByTestId('did-services')).toContainText('IssuerService');
    await expect(page.getByTestId('did-raw-json')).toContainText('"verificationMethod"');
  });

  test('lists signing keys and rotates active key after confirmation', async ({ page }) => {
    await loginAsAdmin(page);

    let rotated = false;
    await page.route('**/api/issuer/key**', async (route) => {
      const url = new URL(route.request().url());
      const method = route.request().method();

      if (method === 'GET' && url.pathname === '/api/issuer/key') {
        const keys = rotated
          ? [
              {
                id: 'key-2',
                alias: 'issuer-rotated-2',
                active: true,
                archived: false,
                createdAt: '2026-12-29T11:30:00Z',
                archivedAt: null,
              },
              {
                id: 'key-1',
                alias: 'issuer',
                active: false,
                archived: true,
                createdAt: '2026-12-29T10:00:00Z',
                archivedAt: '2026-12-29T11:30:00Z',
              },
            ]
          : [
              {
                id: 'key-1',
                alias: 'issuer',
                active: true,
                archived: false,
                createdAt: '2026-12-29T10:00:00Z',
                archivedAt: null,
              },
            ];
        await route.fulfill({ json: keys });
        return;
      }

      if (method === 'POST' && url.pathname === '/api/issuer/key/rotate') {
        rotated = true;
        await route.fulfill({
          status: 200,
          contentType: 'text/plain',
          body: 'Key rotated. New alias: issuer-rotated-2',
        });
        return;
      }

      await route.continue();
    });

    await page.getByTestId('nav-keys').click();
    await expect(page).toHaveURL(/\/ui\/keys/);
    await expect(page.getByTestId('keys-table')).toContainText('issuer');
    await expect(page.getByTestId('keys-table')).toContainText('ACTIVE');

    await page.getByTestId('rotate-key-btn').click();
    await page.getByTestId('confirm-dialog-btn').click();

    await expect(page.getByTestId('keys-table')).toContainText('issuer-rotated-2');
    await expect(page.getByTestId('keys-table')).toContainText('ARCHIVED');
  });

  test('navigates to Status Lists, views detail, validates index, and revokes an entry', async ({
    page,
  }) => {
    await loginAsAdmin(page);

    // First verify live empty state from backend
    await page.getByTestId('nav-status-lists').click();
    await expect(page).toHaveURL(/\/ui\/status-lists/);
    await expect(page.getByTestId('status-lists-empty')).toBeVisible();

    let revokedIndices = [0];
    await page.route('**/api/issuer/status-lists**', async (route) => {
      const url = new URL(route.request().url());
      const method = route.request().method();

      const summary = {
        id: 'list-abc',
        url: 'http://localhost:8084/issuer/status/list-abc',
        issuerDid: 'did:web:localhost%3A8084:issuer',
        statusPurpose: 'revocation',
        profile: 'vc11-sl2021/jwt',
        size: 131072,
        allocatedCount: 5,
        revokedCount: revokedIndices.length,
        createdAt: '2026-12-29T10:00:00Z',
      };

      if (method === 'GET' && url.pathname === '/api/issuer/status-lists') {
        await route.fulfill({ json: [summary] });
        return;
      }

      if (method === 'GET' && url.pathname === '/api/issuer/status-lists/list-abc') {
        await route.fulfill({ json: { ...summary, revokedIndices } });
        return;
      }

      if (method === 'POST' && url.pathname === '/api/issuer/status-lists/list-abc/entries/2/revoke') {
        if (!revokedIndices.includes(2)) {
          revokedIndices = [...revokedIndices, 2].sort((a, b) => a - b);
        }
        await route.fulfill({ json: { status: 'REVOKED' } });
        return;
      }

      await route.continue();
    });

    await page.getByTestId('refresh-status-lists-btn').click();
    await expect(page.getByTestId('status-lists-table')).toContainText('list-abc');

    await page.getByTestId('view-status-list-list-abc').click();
    await expect(page).toHaveURL(/\/ui\/status-lists\/list-abc/);
    await expect(page.getByTestId('revoked-indices')).toContainText('#0');

    await page.getByTestId('revoke-index-input').fill('99');
    await page.getByTestId('revoke-entry-btn').click();
    await expect(page.getByTestId('revoke-validation-error')).toContainText('not been allocated');

    await page.getByTestId('revoke-index-input').fill('2');
    await page.getByTestId('revoke-entry-btn').click();
    await page.getByTestId('confirm-dialog-btn').click();

    await expect(page.getByTestId('revoked-indices')).toContainText('#2');
    await expect(page.getByTestId('status-list-revoked-count')).toHaveText('2');
  });
});
