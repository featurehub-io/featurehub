import { expect, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, selectApplication, selectPortfolio, signIn } from './support/admin';

let mr: MrApi;
let seeded: Seeded;
let group: { id: string; name: string };

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
  group = await mr.createGroup(seeded.portfolio.id, `Omu and Co ${uniqueSuffix()}`);
});

test.afterAll(async () => {
  await mr?.dispose();
});

test('a group is given read and change value access to an environment', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Group permissions', exact: true }).click();
  await selectApplication(page, seeded.application.name);
  await choose(page, 'group-permissions-group', group.name);
  await idle(page);

  const env = seeded.environment.name;
  for (const role of ['READ', 'CHANGE_VALUE']) {
    const box = page.getByTestId(`group-permission-${env}-${role}`);
    await expect(box).not.toBeChecked();
    await box.click();
    await expect(box).toBeChecked();
  }
  await page.getByTestId('group-permissions-update').click();
  await expect(page.getByText(`Group '${group.name}' updated`).first()).toBeVisible();

  await expect.poll(async () => (await mr.groupEnvironmentRoles(group.id))[seeded.environment.id] ?? [])
    .toEqual(expect.arrayContaining(['READ', 'CHANGE_VALUE']));
});
