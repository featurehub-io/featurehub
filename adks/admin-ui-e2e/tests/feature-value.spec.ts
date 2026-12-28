import { expect, test } from '@playwright/test';
import { MrApi, Seeded } from './support/mr';
import { choose, idle, selectApplication, selectPortfolio, signIn } from './support/admin';

let mr: MrApi;
let seeded: Seeded;
const key = 'kwong_pastry_open';

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
  await mr.createFeature(seeded.application.id, key);
});

test.afterAll(async () => {
  await mr?.dispose();
});

test('a new flag is unlocked and turned on', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Features', exact: true }).click();
  await selectApplication(page, seeded.application.name);
  await idle(page);

  const cell = page.getByTestId(`feature-value-${key}-${seeded.environment.name}`);
  await expect(cell).toHaveAccessibleName(/Locked.*OFF/);
  await cell.click();

  await page.getByRole('button', { name: 'Click to unlock' }).click();
  await choose(page, 'feature-value-boolean', 'On');
  await expect(page.getByTestId('feature-value-retired')).not.toBeChecked();
  await page.getByTestId('feature-value-save').click();

  await expect(cell).toHaveAccessibleName(/ON/);
  await expect(cell).not.toHaveAccessibleName(/Locked/);
  const value = await mr.featureValue(seeded.environment.id, key);
  expect(value.locked).toBe(false);
  expect(value.valueBoolean).toBe(true);
});
