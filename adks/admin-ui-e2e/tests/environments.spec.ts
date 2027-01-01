import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { idle, scrollTo, selectApplication, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * The superuser creates, renames, deletes and reorders environments on the Environments page. Each test has an
 * application of its own, so the environments it lists are only the ones it made.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

/** A new application (with its "production" environment) and [more] environments after it. */
async function seedEnvironments(...more: string[]): Promise<Seeded> {
  const seeded = await mr.seedApplicationWithServiceAccount();
  for (const name of more) {
    await mr.createEnvironment(seeded.application.id, name);
  }
  return seeded;
}

async function openEnvironments(page: Page, seeded: Seeded) {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Environments', exact: true }).click();
  await selectApplication(page, seeded.application.name);
  await idle(page);
}

async function environmentNames(seeded: Seeded): Promise<string[]> {
  return (await mr.environments(seeded.application.id)).map(e => e.name);
}

/** The environment [name] in the list, which opens it in the panel. */
function row(page: Page, name: string) {
  return page.getByTestId(`environment-open-${name}`);
}

async function press(page: Page, testId: string) {
  await scrollTo(page, page.getByTestId(testId));
  await page.getByTestId(testId).click();
}

/**
 * Drags the environment [name] to where [onto] is. The drag handle at the start of each row is not in the accessibility
 * tree, so this is the one place the tests use the mouse at a position: just left of the row's own button.
 */
async function dragEnvironment(page: Page, name: string, onto: string) {
  const from = (await row(page, name).boundingBox())!;
  const to = (await row(page, onto).boundingBox())!;
  const x = from.x - 14;
  const startY = from.y + from.height / 2;
  // a little past the target's middle, so the list moves it into the target's place
  const endY = to.y + to.height / 2 + (to.y < from.y ? -10 : 10);
  await page.mouse.move(x, startY);
  await page.mouse.down();
  for (let step = 1; step <= 10; step++) {
    await page.mouse.move(x, startY + (endY - startY) * step / 10);
  }
  await page.mouse.up();
}

/** The environments [names], in the order they are shown down the page. */
async function shownOrder(page: Page, names: string[]): Promise<string[]> {
  const tops = await Promise.all(names.map(async name => ({ name, y: (await row(page, name).boundingBox())!.y })));
  return tops.sort((a, b) => a.y - b.y).map(t => t.name);
}

test('a new environment is created with the policy picked, and listed', async ({ page }) => {
  const seeded = await seedEnvironments();
  await openEnvironments(page, seeded);

  await page.getByTestId('environment-create').click();
  await typeInto(page, page.getByRole('textbox', { name: 'Environment name' }), 'isaan');
  await press(page, 'environment-policy-choice-test');
  await press(page, 'environment-save');

  await expect(row(page, 'isaan')).toBeVisible();
  await expect(row(page, 'isaan')).toHaveAccessibleName(/isaan.*test.*Locked when created/s);
  expect(await environmentNames(seeded)).toContain('isaan');
  expect(await mr.environmentPolicyName(seeded.application.id, 'isaan')).toBe('test');
});

test('an environment is renamed, and keeps its policy', async ({ page }) => {
  const seeded = await seedEnvironments('isaan');
  await openEnvironments(page, seeded);

  await row(page, 'production').click();
  const name = page.getByRole('textbox', { name: 'Environment name' });
  // Flutter gives the browser a field's text once it is focused
  await name.click();
  await expect(name).toHaveValue('production');
  await typeInto(page, name, 'lanna');
  await press(page, 'environment-save');

  await expect(row(page, 'lanna')).toBeVisible();
  await expect(row(page, 'production')).toHaveCount(0);
  await expect.poll(async () => (await environmentNames(seeded)).sort()).toEqual(['isaan', 'lanna']);
  expect(await mr.environmentPolicyName(seeded.application.id, 'lanna')).toBe('production');
});

test('a policy is made from the environment it is for, without leaving the page', async ({ page }) => {
  const seeded = await seedEnvironments('isaan');
  await openEnvironments(page, seeded);

  await row(page, 'isaan').click();
  await press(page, 'environment-policy-create');
  await typeInto(page, page.getByRole('textbox', { name: 'Policy name' }), 'customer demo');
  await press(page, 'environment-policy-save');
  await expect(page.getByTestId('environment-policy-choice-customer demo')).toBeChecked();
  await press(page, 'environment-save');

  await expect.poll(() => mr.environmentPolicyName(seeded.application.id, 'isaan')).toBe('customer demo');
});

test("an environment is renamed, and others moved, after its policy stops being a production one", async ({ page }) => {
  const seeded = await seedEnvironments('isaan');
  await openEnvironments(page, seeded);

  // saving this changes each environment that has the policy as well, so the page needs them again
  await row(page, 'production').click();
  await press(page, 'environment-policy-edit-production');
  await press(page, 'environment-policy-legacy-production');
  await press(page, 'environment-policy-save');
  await expect(page.getByTestId('environment-policy-choice-production')).toBeVisible();
  await expect.poll(() => mr.environmentPolicy(seeded.portfolio.id, 'production')).toMatchObject({ legacyProduction: false });

  await typeInto(page, page.getByRole('textbox', { name: 'Environment name' }), 'lanna');
  await press(page, 'environment-save');
  await expect(row(page, 'lanna')).toBeVisible();
  await expect.poll(async () => (await environmentNames(seeded)).sort()).toEqual(['isaan', 'lanna']);
  expect(await mr.environmentPolicyName(seeded.application.id, 'lanna')).toBe('production');

  await page.getByRole('button', { name: 'Move isaan up' }).click();
  await expect.poll(() => environmentNames(seeded)).toEqual(['isaan', 'lanna']);
});

test("an environment's policy is taken off, and deleting it no longer has the strong warning", async ({ page }) => {
  const seeded = await seedEnvironments();
  await openEnvironments(page, seeded);
  const strong = page.getByText(/will stop getting features/);

  await row(page, 'production').click();
  await press(page, 'environment-delete');
  await expect(strong.first()).toBeVisible();
  await page.getByRole('button', { name: 'Keep it' }).click();

  await press(page, 'environment-policy-choice-');
  await press(page, 'environment-save');
  await expect.poll(() => mr.environmentPolicyName(seeded.application.id, 'production')).toBeUndefined();
  // the server has it before the page does, which then closes the panel: a click before that wouldn't open it again
  await expect(page.getByText('Pick an environment to edit')).toBeVisible();

  await row(page, 'production').click();
  await press(page, 'environment-delete');
  await expect(page.getByTestId('confirm-delete')).toBeVisible();
  await expect(strong).toHaveCount(0);
});

test('an environment is deleted', async ({ page }) => {
  const seeded = await seedEnvironments('isaan', 'lanna');
  await openEnvironments(page, seeded);

  await row(page, 'isaan').click();
  await press(page, 'environment-delete');
  await press(page, 'confirm-delete');

  await expect(row(page, 'isaan')).toHaveCount(0);
  await expect(row(page, 'lanna')).toBeVisible();
  await expect.poll(() => environmentNames(seeded)).toEqual(['production', 'lanna']);
});

test('environments are reordered by dragging, and with the buttons', async ({ page }) => {
  const names = ['production', 'isaan', 'lanna'];
  const seeded = await seedEnvironments('isaan', 'lanna');
  await openEnvironments(page, seeded);
  expect(await environmentNames(seeded)).toEqual(names);

  await dragEnvironment(page, 'lanna', 'production');
  await idle(page);
  await expect.poll(() => environmentNames(seeded)).toEqual(['lanna', 'production', 'isaan']);

  await page.getByRole('button', { name: 'Move isaan up' }).click();
  await expect.poll(() => environmentNames(seeded)).toEqual(['lanna', 'isaan', 'production']);
  // and the page shows the new order once it is loaded again
  await page.reload();
  await idle(page);
  await expect(row(page, 'lanna')).toBeVisible();
  expect(await shownOrder(page, names)).toEqual(['lanna', 'isaan', 'production']);
});
