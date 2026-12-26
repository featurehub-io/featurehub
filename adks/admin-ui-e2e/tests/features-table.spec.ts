import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { idle, menuOption, openFeatures, openFilters, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * The features table with more features than fit on a page and more environments than fit on the screen: its pages,
 * sorting, the search with its chip, the strategies of a value, and scrolling across.
 */

let mr: MrApi;
let seeded: Seeded;
const suffix = uniqueSuffix();
const keys = [...'abcdefg'].map((letter) => `${letter}_laksa_${suffix}`);
const more = ['dev', 'test', 'staging', 'uat', 'demo', 'canary', 'nightly'];

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
  for (const name of more) {
    await mr.createEnvironment(seeded.application.id, name);
  }
  for (const key of keys) {
    await mr.createFeature(seeded.application.id, key);
  }
  await mr.setFeatureValue(seeded.environment.id, keys[0], {
    locked: false, rolloutStrategies: [{ id: 'orm1', name: 'Omu regulars', percentage: 200000, value: true, attributes: [] }],
  });
});

test.afterAll(async () => {
  await mr?.dispose();
});

function cell(page: Page, key: string, environment = seeded.environment.name) {
  return page.getByTestId(`feature-value-${key}-${environment}`);
}

async function expectShown(page: Page, shown: string[]) {
  await idle(page);
  for (const key of keys) {
    await expect(cell(page, key), key).toHaveCount(shown.includes(key) ? 1 : 0);
  }
}

test('its pages, sorting and search show the right features', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await openFeatures(page, seeded.application.name);
  await expectShown(page, keys.slice(0, 5));
  await expect(page.getByText('Showing 1–5 of 7 features')).toBeVisible();

  await page.getByRole('button', { name: 'Next page' }).click();
  await expectShown(page, keys.slice(5));
  await expect(page.getByText('Showing 6–7 of 7 features')).toBeVisible();

  await page.getByRole('button', { name: 'Sort by key, Z to A' }).click();
  await expectShown(page, keys.slice(2));

  await typeInto(page, page.getByRole('textbox', { name: 'Search by name or key' }), keys[0]);
  await expect(page.getByText('Showing 1–1 of 1 feature')).toBeVisible();
  await expectShown(page, [keys[0]]);

  // the sorting stays when the search is taken away
  await page.getByRole('button', { name: `Remove Search: ${keys[0]}` }).click();
  await expect(page.getByText('Showing 1–5 of 7 features')).toBeVisible();
  await expectShown(page, keys.slice(2));
});

test('a value\'s strategies are listed when asked, and other environments are a scroll away', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await openFeatures(page, seeded.application.name);

  await expect(page.getByText('Omu regulars')).toHaveCount(0);
  await page.getByRole('button', { name: '1 strategy' }).click();
  await expect(page.getByText('Omu regulars')).toBeVisible();

  const name = page.getByRole('group', { name: new RegExp(`^${keys[0]} `) });
  const nameBox = await name.boundingBox();
  const first = (await cell(page, keys[0]).boundingBox())!;
  await page.mouse.move(first.x + 10, first.y + 10);
  await expect(cell(page, keys[0], 'nightly')).not.toBeInViewport();
  await page.mouse.wheel(5000, 0);
  await expect(cell(page, keys[0], 'nightly')).toBeInViewport();
  // the feature is still beside it
  await expect.poll(() => name.boundingBox()).toEqual(nameBox);

  await cell(page, keys[0], 'nightly').click();
  await expect(page.getByTestId('feature-value-editor')).toBeVisible();
  const nightly = (await mr.environments(seeded.application.id)).find((e) => e.name === 'nightly')!;
  await expect(page).toHaveURL((url) => url.searchParams.get('key') === keys[0]
    && url.searchParams.get('envid') === nightly.id);
});

test('the search and sorting are still there after visiting another page', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await openFeatures(page, seeded.application.name);
  await page.getByRole('button', { name: 'Sort by key, Z to A' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Search by name or key' }), keys[2]);
  await expectShown(page, [keys[2]]);

  await menuOption(page, 'featureGroups').click();
  await expect(page).toHaveURL(/feature-groups/);
  await menuOption(page, 'features').click();

  await expect(page.getByRole('button', { name: `Remove Search: ${keys[2]}` })).toBeVisible();
  await expectShown(page, [keys[2]]);
  await expect(page.getByRole('textbox', { name: 'Search by name or key' })).toHaveValue(keys[2]);
  await expect(page.getByRole('button', { name: 'Sort by key, A to Z' })).toBeVisible();
  await expect(page).toHaveURL((url) => url.searchParams.get('search') === keys[2]);
});

test('without feature filters, their list links to the page that sets them up', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await openFeatures(page, seeded.application.name);
  await openFilters(page);
  await expect(page.getByText('No feature filters are available in this portfolio yet.')).toBeVisible();
  await page.getByRole('button', { name: 'Set up feature filters' }).click();
  await expect(page).toHaveURL(/feature-filters/);
});

test('the menus narrow the features and choose the environments shown', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await openFeatures(page, seeded.application.name);

  await openFilters(page);
  await page.getByRole('checkbox', { name: 'STRING' }).click();
  await expect(page.getByRole('checkbox', { name: 'STRING' })).toBeChecked();
  await page.keyboard.press('Escape');
  await expect(page.getByRole('checkbox', { name: 'STRING' })).toHaveCount(0);
  await expectShown(page, []);
  await page.getByRole('button', { name: 'Remove Type: STRING' }).click();
  await expectShown(page, keys.slice(0, 5));

  const total = more.length + 1;
  await page.getByRole('button', { name: `Environments ${total} of ${total}` }).click();
  await page.getByRole('checkbox', { name: 'staging' }).click();
  await expect(page.getByRole('button', { name: `Environments ${total - 1} of ${total}` })).toBeVisible();
  await expect(cell(page, keys[0], 'staging')).toHaveCount(0);
  await page.getByRole('button', { name: 'Show all' }).click();
  await expect(page.getByRole('button', { name: `Environments ${total} of ${total}` })).toBeVisible();
  await expect(cell(page, keys[0], 'staging')).toHaveCount(1);
});
