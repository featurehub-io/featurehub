import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { idle, said, selectApplication, selectPortfolio, signIn } from './support/admin';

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

/** The permissions of the seeded application's groups, as a table of everyone. */
async function openGroupPermissions(page: Page) {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Group permissions', exact: true }).click();
  await selectApplication(page, seeded.application.name);
  await idle(page);
}

function savedRoles(groupId: string) {
  return expect.poll(async () => ((await mr.groupEnvironmentRoles(groupId))[seeded.environment.id] ?? []).sort());
}

test('a group is given a level of access from the table of everyone, and it can be put back before it is saved', async ({ page }) => {
  await openGroupPermissions(page);
  const env = seeded.environment.name;
  const cell = page.getByTestId(`group-access-${group.name}-${env}`);
  await expect(cell).toHaveAccessibleName(`${group.name} in ${env}: No access`);
  await cell.click();

  await page.getByTestId('group-access-level-manage').click();
  await expect(cell).toHaveAccessibleName(/: Manage\. Not saved$/);
  await page.getByTestId('group-permissions-cancel').click();
  await expect(cell).toHaveAccessibleName(/: No access$/);

  await page.getByTestId('group-access-level-change').click();
  await expect(page.getByTestId('group-access-level-change')).toBeChecked();
  await page.getByTestId('group-permissions-update').click();
  await expect(said(page, `Group '${group.name}' updated`)).toBeVisible();

  await savedRoles(group.id).toEqual(['CHANGE_VALUE', 'READ']);
  await expect(cell).toHaveAccessibleName(/: Change$/);
});

test('a group is given single permissions, and permissions across the application, twice over', async ({ page }) => {
  const other = await mr.createGroup(seeded.portfolio.id, `Tofu ${uniqueSuffix()}`);
  await openGroupPermissions(page);
  const env = seeded.environment.name;
  await page.getByTestId(`group-access-open-${other.name}`).click();
  await page.getByTestId(`group-permissions-more-${env}`).click();

  const read = page.getByTestId(`group-permission-${env}-READ`);
  const lock = page.getByTestId(`group-permission-${env}-LOCK`);
  await expect(read).not.toBeChecked();
  await lock.click();
  await expect(lock).toBeChecked();
  await expect(read).toBeChecked(); // it comes with any other
  await expect(page.getByTestId(`group-level-${env}-custom`)).toBeChecked();
  await page.getByTestId('group-permissions-strategy-role-create').click();
  const save = page.getByTestId('group-permissions-update');
  await save.click();
  await expect(save).toHaveCount(0);
  await savedRoles(other.id).toEqual(['LOCK', 'READ']);
  await expect.poll(() => mr.groupApplicationRoles(other.id)).toEqual(['APP_STRATEGY_CREATE']);

  // the page still has what it saved, so a second change is seen as one
  await page.getByTestId('group-permissions-strategy-role-all').click();
  await save.click();
  await expect(save).toHaveCount(0);
  await expect.poll(() => mr.groupApplicationRoles(other.id)).toEqual(['APP_STRATEGY_CREATE', 'APP_STRATEGY_EDIT_AND_DELETE']);
  await savedRoles(other.id).toEqual(['LOCK', 'READ']);
});

test("the administrators' access can't be changed", async ({ page }) => {
  const admins = await mr.portfolioAdminGroup(seeded.portfolio.id);
  await openGroupPermissions(page);
  await expect(page.getByTestId(`group-access-${admins.name}-${seeded.environment.name}`)).toBeDisabled();
  await page.getByTestId(`group-access-open-${admins.name}`).click();
  await expect(page.getByText("This portfolio's administrators can always do everything")).toBeVisible();
});
