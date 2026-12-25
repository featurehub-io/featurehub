import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { idle, openFeatures, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * Values of every type are set through the value editor, and a value is retired. A new feature's value in the seeded
 * "production" environment starts locked (its built-in production label says so), and locking is not what these tests
 * are about, so each unlocks it through the MR API first. Each test checks the table cell, whose name is its state and
 * value (e.g. "Retired default pad thai"), and the value the MR API stores.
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

/**
 * A new feature of [valueType], unlocked, with [value] (fields of a feature value) if given, and the features page
 * open on it as the superuser.
 */
async function openNewFeature(page: Page, prefix: string, valueType: 'STRING' | 'NUMBER' | 'JSON' | 'BOOLEAN',
                              value?: object) {
  const key = `${prefix}_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, key, valueType);
  await mr.setFeatureValue(seeded.environment.id, key, { locked: false, ...value });
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await openFeatures(page, seeded.application.name);
  return { key, cell: page.getByTestId(`feature-value-${key}-${seeded.environment.name}`) };
}

/** Opens the value editor of the cell. */
async function openValue(page: Page, cell: ReturnType<Page['getByTestId']>) {
  await cell.click();
  await expect(page.getByTestId('feature-value-editor')).toBeVisible();
}

/** Saves the value editor and waits until the change is in. */
async function save(page: Page) {
  await page.getByTestId('feature-value-save').click();
  await expect(page.getByTestId('feature-value-editor')).toHaveCount(0);
  await idle(page);
}

test('a string value is set', async ({ page }) => {
  const { key, cell } = await openNewFeature(page, 'menu_of_the_day', 'STRING');
  await expect(cell).toHaveAccessibleName('default not set');

  await openValue(page, cell);
  await typeInto(page, page.getByRole('textbox', { name: 'Enter string value' }), 'khao soi');
  await save(page);

  await expect(cell).toHaveAccessibleName('default khao soi');
  const value = await mr.featureValue(seeded.environment.id, key);
  expect(value.valueString).toBe('khao soi');
  expect(value.retired).toBe(false);
});

test('a number value is set', async ({ page }) => {
  const { key, cell } = await openNewFeature(page, 'pastries_per_box', 'NUMBER');

  await openValue(page, cell);
  await typeInto(page, page.getByRole('textbox', { name: 'Enter number value' }), '12.5');
  await save(page);

  await expect(cell).toHaveAccessibleName('default 12.5');
  expect((await mr.featureValue(seeded.environment.id, key)).valueNumber).toBe(12.5);
});

test('a JSON value is set in its own dialog', async ({ page }) => {
  const { key, cell } = await openNewFeature(page, 'shop_hours', 'JSON');
  const json = '{"open":"07:00","close":"15:00"}';

  await openValue(page, cell);
  await page.getByRole('button', { name: 'default serve Edit value' }).click();
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Set feature value' });
  await typeInto(page, dialog.getByRole('textbox'), json);
  await dialog.getByRole('button', { name: 'Set value' }).click();
  await save(page);

  await expect(cell).toHaveAccessibleName(`default ${json}`);
  expect(JSON.parse((await mr.featureValue(seeded.environment.id, key)).valueJson)).toEqual(JSON.parse(json));
});

test('a value is retired, and keeps its value', async ({ page }) => {
  const { key, cell } = await openNewFeature(page, 'old_menu', 'STRING', { valueString: 'pad thai' });
  await expect(cell).toHaveAccessibleName('default pad thai');

  await openValue(page, cell);
  await expect(page.getByTestId('feature-value-retired')).not.toBeChecked();
  await page.getByTestId('feature-value-retired').click();
  await save(page);

  await expect(cell).toHaveAccessibleName('Retired default pad thai');
  const value = await mr.featureValue(seeded.environment.id, key);
  expect(value.retired).toBe(true);
  expect(value.valueString).toBe('pad thai');
});
