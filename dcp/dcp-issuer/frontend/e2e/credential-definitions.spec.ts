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

test.describe('DCP Issuer Verifiable Credential Definitions UI', () => {
  test('creates DRAFT VC with hybrid claim rule, edits, activates, and verifies Dashboard visibility', async ({
    page,
  }) => {
    await loginAsAdmin(page);

    const uniqueSuffix = Date.now();
    const credType = `MembershipE2E_${uniqueSuffix}`;
    const credId = `urn:uuid:e2e-${uniqueSuffix}`;

    // Navigate via sidenav
    await page.getByTestId('nav-credentials').click();
    await expect(page).toHaveURL(/\/ui\/credentials/);
    await expect(page.getByTestId('credentials-heading')).toHaveText('Verifiable Credentials');

    // Create DRAFT VC with membership allowedValues INTERNAL, EXTERNAL, OWNER
    await page.getByTestId('create-credential-btn').click();
    await expect(page).toHaveURL(/\/ui\/credentials\/new/);

    await page.getByTestId('input-credential-type').fill(credType);
    await page.getByTestId('input-credential-id').fill(credId);
    await page
      .getByTestId('input-credential-schema')
      .fill('https://example.org/schemas/membership-e2e.json');
    await page.getByTestId('input-offer-reason').fill('issuance');

    await page.getByTestId('add-claim-btn').click();
    await page.getByTestId('claim-name-input').fill('membership');
    await page.getByTestId('claim-required-checkbox').click();
    await page.getByTestId('claim-allowed-values-input').fill('INTERNAL, EXTERNAL, OWNER');
    await page.getByTestId('add-allowed-value-btn').click();

    await page.getByTestId('submit-credential-btn').click();
    await expect(page).toHaveURL(/\/ui\/credentials$/);

    const row = page.locator('tr', { hasText: credType });
    await expect(row).toBeVisible();
    await expect(row.getByTestId('credential-status-badge')).toHaveText('DRAFT');

    // Verify DRAFT is hidden from Dashboard Supported Credentials
    await page.getByTestId('nav-home').click();
    await expect(page).toHaveURL(/\/ui\/home/);
    await expect(page.getByTestId('supported-credentials-table')).not.toContainText(credType);

    // Navigate back via Dashboard Manage Credentials button and edit DRAFT
    await page.getByTestId('dashboard-credentials-link').click();
    await expect(page).toHaveURL(/\/ui\/credentials/);

    const draftRow = page.locator('tr', { hasText: credType });
    await draftRow.getByTestId('edit-credential-btn').click();
    await expect(page).toHaveURL(/\/edit$/);

    await page.getByTestId('input-offer-reason').fill('reissue');
    await page.getByTestId('submit-credential-btn').click();
    await expect(page.getByTestId('detail-credential-type')).toHaveText(credType);
    await expect(page.locator('body')).toContainText('reissue');

    // Activate VC -> Edit becomes disabled and VC appears on Dashboard
    await page.getByTestId('detail-toggle-status-btn').click();
    await expect(page.getByTestId('detail-status-badge')).toHaveText('ACTIVE');
    await expect(page.getByTestId('detail-edit-btn')).toHaveAttribute('aria-disabled', 'true');

    await page.getByTestId('nav-home').click();
    await expect(page.getByTestId('supported-credentials-table')).toContainText(credType);

    // Clean up: deactivate and hard-delete the unissued test VC
    await page.getByTestId('nav-credentials').click();
    const activeRow = page.locator('tr', { hasText: credType });
    await activeRow.getByTestId('toggle-status-btn').click();
    await expect(activeRow.getByTestId('credential-status-badge')).toHaveText('DRAFT');

    await activeRow.getByTestId('delete-credential-btn').click();
    await page.getByTestId('confirm-dialog-btn').click();
    await expect(page.locator('tr', { hasText: credType })).toHaveCount(0);
  });

  test('shows cascade-revoke confirmation count and transitions issued VC to REVOKED', async ({
    page,
  }) => {
    await loginAsAdmin(page);

    let revoked = false;
    const issuedDef = {
      id: 'urn:uuid:e2e-issued-1',
      credentialType: 'IssuedMembershipCredential',
      credentialSchema: 'https://example.org/schemas/membership.json',
      offerReason: 'issuance',
      bindingMethods: ['did:web'],
      profile: 'vc20-bssl/jwt',
      issuancePolicy: null,
      defaultClaims: { membership: 'EXTERNAL' },
      claimRules: [
        {
          name: 'membership',
          required: true,
          overridable: true,
          allowedValues: ['INTERNAL', 'EXTERNAL', 'OWNER'],
          pattern: null,
        },
      ],
      status: 'ACTIVE',
      createdAt: '2026-12-30T10:00:00Z',
      updatedAt: '2026-12-30T10:00:00Z',
      activatedAt: '2026-12-30T10:01:00Z',
      revokedAt: null,
      issuedCount: 2,
      activeIssuedCount: 2,
      revokedIssuedCount: 0,
      pendingRequestCount: 0,
      editable: false,
      nonEditableReason: 'Cannot update credential definition after issuance to 2 holder(s)',
      deleteAction: 'CASCADE_REVOKE',
    };

    await page.route('**/api/issuer/credentials', async (route) => {
      if (route.request().method() === 'GET') {
        await route.fulfill({
          json: [
            revoked
              ? {
                  ...issuedDef,
                  status: 'REVOKED',
                  activeIssuedCount: 0,
                  revokedIssuedCount: 2,
                  revokedAt: '2026-12-30T11:00:00Z',
                }
              : issuedDef,
          ],
        });
        return;
      }
      await route.continue();
    });

    await page.route('**/api/issuer/credentials/urn%3Auuid%3Ae2e-issued-1', async (route) => {
      if (route.request().method() === 'DELETE') {
        revoked = true;
        await route.fulfill({ json: { action: 'REVOKED', revokedCount: 2 } });
        return;
      }
      await route.continue();
    });

    await page.getByTestId('nav-credentials').click();
    const row = page.locator('tr', { hasText: 'IssuedMembershipCredential' });
    await expect(row).toBeVisible();
    await expect(row.getByTestId('edit-credential-btn')).toBeDisabled();

    await row.getByTestId('delete-credential-btn').click();
    await expect(page.locator('mat-dialog-content')).toContainText('2 active issued credential(s)');
    await page.getByTestId('confirm-dialog-btn').click();

    await expect(row.getByTestId('credential-status-badge')).toHaveText('REVOKED');
  });
});
