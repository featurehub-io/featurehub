import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { escapeRegExp, idle, menuOption, MenuOption, selectApplication, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * The pages no other test opens, used as the superuser: a service account is created, the API Keys page lists one that
 * has access, a feature group and a feature filter are created, and Integrations shows an environment's webhooks.
 */

let mr: MrApi;
let seeded: Seeded;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterAll(async () => {
  await mr?.dispose();
});

async function open(page: Page, option: MenuOption) {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, option).click();
  await idle(page);
}

test('a service account is created', async ({ page }) => {
  const name = `khanom-${uniqueSuffix()}`;
  await open(page, 'serviceAccounts');

  await page.getByRole('button', { name: 'Create new service account' }).click();
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Create new service account' });
  await typeInto(page, dialog.getByRole('textbox', { name: 'Service account name' }), name);
  await typeInto(page, dialog.getByRole('textbox', { name: 'Service account description' }), 'bakes the khanom');
  await dialog.getByRole('button', { name: 'Create', exact: true }).click();

  await expect(page.getByRole('button', { name: `Edit ${name}` })).toBeVisible();
  await expect.poll(async () => (await mr.serviceAccounts(seeded.portfolio.id)).map(s => s.name)).toContain(name);
});

test('an application\'s tile is named by the application first, and then by what it has', async ({ page }) => {
  await mr.createFeature(seeded.application.id, 'chago');
  await mr.createFeature(seeded.application.id, 'fiona');
  await open(page, 'applications');

  // a new application has one environment; the button of the tile's own menu can end its name
  await expect(page.getByRole('group', {
    name: new RegExp(`^${escapeRegExp(seeded.application.name)} always wonder 1 environment 2 features`),
  })).toBeVisible();
});

test('the API Keys page lists a service account once it has access to an environment', async ({ page }) => {
  await mr.setServiceAccountPermissions(seeded.portfolio.id, seeded.serviceAccount.id, seeded.environment.id, ['READ']);
  await open(page, 'apiKeys');
  await selectApplication(page, seeded.application.name);
  await idle(page);

  // a row is a group named by the service account, its permissions and its keys
  await expect(page.getByRole('group', { name: `${seeded.serviceAccount.name} READ Client eval API Key Server eval API Key` }))
    .toBeVisible();
});

test('a feature group is created', async ({ page }) => {
  const name = `Breakfast ${uniqueSuffix()}`;
  await open(page, 'featureGroups');
  await selectApplication(page, seeded.application.name);
  await idle(page);

  await page.getByRole('button', { name: 'Create feature group' }).click();
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Create new Feature Group' });
  await typeInto(page, dialog.getByRole('textbox', { name: 'Feature group name' }), name);
  await typeInto(page, dialog.getByRole('textbox', { name: 'Feature group description' }), 'jok and patongo');
  await dialog.getByRole('button', { name: 'Create', exact: true }).click();

  await expect.poll(() => mr.featureGroupNames(seeded.application.id)).toContain(name);
  // a group is shown as a card named by everything on it, starting with its name
  await expect(page.getByRole('group', { name: new RegExp(`^${name} jok and patongo`) })).toBeVisible();
});

test('a value in a feature group is refused if its feature was locked since the page was opened', async ({ page }) => {
  const key = `pastry_${uniqueSuffix()}`;
  const name = `Pastries ${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, key, 'STRING');
  await mr.unlockFeatureValue(seeded.environment.id, key);
  await mr.createFeatureGroup(seeded.application.id, seeded.environment.id, name, key, 'tofu');
  await open(page, 'featureGroups');
  await selectApplication(page, seeded.application.name);
  await idle(page);
  await page.getByRole('group', { name: new RegExp(`^${name}`) }).click();
  const value = page.getByRole('textbox', { name: key });
  await expect(value).toBeEnabled();

  await mr.setFeatureValue(seeded.environment.id, key, { locked: true });
  await typeInto(page, value, 'char-siu');
  await page.getByRole('button', { name: 'Apply all changes' }).click();

  await expect(page.getByText('Nothing was saved')).toBeVisible();
  await expect(page.getByText(`Locked: ${key}`)).toBeVisible();
  expect(await mr.featureGroupValue(seeded.application.id, name, key)).toBe('tofu');
});

test('a feature filter is created', async ({ page }) => {
  const name = `bakery-${uniqueSuffix()}`;
  await open(page, 'featureFilters');
  await expect(page.getByText('No filters were found in the portfolio.')).toBeVisible();

  await page.getByRole('button', { name: 'Create New Feature Filter' }).click();
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Create New Feature Filter' });
  await typeInto(page, dialog.getByRole('textbox', { name: 'Filter name' }), name);
  await typeInto(page, dialog.getByRole('textbox', { name: 'Filter description' }), 'only bakery features');
  await dialog.getByRole('button', { name: 'Create', exact: true }).click();

  await expect.poll(() => mr.featureFilterNames(seeded.portfolio.id)).toContain(name);
  await expect(page.getByText('No filters were found in the portfolio.')).toHaveCount(0);
  await expect(page.getByText(name, { exact: true }).first()).toBeVisible();
});

test('Integrations shows the webhooks sent from an environment', async ({ page }) => {
  await open(page, 'integrations');
  await selectApplication(page, seeded.application.name);
  await idle(page);

  await expect(page.getByRole('tab', { name: 'Integrations' })).toHaveAttribute('aria-selected', 'true');
  // named with its policy, whose colour it is shown in
  await expect(page.getByRole('button', { name: `Policy: production ${seeded.environment.name}`, exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Webhook: Feature updates' })).toBeVisible();
  // nothing has been sent from a new environment
  await expect(page.getByRole('columnheader', { name: 'HTTP Code' })).toBeVisible();
  await expect(page.getByText('0–0 of 0')).toBeVisible();
});
