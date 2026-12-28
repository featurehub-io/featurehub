import { expect, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { idle, menuOption, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * The strategy editor, as a screen reader and these tests use it: each control's element is where the control is
 * drawn, and what is typed can be read. Seeded through the MR API; shown in the portfolio strategy editor, which is the
 * same editor as a feature value's.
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

test.beforeEach(async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'portfolioStrategies').click();
  await page.getByRole('button', { name: 'Create new strategy' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Split strategy name' }), `Kwong pastry ${uniqueSuffix()}`);
  await idle(page);
});

test('activating the middle of the percentage field edits it, and the button beside it removes it', async ({ page }) => {
  await page.getByRole('button', { name: '+ Percentage' }).click();
  const percentage = page.getByRole('textbox', { name: 'Percentage value' });
  const remove = page.getByRole('button', { name: 'Remove percentage' });
  await expect(remove).toBeVisible();

  const field = (await percentage.boundingBox())!;
  const button = (await remove.boundingBox())!;
  // the browser gives an input a few pixels of border and padding more than the field is drawn with
  expect(field.x + field.width, 'the field ends before the button that removes it')
    .toBeLessThan(button.x + button.width / 2);

  await typeInto(page, percentage, '20');
  await expect(percentage).toBeVisible();
  await expect(percentage).toHaveValue('20');

  await remove.click();
  await expect(percentage).toHaveCount(0);
});

test('activating the middle of a custom rule\'s key edits it, and it has room for an ordinary key', async ({ page }) => {
  await page.getByRole('button', { name: '+ CUSTOM' }).click();
  const key = page.getByRole('textbox', { name: 'Custom key' });
  const type = page.getByRole('button', { name: 'Select value type' }).first();
  await expect(type).toBeVisible();

  const field = (await key.boundingBox())!;
  expect(field.width).toBeGreaterThanOrEqual(200);
  const next = (await type.boundingBox())!;
  expect(field.x + field.width, 'the field ends before the type of the value')
    .toBeLessThan(next.x + next.width / 2);

  await typeInto(page, key, 'membership-level');
  await expect(key).toHaveValue('membership-level');
});
