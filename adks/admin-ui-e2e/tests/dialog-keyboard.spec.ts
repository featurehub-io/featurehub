import { expect, Page, test } from '@playwright/test';
import { MrApi, uniqueSuffix } from './support/mr';
import { idle, menuOption, selectPortfolio, signIn } from './support/admin';

/**
 * The pop up dialogs can be filled in and saved without the mouse: a dialog opens with its first field focused, Tab
 * goes on to the next and stays in the dialog, and Enter saves. Only real key presses are used once a dialog is open.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

/** Types into whatever has the focus, which Flutter's own input element is moved onto. */
async function type(page: Page, text: string) {
  await page.waitForTimeout(200);
  await page.keyboard.type(text);
}

async function press(page: Page, key: string) {
  await page.waitForTimeout(200);
  await page.keyboard.press(key);
}

test('a service account is created from the keyboard, once however often Enter is pressed', async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount();
  const name = `keyboard ${uniqueSuffix()}`;
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'serviceAccounts').click();
  await idle(page);
  await page.getByRole('button', { name: 'Create new service account' }).click();
  const dialogField = page.getByRole('textbox', { name: 'Service account name' });
  await dialogField.waitFor();

  await type(page, name);
  // no description yet: it is refused, and the focus stays, so Tab goes on to the description
  await press(page, 'Enter');
  await expect(page.getByText('Please enter service account description').first()).toBeVisible();
  await press(page, 'Tab');
  await type(page, 'typed first');

  // Cancel, Create, the name and so back to the description, rather than out to the page behind. Tab selects what is
  // in a field, so typing replaces it.
  for (let i = 0; i < 4; i++) await press(page, 'Tab');
  await type(page, 'made without a mouse');

  await page.waitForTimeout(200);
  await page.keyboard.press('Enter');
  await page.keyboard.press('Enter');
  await expect(dialogField).toHaveCount(0);
  await idle(page);

  const made = (await mr.serviceAccounts(seeded.portfolio.id)).filter(sa => sa.name === name);
  expect(made).toHaveLength(1);
  expect(made[0].description).toBe('made without a mouse');
});
