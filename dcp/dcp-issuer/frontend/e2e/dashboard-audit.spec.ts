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

test.describe('DCP Issuer Dashboard & Audit Trail UI', () => {
  test('displays live Dashboard metrics, health status, and supported credentials', async ({ page }) => {
    await loginAsAdmin(page);

    await expect(page.getByTestId('dashboard-heading')).toHaveText('Issuer Dashboard');
    await expect(page.getByTestId('metric-health')).toContainText('UP');
    await expect(page.getByTestId('dashboard-issuer-did')).toContainText('did:web:');
    await expect(page.getByTestId('supported-credentials-table')).toBeVisible();
  });

  test('navigates to Audit Trail via sidenav and filters audit events by type', async ({ page }) => {
    await loginAsAdmin(page);

    await page.getByTestId('nav-audit').click();
    await expect(page).toHaveURL(/\/ui\/audit/);
    await expect(page.getByTestId('audit-heading')).toHaveText('Audit Trail');

    await page.route('**/api/issuer/audit**', async (route) => {
      const url = new URL(route.request().url());
      const eventType = url.searchParams.get('eventType');
      const allEvents = [
        {
          id: 'ev-1',
          eventType: 'CREDENTIAL_APPROVED',
          timestamp: '2026-12-29T11:45:00Z',
          description: 'Approved credential request req-1',
          source: 'issuer',
          holderDid: 'did:web:holder.example',
          issuerDid: 'did:web:localhost%3A8084:issuer',
          credentialTypes: ['MembershipCredential'],
          requestId: 'req-1',
          details: {},
        },
        {
          id: 'ev-2',
          eventType: 'KEY_ROTATED',
          timestamp: '2026-12-29T11:40:00Z',
          description: 'Rotated issuer signing key',
          source: 'issuer',
          holderDid: null,
          issuerDid: 'did:web:localhost%3A8084:issuer',
          credentialTypes: [],
          requestId: null,
          details: {},
        },
      ];
      const filtered = eventType ? allEvents.filter((e) => e.eventType === eventType) : allEvents;
      await route.fulfill({ json: filtered });
    });

    await page.getByTestId('refresh-audit-btn').click();
    await expect(page.getByTestId('audit-table')).toContainText('CREDENTIAL_APPROVED');
    await expect(page.getByTestId('audit-table')).toContainText('KEY_ROTATED');

    await page.getByTestId('audit-type-filter').click();
    await page.getByRole('option', { name: 'Key Rotated' }).click();
    await expect(page.getByTestId('audit-table')).toContainText('KEY_ROTATED');
    await expect(page.getByTestId('audit-table')).not.toContainText('CREDENTIAL_APPROVED');
  });
});
