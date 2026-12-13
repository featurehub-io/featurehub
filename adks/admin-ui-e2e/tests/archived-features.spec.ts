import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { idle, openFeatureMenu, openFeatures, selectPortfolio, signIn } from './support/admin';

/**
 * Deleting a feature archives it: it leaves the features table, comes back greyed out under "Show archived", where its
 * values cannot be opened, and Restore makes it a live feature again.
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

/** The row of the feature called [key] in the features table: "{name} {name} {type}". */
function featureRow(page: Page, key: string) {
  return page.getByRole('group', { name: new RegExp(`^${key} `) });
}

/** The "Show archived" switch above the features table: a group holding its checkbox. */
function showArchived(page: Page) {
  return page.getByRole('group', { name: 'Show archived' });
}

test('a deleted feature is archived, shown under Show archived, and restored', async ({ page }) => {
  const key = `sticky_rice_${uniqueSuffix()}`;
  const other = `mango_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, key);
  await mr.createFeature(seeded.application.id, other);

  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await openFeatures(page, seeded.application.name);
  await expect(showArchived(page).getByRole('checkbox')).not.toBeChecked();

  await openFeatureMenu(page, key);
  await page.getByRole('menuitem', { name: 'Delete' }).click();
  const confirm = page.getByRole('alertdialog');
  await expect(confirm).toContainText(`delete the feature '${key}'`);
  await expect(confirm).toContainText('You can restore it later');
  await confirm.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect(page.getByText(`Feature '${key}' deleted!`).first()).toBeVisible();
  await idle(page);

  await expect(featureRow(page, key)).toHaveCount(0);
  await expect(featureRow(page, other)).toBeVisible();
  await expect.poll(() => mr.featureKeys(seeded.application.id)).not.toContain(key);

  await showArchived(page).click();
  await idle(page);
  await expect(showArchived(page).getByRole('checkbox')).toBeChecked();
  const archived = featureRow(page, key);
  await expect(archived.getByRole('checkbox', { name: 'Archived' })).toBeVisible();
  // an archived feature has Restore instead of its "Show more" menu, and its values cannot be opened
  await expect(archived.getByRole('button', { name: 'Show more' })).toHaveCount(0);
  await expect(page.getByTestId(`feature-value-${key}-${seeded.environment.name}`)).not.toHaveRole('button');
  await expect(featureRow(page, other).getByRole('checkbox', { name: 'Archived' })).toHaveCount(0);

  await archived.getByRole('button', { name: 'Restore' }).click();
  const restore = page.getByRole('alertdialog');
  await expect(restore).toContainText(`Restore feature '${key}'?`);
  await restore.getByRole('button', { name: 'Restore' }).click();
  await expect(page.getByText(`Feature '${key}' restored!`).first()).toBeVisible();
  await idle(page);

  await expect(featureRow(page, key).getByRole('checkbox', { name: 'Archived' })).toHaveCount(0);
  await expect(featureRow(page, key).getByRole('button', { name: 'Show more' })).toBeVisible();
  await expect(page.getByTestId(`feature-value-${key}-${seeded.environment.name}`)).toHaveRole('button');
  await expect.poll(() => mr.featureKeys(seeded.application.id)).toContain(key);
});
