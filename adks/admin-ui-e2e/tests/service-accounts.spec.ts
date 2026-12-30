import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded } from './support/mr';
import { idle, menuOption, said, selectPortfolio, signIn } from './support/admin';

/**
 * The Service accounts page: a card for each, with what it reaches, and resetting its keys or deleting it asked about
 * inside the card. Seeded, and checked, through the MR API.
 */

let mr: MrApi;
let seeded: Seeded;

test.beforeEach(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
  const response = await mr.send('PUT', `/portfolio/${seeded.portfolio.id}/service-account`, {
    ...(await account()), permissions: [{ environmentId: seeded.environment.id, permissions: ['READ'] }],
  });
  expect(response.ok()).toBe(true);
});

test.afterEach(async () => {
  await mr?.dispose();
});

async function account() {
  return (await mr.send('GET', `/service-account/${seeded.serviceAccount.id}?includePermissions=true`)).json();
}

/** The two keys of the service account: resetting one kind changes only that one. */
async function keys(): Promise<{ client: string; server: string }> {
  const { apiKeyClientSide, apiKeyServerSide } = await account();
  expect(apiKeyClientSide && apiKeyServerSide).toBeTruthy();
  return { client: apiKeyClientSide, server: apiKeyServerSide };
}

async function openServiceAccounts(page: Page) {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'serviceAccounts').click();
  await idle(page);
}

test('resetting the server keys says what it affects, and leaves the client keys working', async ({ page }) => {
  const name = seeded.serviceAccount.name;
  const before = await keys();
  await openServiceAccounts(page);
  await page.getByTestId(`sa-reset-${name}`).click();
  await expect(page.getByText(`Affects ${seeded.application.name} (${seeded.environment.name}).`)).toBeVisible();
  await page.getByTestId('confirm-keep').click();
  await expect(page.getByTestId('sa-confirm-reset-server')).toHaveCount(0);
  expect(await keys()).toEqual(before);

  await page.getByTestId(`sa-reset-${name}`).click();
  await page.getByTestId('sa-confirm-reset-server').click();
  await expect(said(page, `${name} has new server keys`)).toBeVisible();
  const after = await keys();
  expect(after.client).toBe(before.client);
  expect(after.server).not.toBe(before.server);

  await page.getByTestId('sa-see-keys').click();
  await expect(page).toHaveURL(/api-keys/);
});

test('an application opens where the access to it is changed', async ({ page }) => {
  await openServiceAccounts(page);
  await page.getByTestId(`sa-application-${seeded.serviceAccount.name}-${seeded.application.name}`).click();
  await expect(page.getByTestId(`sa-level-${seeded.environment.name}-view`)).toBeChecked();
});

test('a service account is deleted only once that is confirmed', async ({ page }) => {
  const name = seeded.serviceAccount.name;
  await openServiceAccounts(page);
  await page.getByTestId(`sa-delete-${name}`).click();
  await page.getByTestId('sa-confirm-delete').click();
  await expect(said(page, `Service account '${name}' deleted!`)).toBeVisible();
  await expect(page.getByTestId(`sa-reset-${name}`)).toHaveCount(0);
  expect((await mr.send('GET', `/service-account/${seeded.serviceAccount.id}`)).status()).toBe(404);
});
