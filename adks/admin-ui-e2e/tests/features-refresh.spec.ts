import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, openFeatures, selectPortfolio, signIn } from './support/admin';

/**
 * The Refresh button on the Features page loads the table again from the server, without opening another page and
 * coming back: values changed, features added and environments created elsewhere (here, through the MR API) appear,
 * and nothing left unsaved on the page is kept.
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

/** Sets a flag's value in the seeded environment. `value` goes too: the server takes it over `valueBoolean`. */
async function setFlag(key: string, on: boolean, changes: object = {}) {
  await mr.setFeatureValue(seeded.environment.id, key, { ...changes, value: on, valueBoolean: on });
}

/** A new flag in the seeded application, unlocked and off in the seeded environment. */
async function flag(prefix: string): Promise<string> {
  const key = `${prefix}_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, key);
  await setFlag(key, false, { locked: false });
  return key;
}

async function openTheFeatures(page: Page) {
  await signIn(page);
  await idle(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await openFeatures(page, seeded.application.name);
}

async function refresh(page: Page) {
  await page.getByTestId('features-refresh').click();
  await idle(page);
}

function cell(page: Page, key: string, environment = seeded.environment.name) {
  return page.getByTestId(`feature-value-${key}-${environment}`);
}

test('a value changed elsewhere, and a new feature, appear once the table is refreshed', async ({ page }) => {
  const key = await flag('kwong_pastry_open');
  await openTheFeatures(page);
  await expect(cell(page, key)).toHaveAccessibleName(/OFF/);

  await setFlag(key, true);
  const added = `always_wonder_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, added);
  // the page doesn't know yet
  await expect(cell(page, key)).toHaveAccessibleName(/OFF/);
  await expect(cell(page, added)).toHaveCount(0);

  await refresh(page);

  await expect(cell(page, key)).toHaveAccessibleName(/ON/);
  await expect(cell(page, added)).toBeVisible();
});

test('an environment created elsewhere appears as a column once the table is refreshed', async ({ page }) => {
  const key = await flag('chago_walk');
  await openTheFeatures(page);
  await expect(cell(page, key)).toBeVisible();

  const environment = await mr.createEnvironment(seeded.application.id, `isaan ${uniqueSuffix()}`);
  await expect(cell(page, key, environment.name)).toHaveCount(0);

  await refresh(page);

  await expect(cell(page, key, environment.name)).toBeVisible();
});

test('a change left unsaved in the editor is not kept: the editor opens on the value the server has', async ({ page }) => {
  const key = await flag('keep_silent');
  await openTheFeatures(page);

  // turned on in the editor, but cancelled rather than saved
  await cell(page, key).click();
  await choose(page, 'feature-value-boolean', 'On');
  await page.getByTestId('feature-value-cancel').click();
  await expect(page.getByTestId('feature-value-editor')).toHaveCount(0);

  await refresh(page);

  await expect(cell(page, key)).toHaveAccessibleName(/OFF/);
  await cell(page, key).click();
  await expect(page.getByTestId('feature-value-boolean')).toHaveAccessibleName(/Off/);
  // nothing changed this time, so there's no Cancel: the editor's own close button shuts it
  await expect(page.getByTestId('feature-value-cancel')).toHaveCount(0);
  await page.getByRole('button', { name: 'Close', exact: true }).click();
  expect((await mr.featureValue(seeded.environment.id, key)).valueBoolean).toBe(false);
});
