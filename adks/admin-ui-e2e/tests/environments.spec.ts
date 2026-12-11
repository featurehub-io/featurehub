import { expect, test } from '@playwright/test';
import { MrApi, Seeded } from './support/mr';
import { choose, idle, selectPortfolio, signIn, typeInto } from './support/admin';

let mr: MrApi;
let seeded: Seeded;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterAll(async () => {
  await mr?.dispose();
});

test('a new environment is created and listed', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Environments', exact: true }).click();
  await choose(page, 'application-selector', seeded.application.name);
  await idle(page);

  await page.getByRole('button', { name: 'Create new environment' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Environment name' }), 'isaan');
  await page.getByRole('button', { name: 'Create', exact: true }).click();

  await expect(page.getByRole('button', { name: 'Edit isaan' })).toBeVisible();
  expect((await mr.environments(seeded.application.id)).map(e => e.name)).toContain('isaan');
});
