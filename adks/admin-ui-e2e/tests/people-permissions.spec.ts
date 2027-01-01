import { expect, Page, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import {
  chooseIn, closeMenu, expectMenu, idle, menuOption, MenuOption, openFeatureMenu, openFeatures, saveValueAndClose, signIn, typeInto,
} from './support/admin';
import { skipWithToken } from './support/token';

skipWithToken();

/**
 * New people, each in a group of their own with one set of permissions, see the menu options those permissions
 * allow, and can do what the options are for. Everything is seeded through the MR API as the superuser; each test
 * signs in as its person and checks the UI.
 */

let mr: MrApi;
let seeded: Seeded;
const key = 'kwong_pastry_open';

/** What everyone in a portfolio sees, whatever their permissions. */
const everyone: MenuOption[] = ['applications', 'features', 'featureGroups', 'applicationStrategies', 'apiKeys'];

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
  await mr.createFeature(seeded.application.id, key);
});

test.afterAll(async () => {
  await mr?.dispose();
});

/** A new person in a new group of the seeded portfolio that has [roles]. */
async function personWith(who: string, roles: Parameters<MrApi['setGroupRoles']>[2]): Promise<Person> {
  const group = await mr.createGroup(seeded.portfolio.id, `Omu and Co ${who} ${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, roles);
  return mr.createPerson(`Ling ${who} ${uniqueSuffix()}`, [group.id]);
}

/** Read access to the seeded environment, and [more] on top. */
function readPlus(more: Parameters<MrApi['setGroupRoles']>[2] = {}): Parameters<MrApi['setGroupRoles']>[2] {
  return { ...more, environments: { [seeded.environment.id]: ['READ'], ...more.environments } };
}

/** The value editor of the seeded feature in the seeded environment. */
async function openValue(page: Page, featureKey = key) {
  await page.getByTestId(`feature-value-${featureKey}-${seeded.environment.name}`).click();
  await expect(page.getByTestId('feature-value-editor')).toBeVisible();
}

test('a portfolio admin sees the application and portfolio settings, and can create a group', async ({ page }) => {
  const admin = await mr.portfolioAdminGroup(seeded.portfolio.id);
  const person = await mr.createPerson(`Orm portfolio admin ${uniqueSuffix()}`, [admin.id]);

  await signIn(page, person);
  await idle(page);
  await expectMenu(page, [...everyone, 'environments', 'groupPermissions', 'serviceAccountPermissions',
    'integrations', 'groups', 'serviceAccounts', 'portfolioStrategies', 'featureFilters', 'environmentPolicies']);

  const name = `Fwend ${uniqueSuffix()}`;
  await menuOption(page, 'groups').click();
  await page.getByRole('button', { name: 'Create new group' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Group name' }), name);
  await page.getByRole('button', { name: 'Create', exact: true }).click();
  await expect(page.getByText(`Group '${name}' created!`).first()).toBeVisible();

  await expect.poll(async () => (await mr.groups(seeded.portfolio.id)).map(g => g.name)).toContain(name);
});

test('a group member manager sees Groups, and can add someone to a group', async ({ page }) => {
  const person = await personWith('group member manager', { portfolio: ['GROUP_MEMBER_MANAGER'] });
  const other = await personWith('reader for gmm', readPlus());
  const group = await mr.createGroup(seeded.portfolio.id, `Uni ${uniqueSuffix()}`);

  await signIn(page, person);
  await idle(page);
  await expectMenu(page, [...everyone, 'groups']);

  await menuOption(page, 'groups').click();
  await page.getByTestId(`group-select-${group.name}`).click();
  await idle(page); // until the chosen group's page has replaced the one before it
  await typeInto(page, page.getByTestId('group-member-find'), other.email);
  await page.getByTestId(`group-member-add-${other.email}`).click();
  await expect(page.getByText(`${other.name} added to ${group.name}`).first()).toBeVisible();
  await expect.poll(() => mr.groupMemberEmails(group.id)).toContain(other.email);

  // taken out again, and put back
  await page.getByTestId(`group-member-remove-${other.email}`).click();
  await expect.poll(() => mr.groupMemberEmails(group.id)).not.toContain(other.email);
  await expect(page.getByText(`${other.name} removed from ${group.name}`).first()).toBeVisible();
  await page.getByTestId('undo').click();
  await expect.poll(() => mr.groupMemberEmails(group.id)).toContain(other.email);
  await expect(page.getByTestId(`group-member-remove-${other.email}`)).toBeVisible();
});

test('someone who can only read features sees them, but cannot change, create or delete them', async ({ page }) => {
  const person = await personWith('reader', readPlus());

  await signIn(page, person);
  await idle(page);
  await expectMenu(page, everyone);
  await expect(page.getByText('Portfolio Settings')).toHaveCount(0);

  await openFeatures(page, seeded.application.name);
  await expect(page.getByTestId(`feature-value-${key}-${seeded.environment.name}`)).toHaveAccessibleName(/OFF/);
  await expect(page.getByRole('button', { name: 'Create New Feature' })).toHaveCount(0);

  await openFeatureMenu(page, key);
  await expect(page.getByRole('menuitem', { name: 'View details' })).toBeVisible();
  await expect(page.getByRole('menuitem', { name: 'Edit details' })).toHaveCount(0);
  await expect(page.getByRole('menuitem', { name: 'Delete' })).toHaveCount(0);
  await closeMenu(page);

  await openValue(page);
  await expect(page.getByRole('button', { name: 'Click to unlock' })).toHaveCount(0);
});

test('someone who can create and edit features creates one and renames it', async ({ page }) => {
  // FEATURE_CREATE is given with FEATURE_EDIT (or FEATURE_EDIT_AND_DELETE): creating alone is not a role people get
  const person = await personWith('creator', readPlus({
    applicationId: seeded.application.id, application: ['FEATURE_CREATE', 'FEATURE_EDIT'],
  }));
  const newKey = `ormkorn_${uniqueSuffix()}`;
  const newName = `Ormkorn ${uniqueSuffix()}`;

  await signIn(page, person);
  await idle(page);
  await expectMenu(page, [...everyone, 'featureFilters']);

  await openFeatures(page, seeded.application.name);
  await page.getByRole('button', { name: 'Create New Feature' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Feature name' }), newKey);
  await typeInto(page, page.getByRole('textbox', { name: 'Feature key' }), newKey);
  // the type dropdown is named by what it shows: the hint until a type is picked
  await page.getByRole('button', { name: 'Select feature type' }).click();
  await page.getByRole('menuitem', { name: 'Standard flag (boolean)' }).click();
  await expect(page.getByRole('button', { name: 'Standard flag (boolean)' })).toBeVisible();
  await page.getByRole('button', { name: 'Create', exact: true }).click();
  await expect(page.getByText(`Feature ${newKey} created!`).first()).toBeVisible();
  await expect.poll(() => mr.featureKeys(seeded.application.id)).toContain(newKey);

  await openFeatureMenu(page, newKey);
  await page.getByRole('menuitem', { name: 'Edit details' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Feature name' }), newName);
  await page.getByRole('button', { name: 'Update', exact: true }).click();
  await expect(page.getByText(`Feature ${newName} updated!`).first()).toBeVisible();
  await expect.poll(async () => (await mr.feature(seeded.application.id, newKey)).name).toBe(newName);
});

test('someone who can change values turns a flag on, but cannot create or delete features', async ({ page }) => {
  const changeKey = `char_siu_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, changeKey);
  // new flags are locked, and unlocking is a permission of its own: the superuser unlocks it for them
  await mr.unlockFeatureValue(seeded.environment.id, changeKey);
  const person = await personWith('value changer', {
    environments: { [seeded.environment.id]: ['READ', 'CHANGE_VALUE'] },
  });

  await signIn(page, person);
  await idle(page);
  await expectMenu(page, everyone);

  await openFeatures(page, seeded.application.name);
  await expect(page.getByRole('button', { name: 'Create New Feature' })).toHaveCount(0);
  await openFeatureMenu(page, changeKey);
  await expect(page.getByRole('menuitem', { name: 'View details' })).toBeVisible();
  await expect(page.getByRole('menuitem', { name: 'Delete' })).toHaveCount(0);
  await closeMenu(page);

  const cell = page.getByTestId(`feature-value-${changeKey}-${seeded.environment.name}`);
  await openValue(page, changeKey);
  await chooseIn(page, page.getByTestId('feature-value-boolean'), 'On');
  await saveValueAndClose(page);

  await expect(cell).toHaveAccessibleName(/ON/);
  await expect.poll(async () => (await mr.featureValue(seeded.environment.id, changeKey)).valueBoolean).toBe(true);
});

test('someone who can create, edit and delete features deletes one', async ({ page }) => {
  const deleteKey = `tofu_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, deleteKey);
  // what the Admin UI gives for "Create / Edit / Delete features"
  const person = await personWith('deleter', readPlus({
    applicationId: seeded.application.id, application: ['FEATURE_CREATE', 'FEATURE_EDIT_AND_DELETE'],
  }));

  await signIn(page, person);
  await idle(page);
  await expectMenu(page, [...everyone, 'featureFilters']);

  await openFeatures(page, seeded.application.name);
  await expect(page.getByRole('button', { name: 'Create New Feature' })).toBeVisible();

  await openFeatureMenu(page, deleteKey);
  await expect(page.getByRole('menuitem', { name: 'Edit details' })).toBeVisible();
  await page.getByRole('menuitem', { name: 'Delete' }).click();
  await page.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect(page.getByText(`Feature '${deleteKey}' deleted!`).first()).toBeVisible();
  await expect.poll(() => mr.featureKeys(seeded.application.id)).not.toContain(deleteKey);
});
