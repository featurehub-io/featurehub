import { expect, Page, test } from '@playwright/test';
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

/** Presses the permissions of the group in the seeded environment, each of which was [before], and saves them. */
async function press(page: Page, roles: string[], before: boolean) {
  for (const role of roles) {
    const box = page.getByTestId(`group-permission-${seeded.environment.name}-${role}`);
    await expect(box).toBeChecked({ checked: before });
    await box.click();
    await expect(box).toBeChecked({ checked: !before });
  }
  await page.getByTestId('group-permissions-update').click();
  await expect(page.getByText(`Group '${group.name}' updated`).first()).toBeVisible();
}

async function savedRoles(): Promise<string[]> {
  return ((await mr.groupEnvironmentRoles(group.id))[seeded.environment.id] ?? []).sort();
}

test('a group is given read, set value and retire access to an environment, then only retire', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Group permissions', exact: true }).click();
  await selectApplication(page, seeded.application.name);
  await choose(page, 'group-permissions-group', group.name);
  await idle(page);

  // setting values and retiring together are the one role that was there before them
  await press(page, ['READ', 'SET_VALUE', 'RETIRE'], false);
  await expect.poll(savedRoles).toEqual(['CHANGE_VALUE', 'READ']);

  await press(page, ['SET_VALUE'], true);
  await expect.poll(savedRoles).toEqual(['READ', 'RETIRE']);
});
