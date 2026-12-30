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

test.describe('DCP Issuer Credential Requests UI', () => {
  test('navigates to Credential Requests via sidenav and loads live empty list from backend', async ({
    page,
  }) => {
    await loginAsAdmin(page);

    await page.getByTestId('nav-requests').click();
    await expect(page).toHaveURL(/\/ui\/requests/);
    await expect(page.getByTestId('requests-heading')).toHaveText('Credential Requests');
    await expect(page.getByTestId('requests-empty')).toBeVisible();
  });

  test('lists requests, filters by status, views details, and approves a request', async ({ page }) => {
    await loginAsAdmin(page);

    let requestStatus: 'RECEIVED' | 'ISSUED' = 'RECEIVED';
    let capturedApproveBody: unknown = null;
    const sampleRequest = {
      issuerPid: 'req-approve-1',
      holderPid: 'holder-pid-100',
      holderDid: 'did:web:holder.example',
      credentialIds: ['urn:uuid:membership-cred', 'urn:uuid:org-cred'],
      status: requestStatus,
      rejectionReason: null,
      createdAt: '2026-12-29T10:00:00Z',
    };

    await page.route('**/api/issuer/requests**', async (route) => {
      const url = new URL(route.request().url());
      const method = route.request().method();

      if (method === 'GET' && url.pathname === '/api/issuer/requests') {
        const statusParam = url.searchParams.get('status');
        const current = { ...sampleRequest, status: requestStatus };
        const items = !statusParam || statusParam === current.status ? [current] : [];
        await route.fulfill({ json: items });
        return;
      }

      if (method === 'GET' && url.pathname === '/api/issuer/requests/req-approve-1') {
        await route.fulfill({ json: { ...sampleRequest, status: requestStatus } });
        return;
      }

      if (method === 'POST' && url.pathname === '/api/issuer/requests/req-approve-1/approve') {
        capturedApproveBody = route.request().postDataJSON();
        requestStatus = 'ISSUED';
        await route.fulfill({ json: { status: 'ISSUED' } });
        return;
      }

      await route.continue();
    });

    await page.getByTestId('nav-requests').click();
    await expect(page.getByTestId('requests-table')).toBeVisible();
    await expect(page.getByTestId('request-row-req-approve-1')).toContainText('RECEIVED');

    await page.getByTestId('status-filter').click();
    await page.getByRole('option', { name: 'Rejected' }).click();
    await expect(page.getByTestId('requests-empty')).toBeVisible();

    await page.getByTestId('status-filter').click();
    await page.getByRole('option', { name: 'Received' }).click();
    await expect(page.getByTestId('view-request-req-approve-1')).toBeVisible();

    await page.getByTestId('view-request-req-approve-1').click();
    await expect(page).toHaveURL(/\/ui\/requests\/req-approve-1/);
    await expect(page.getByTestId('detail-issuer-pid')).toHaveText('req-approve-1');
    await expect(page.getByTestId('detail-holder-did')).toHaveText('did:web:holder.example');
    await expect(page.getByTestId('detail-credential-ids')).toContainText('urn:uuid:membership-cred');

    await page.getByTestId('approve-request-btn').click();
    await page.getByRole('button', { name: 'Additional Custom Claims (JSON)' }).click();
    await expect(page.getByTestId('approve-custom-claims')).toBeVisible();
    await page.getByTestId('approve-custom-claims').fill('{invalid');
    await page.getByTestId('confirm-approve-btn').click();
    await expect(page.getByTestId('approve-dialog-error')).toContainText('Invalid JSON');

    await page.getByTestId('approve-custom-claims').fill('{"country_code":"IT"}');
    await page.getByTestId('confirm-approve-btn').click();

    await expect(page.getByTestId('detail-status')).toHaveText('ISSUED');
    await expect(page.getByTestId('approve-request-btn')).toHaveCount(0);
    expect(capturedApproveBody).toEqual({ customClaims: { country_code: 'IT' } });
  });

  test('rejects a credential request with a mandatory reason', async ({ page }) => {
    await loginAsAdmin(page);

    let requestStatus: 'RECEIVED' | 'REJECTED' = 'RECEIVED';
    let rejectionReason: string | null = null;
    let capturedRejectBody: unknown = null;

    await page.route('**/api/issuer/requests/req-reject-1**', async (route) => {
      const url = new URL(route.request().url());
      const method = route.request().method();

      if (method === 'GET' && url.pathname === '/api/issuer/requests/req-reject-1') {
        await route.fulfill({
          json: {
            issuerPid: 'req-reject-1',
            holderPid: 'holder-pid-200',
            holderDid: 'did:web:holder2.example',
            credentialIds: ['urn:uuid:membership-cred'],
            status: requestStatus,
            rejectionReason,
            createdAt: '2026-12-29T10:15:00Z',
          },
        });
        return;
      }

      if (method === 'POST' && url.pathname === '/api/issuer/requests/req-reject-1/reject') {
        capturedRejectBody = route.request().postDataJSON();
        requestStatus = 'REJECTED';
        rejectionReason = (capturedRejectBody as { reason: string }).reason;
        await route.fulfill({ json: { status: 'REJECTED' } });
        return;
      }

      await route.continue();
    });

    await page.goto('/ui/requests/req-reject-1');
    await expect(page.getByTestId('detail-status')).toHaveText('RECEIVED');

    await page.getByTestId('reject-request-btn').click();
    await page.getByTestId('confirm-reject-btn').click();
    await expect(page.getByTestId('reject-dialog-error')).toContainText('Rejection reason is required');

    await page.getByTestId('reject-reason-input').fill('Missing membership verification');
    await page.getByTestId('confirm-reject-btn').click();

    await expect(page.getByTestId('detail-status')).toHaveText('REJECTED');
    await expect(page.getByTestId('detail-rejection-reason')).toHaveText(
      'Missing membership verification'
    );
    await expect(page.getByTestId('reject-request-btn')).toHaveCount(0);
    expect(capturedRejectBody).toEqual({ reason: 'Missing membership verification' });
  });
});
