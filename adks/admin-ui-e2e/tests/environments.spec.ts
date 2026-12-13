import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, selectPortfolio, signIn, typeInto } from './support/admin';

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
  await choose(page, 'application-selector', seeded.application.name);
  await idle(page);
}

async function environmentNames(seeded: Seeded): Promise<string[]> {
  return (await mr.environments(seeded.application.id)).map(e => e.name);
}

/**
 * Drags the environment [name] up to where [onto] is. The drag handle at the start of each row is not in the
 * accessibility tree, so this is the one place the tests use the mouse at a position: the row's left edge (from the
 * "production" row) at the height of the environment's own Edit button.
 */
async function dragEnvironment(page: Page, name: string, onto: string) {
  const row = (await page.getByRole('group', { name: /^Production environment/ }).boundingBox())!;
  const from = (await page.getByRole('button', { name: `Edit ${name}` }).boundingBox())!;
  const to = (await page.getByRole('button', { name: `Edit ${onto}` }).boundingBox())!;
  const x = row.x + 20;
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

/** The environments on the page, in the order they are shown: from the order of their Edit buttons. */
async function shownOrder(page: Page): Promise<string[]> {
  const snapshot = await page.getByRole('tabpanel').ariaSnapshot();
  return [...snapshot.matchAll(/button "Edit ([^"]+)"/g)].map(m => m[1]);
}

test('a new environment is created and listed', async ({ page }) => {
  const seeded = await seedEnvironments();
  await openEnvironments(page, seeded);

  await page.getByRole('button', { name: 'Create new environment' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Environment name' }), 'isaan');
  await page.getByRole('button', { name: 'Create', exact: true }).click();

  await expect(page.getByRole('button', { name: 'Edit isaan' })).toBeVisible();
  expect(await environmentNames(seeded)).toContain('isaan');
});

test('an environment is renamed', async ({ page }) => {
  const seeded = await seedEnvironments('isaan');
  await openEnvironments(page, seeded);

  await page.getByRole('button', { name: 'Edit isaan' }).click();
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Edit environment' });
  await expect(dialog.getByRole('textbox', { name: 'Environment name' })).toHaveValue('isaan');
  await typeInto(page, dialog.getByRole('textbox', { name: 'Environment name' }), 'lanna');
  await dialog.getByRole('button', { name: 'Update' }).click();

  await expect(page.getByRole('button', { name: 'Edit lanna' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Edit isaan' })).toHaveCount(0);
  await expect.poll(() => environmentNames(seeded)).toEqual(['production', 'lanna']);
});

test('an environment is deleted', async ({ page }) => {
  const seeded = await seedEnvironments('isaan', 'lanna');
  await openEnvironments(page, seeded);

  await page.getByRole('button', { name: 'Delete isaan' }).click();
  const dialog = page.getByRole('alertdialog');
  await expect(dialog).toContainText("delete the environment 'isaan'");
  await dialog.getByRole('button', { name: 'Delete', exact: true }).click();

  await expect(page.getByRole('button', { name: 'Edit isaan' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Edit lanna' })).toBeVisible();
  await expect.poll(() => environmentNames(seeded)).toEqual(['production', 'lanna']);
});

test('environments are reordered by dragging', async ({ page }) => {
  const seeded = await seedEnvironments('isaan', 'lanna');
  await openEnvironments(page, seeded);
  expect(await environmentNames(seeded)).toEqual(['production', 'isaan', 'lanna']);

  await dragEnvironment(page, 'lanna', 'production');
  await idle(page);

  await expect.poll(() => environmentNames(seeded)).toEqual(['lanna', 'production', 'isaan']);
  // and the page shows the new order once it is loaded again
  await page.reload();
  await idle(page);
  await expect(page.getByRole('button', { name: 'Edit lanna' })).toBeVisible();
  expect(await shownOrder(page)).toEqual(['lanna', 'production', 'isaan']);
});
