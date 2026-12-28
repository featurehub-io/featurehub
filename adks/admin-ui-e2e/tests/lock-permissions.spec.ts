import { expect, Page, test } from '@playwright/test';
import { EnvironmentRole, MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { idle, openFeatures, signIn } from './support/admin';

/**
 * Locking and unlocking a value are permissions of their own (LOCK and UNLOCK), apart from changing it
 * (CHANGE_VALUE). New people with one of them lock or unlock a flag through the value editor; someone who can only
 * change values is offered neither. The editor's lock control is named by what it does: "Click to lock" or
 * "Click to unlock", and is disabled when the person may not do that. The lock state is in the name of the group that
 * holds it ("Locked status Feature is unlocked and can be changed").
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

/** A new person in a new group of the seeded portfolio with [roles] in the seeded environment. */
async function personWith(who: string, roles: EnvironmentRole[]): Promise<Person> {
  const group = await mr.createGroup(seeded.portfolio.id, `Omu and Co ${who} ${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, { environments: { [seeded.environment.id]: roles } });
  return mr.createPerson(`Ling ${who} ${uniqueSuffix()}`, [group.id]);
}

/** A new flag: new flags start locked. */
async function newFlag(prefix: string): Promise<string> {
  const key = `${prefix}_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, key);
  return key;
}

/** Signs [person] in and opens the value editor of [key] in the seeded environment. */
async function openValueAs(page: Page, person: Person, key: string) {
  await signIn(page, person);
  await idle(page);
  await openFeatures(page, seeded.application.name);
  await page.getByTestId(`feature-value-${key}-${seeded.environment.name}`).click();
  await expect(page.getByTestId('feature-value-editor')).toBeVisible();
}

/** The part of the value editor that shows whether the value is locked, and holds the lock control. */
function lockStatus(page: Page) {
  return page.getByRole('group', { name: /Locked status/ });
}

async function save(page: Page) {
  await page.getByTestId('feature-value-save').click();
  await expect(page.getByTestId('feature-value-editor')).toHaveCount(0);
  await idle(page);
}

test('someone who can unlock values unlocks a new flag', async ({ page }) => {
  const key = await newFlag('khanom');
  const person = await personWith('unlocker', ['READ', 'UNLOCK']);

  await openValueAs(page, person, key);
  await page.getByRole('button', { name: 'Click to unlock' }).click();
  await expect(lockStatus(page)).toHaveAccessibleName(/Feature is unlocked and can be changed/);
  // they cannot lock it again
  await expect(lockStatus(page).getByRole('button')).toBeDisabled();
  await save(page);

  const cell = page.getByTestId(`feature-value-${key}-${seeded.environment.name}`);
  await expect(cell).not.toHaveAccessibleName(/Locked/);
  await expect.poll(async () => (await mr.featureValue(seeded.environment.id, key)).locked).toBe(false);
});

test('someone who can lock values locks an unlocked flag, and cannot unlock it again', async ({ page }) => {
  const key = await newFlag('khanom_krok');
  await mr.unlockFeatureValue(seeded.environment.id, key);
  const person = await personWith('locker', ['READ', 'LOCK']);

  await openValueAs(page, person, key);
  await page.getByRole('button', { name: 'Click to lock' }).click();
  await save(page);

  const cell = page.getByTestId(`feature-value-${key}-${seeded.environment.name}`);
  await expect(cell).toHaveAccessibleName(/Locked/);
  await expect.poll(async () => (await mr.featureValue(seeded.environment.id, key)).locked).toBe(true);

  await cell.click();
  await expect(page.getByTestId('feature-value-editor')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Click to unlock' })).toHaveCount(0);
});

test('someone who can only change values is offered neither lock nor unlock', async ({ page }) => {
  const locked = await newFlag('khanom_chan');
  const unlocked = await newFlag('khanom_tom');
  await mr.unlockFeatureValue(seeded.environment.id, unlocked);
  const person = await personWith('changer', ['READ', 'CHANGE_VALUE']);

  await openValueAs(page, person, locked);
  await expect(page.getByRole('button', { name: 'Click to unlock' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Close', exact: true }).click();
  await expect(page.getByTestId('feature-value-editor')).toHaveCount(0);

  await page.getByTestId(`feature-value-${unlocked}-${seeded.environment.name}`).click();
  await expect(page.getByTestId('feature-value-editor')).toBeVisible();
  await expect(lockStatus(page)).toHaveAccessibleName(/Feature is unlocked and can be changed/);
  await expect(page.getByRole('button', { name: 'Click to lock' })).toHaveCount(0);
});

test('someone who can only retire values retires a flag, but cannot change its value', async ({ page }) => {
  const key = await newFlag('khanom_buang');
  await mr.unlockFeatureValue(seeded.environment.id, key);
  const person = await personWith('retirer', ['READ', 'RETIRE']);

  await openValueAs(page, person, key);
  // the choices of the value do not open
  await page.getByTestId('feature-value-boolean').click();
  await expect(page.getByRole('menuitem', { name: 'On', exact: true })).toHaveCount(0);
  await page.getByTestId('feature-value-retired').click();
  await save(page);

  await expect.poll(async () => (await mr.featureValue(seeded.environment.id, key)).retired).toBe(true);
  expect((await mr.featureValue(seeded.environment.id, key)).valueBoolean).toBe(false);
});

test('someone who can only set values cannot retire a flag', async ({ page }) => {
  const key = await newFlag('khanom_thuai');
  await mr.unlockFeatureValue(seeded.environment.id, key);
  const person = await personWith('setter', ['READ', 'SET_VALUE']);

  await openValueAs(page, person, key);
  await page.getByTestId('feature-value-retired').click();
  // nothing was changed, so there is nothing to save
  await expect(page.getByTestId('feature-value-save')).toHaveCount(0);
});
