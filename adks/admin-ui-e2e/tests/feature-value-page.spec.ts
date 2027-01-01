import { expect, Page, test } from '@playwright/test';
import { idle, saveValue, saveValueAndClose, selectPortfolio, signIn, typeInto, useClipboard } from './support/admin';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';

/**
 * The page that edits a feature's value has an address of its own, /feature-values?appid=&key=&envid=, so that a link to
 * it can be copied and sent to someone. These tests open it by that address and move away from it with the browser's
 * buttons; what its controls change is in feature-value.spec.ts and feature-value-types.spec.ts.
 */
let mr: MrApi;
let seeded: Seeded;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterAll(async () => {
  await mr.dispose();
});

const editor = (page: Page) => page.getByTestId('feature-value-editor');
const cell = (page: Page, key: string) => page.getByTestId(`feature-value-${key}-${seeded.environment.name}`);

/** Checks what is in the value's field. Flutter only mirrors that while the field has the focus. */
async function expectText(page: Page, value: string) {
  const field = page.getByTestId('feature-value-string');
  await field.click();
  await expect(field.locator('input')).toHaveValue(value);
}

/** A new string feature, unlocked, with [value]. */
async function newFeature(prefix: string, value: string): Promise<string> {
  const key = `${prefix}_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, key, 'STRING');
  await mr.setFeatureValue(seeded.environment.id, key, { locked: false, value, valueString: value });
  return key;
}

/** Opens the features page, signed in, and the value of [key] from it. */
async function openFromTable(page: Page, key: string) {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Features', exact: true }).click();
  await cell(page, key).click();
  await expect(editor(page)).toBeVisible();
}

test('a copied link opens the value for someone who has to sign in first, whatever they looked at last', async ({ page, context, browser }) => {
  await useClipboard(context);
  const key = await newFeature('hokkien_mee', 'penang');
  await openFromTable(page, key);
  await page.getByTestId('feature-value-copy-link').click();
  await expect(page.getByTestId('feature-value-copy-link')).toHaveAccessibleName(/Link copied/);
  const link = await page.evaluate(() => navigator.clipboard.readText());
  expect(link).toBe(page.url());
  expect(Object.fromEntries(new URL(link).searchParams)).toEqual({
    appid: seeded.application.id, key, envid: seeded.environment.id,
  });

  // the last portfolio made is the one a new browser starts with, so the link has to switch
  const other = await mr.seedApplicationWithServiceAccount();
  const elsewhere = await browser.newContext();
  try {
    const theirs = await elsewhere.newPage();
    await signIn(theirs);
    await selectPortfolio(theirs, other.portfolio.name);
    await idle(theirs);
    await theirs.goto(`${link}&accessibility=on`);
    await expect(editor(theirs)).toBeVisible();
    await expectText(theirs, 'penang');
    await expect(theirs.getByTestId('portfolio-selector')).toContainText(seeded.portfolio.name);

    await theirs.getByRole('button', { name: 'Close', exact: true }).click();
    await expect(cell(theirs, key)).toBeVisible();
  } finally {
    await elsewhere.close();
  }
});

test('a link to something that is not there says so', async ({ page }) => {
  await signIn(page);
  await page.goto(`/feature-values?appid=${seeded.application.id}&key=nothing_here&envid=${seeded.environment.id}&accessibility=on`);
  await expect(page.getByText(/This feature value could not be found/)).toBeVisible();
  await page.getByRole('button', { name: 'Back to features' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
  await expect(page.getByText(/could not be found/)).toHaveCount(0);
});

test('leaving with unsaved changes asks first, with the browser\'s Back button too', async ({ page }) => {
  const key = await newFeature('char_kway_teow', 'ipoh');
  await openFromTable(page, key);
  const address = page.url();
  await typeInto(page, page.getByTestId('feature-value-string'), 'melaka');
  await expect(page.getByTestId('feature-value-save')).toBeVisible();

  await page.goBack();
  await page.getByRole('button', { name: 'Keep editing' }).click();
  await expect(page.getByTestId('feature-value-leave')).toHaveCount(0);
  await expect(editor(page)).toBeVisible();
  await expectText(page, 'melaka');
  await expect(page).toHaveURL(address);

  await page.getByRole('button', { name: 'Groups', exact: true }).click();
  await page.getByTestId('feature-value-leave').click();
  await expect(editor(page)).toHaveCount(0);
  expect((await mr.featureValue(seeded.environment.id, key)).value).toBe('ipoh');
});

test('discarding puts back what is saved and stays on the page', async ({ page }) => {
  const key = await newFeature('cendol', 'gula');
  await openFromTable(page, key);
  await typeInto(page, page.getByTestId('feature-value-string'), 'pandan');
  await page.getByTestId('feature-value-cancel').click();
  await expect(page.getByTestId('feature-value-save')).toHaveCount(0);
  await expectText(page, 'gula');
});

test('another environment is a click and a link away', async ({ page }) => {
  const key = await newFeature('satay', 'kajang');
  const staging = await mr.createEnvironment(seeded.application.id, `staging-${uniqueSuffix()}`);
  await mr.setFeatureValue(staging.id, key, { locked: false, value: 'peanut', valueString: 'peanut' });
  await openFromTable(page, key);
  await page.getByTestId(`feature-value-environment-${staging.name}`).click();
  await expectText(page, 'peanut');
  await expect(page).toHaveURL(new RegExp(`envid=${staging.id}`));

  // saving stays there
  await typeInto(page, page.getByTestId('feature-value-string'), 'cucumber');
  await saveValue(page);
  await expect(page).toHaveURL(new RegExp(`envid=${staging.id}`));
  await expectText(page, 'cucumber');
  expect((await mr.featureValue(staging.id, key)).valueString).toBe('cucumber');

  await page.goBack();
  await expectText(page, 'kajang');
});

test('the search is in the address, and is kept when coming back from a value', async ({ page }) => {
  const key = await newFeature('rojak', 'buah');
  const other = await newFeature('laksa', 'asam');
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Features', exact: true }).click();
  await expect(cell(page, other)).toBeVisible();
  await typeInto(page, page.getByRole('textbox', { name: 'Search by name or key' }), key);
  await expect(cell(page, other)).toHaveCount(0);
  await expect(page).toHaveURL(new RegExp(`/dashboard\\?appid=${seeded.application.id}&search=${key}`));

  await cell(page, key).click();
  await typeInto(page, page.getByTestId('feature-value-string'), 'petis');
  await saveValueAndClose(page);
  await expect(cell(page, key)).toHaveAccessibleName(/petis/);
  await expect(cell(page, other)).toHaveCount(0);
  await expect(page).toHaveURL(new RegExp(`/dashboard\\?appid=${seeded.application.id}&search=${key}`));

  await page.reload();
  await expect(page).toHaveURL(new RegExp(`search=${key}`));
});

test('going back to a search of another application leaves the one showing as it is', async ({ page }) => {
  const other = await mr.seedApplicationWithServiceAccount();
  const theirs = `popiah_${uniqueSuffix()}`;
  await mr.createFeature(other.application.id, theirs, 'STRING');
  const key = await newFeature('otak_otak', 'muar');
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Features', exact: true }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Search by name or key' }), key);
  await expect(page).toHaveURL(new RegExp(`search=${key}`));

  await page.getByRole('button', { name: 'Groups', exact: true }).click();
  await expect(page).toHaveURL(/\/groups/);
  await selectPortfolio(page, other.portfolio.name);
  await idle(page);
  await page.goBack();
  await expect(page.getByTestId(`feature-value-${theirs}-${other.environment.name}`)).toBeVisible();
  await expect(page).toHaveURL(/\/dashboard$/);
});

test('its history is a tab with a link of its own, and keeps what is unsaved', async ({ page }) => {
  const key = await newFeature('apam_balik', 'muar');
  await mr.setFeatureValue(seeded.environment.id, key, { locked: false, value: 'johor', valueString: 'johor' });
  await openFromTable(page, key);
  await typeInto(page, page.getByTestId('feature-value-string'), 'penang');

  await page.getByRole('tab', { name: 'History' }).click();
  await expect(page.getByText('Default value: muar → johor')).toBeVisible();
  await expect(page).toHaveURL(/&tab=history/);
  await expect(page.getByTestId('feature-value-string')).toHaveCount(0);
  await expect(page.getByTestId('feature-value-save')).toBeVisible();

  await page.getByTestId('feature-history-details').first().click();
  await expect(page.getByTestId('feature-history-value')).toContainText('johor');

  await page.getByRole('tab', { name: 'Values' }).click();
  await expectText(page, 'penang');
  await page.getByTestId('feature-value-cancel').click();

  await page.goto(`/feature-values?appid=${seeded.application.id}&key=${key}&envid=${seeded.environment.id}&tab=history&accessibility=on`);
  await expect(page.getByText('Default value: muar → johor')).toBeVisible();
});

test('strategies are moved among those of their kind by dragging', async ({ page }) => {
  const key = await newFeature('bubur', 'lapis');
  const strategy = (id: string, name: string) => ({ id, name, percentage: 100000, value: name, attributes: [] });
  await mr.setFeatureValue(seeded.environment.id, key, {
    locked: false, value: 'lapis', valueString: 'lapis',
    rolloutStrategies: [strategy('aaaa', 'seri muka'), strategy('bbbb', 'onde onde')],
  });
  await openFromTable(page, key);
  const row = (name: string) => page.getByRole('group').filter({ has: page.getByRole('button', { name: `Delete ${name}` }) }).last();
  const [from, to] = [await row('seri muka').boundingBox(), await row('onde onde').boundingBox()];
  await page.mouse.move(from!.x + 20, from!.y + from!.height / 2);
  await page.mouse.down();
  await page.mouse.move(to!.x + 20, to!.y + to!.height / 2, { steps: 10 });
  await page.mouse.move(to!.x + 20, to!.y + to!.height, { steps: 5 });
  await page.waitForTimeout(400);
  await page.mouse.up();
  await saveValue(page);
  const saved = await mr.featureValue(seeded.environment.id, key);
  expect(saved.rolloutStrategies!.map((s: any) => s.name)).toEqual(['onde onde', 'seri muka']);
});
