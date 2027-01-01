import { APIResponse, expect, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { skipWithToken } from './support/token';

skipWithToken();

/**
 * The other tests show that the Admin UI hides what someone may not do. These check that the server refuses it too:
 * each new person calls the MR API with their own sign-in, the way someone could without the Admin UI, and the call
 * is refused and changes nothing. There is no browser here.
 */

let mr: MrApi;
let seeded: Seeded;
const people: MrApi[] = [];

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterAll(async () => {
  for (const api of people) {
    await api.dispose();
  }
  await mr?.dispose();
});

/** The MR API as a new person in a new group of the seeded portfolio that has [roles]. */
async function apiAs(baseURL: string, who: string, roles: Parameters<MrApi['setGroupRoles']>[2]): Promise<MrApi> {
  const group = await mr.createGroup(seeded.portfolio.id, `Omu and Co ${who} ${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, roles);
  const person: Person = await mr.createPerson(`Ling ${who} ${uniqueSuffix()}`, [group.id]);
  const api = await MrApi.connectAs(baseURL, person);
  people.push(api);
  return api;
}

/** Read access to the seeded environment, and [more] on top. */
function readPlus(more: Parameters<MrApi['setGroupRoles']>[2] = {}): Parameters<MrApi['setGroupRoles']>[2] {
  return { ...more, environments: { [seeded.environment.id]: ['READ'], ...more.environments } };
}

/**
 * Checks the call was refused: as not allowed (403), as conflicting with a lock (409), or as not found (404) when the
 * person may not even see what they named.
 */
async function expectRefused(response: APIResponse, what: string, statuses = [403]) {
  expect(statuses, `${what}: ${response.status()} ${await response.text()}`).toContain(response.status());
}

/** A new flag in the seeded application, unlocked in the seeded environment if [unlocked]. */
async function newFlag(prefix: string, unlocked = false): Promise<string> {
  const key = `${prefix}_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, key);
  if (unlocked) {
    await mr.unlockFeatureValue(seeded.environment.id, key);
  }
  return key;
}

test('someone who can only read features cannot change a value, or create or delete a feature', async ({ baseURL }) => {
  const key = await newFlag('read_only', true);
  const reader = await apiAs(baseURL!, 'reader', readPlus());
  const value = await mr.featureValue(seeded.environment.id, key);

  // they can read it
  expect((await reader.send('GET', `/features/${seeded.environment.id}/feature/${key}`)).status()).toBe(200);

  await expectRefused(await reader.send('PUT', `/features/${seeded.environment.id}/feature/${key}`,
    { ...value, value: true, valueBoolean: true }), 'change a value');
  expect((await mr.featureValue(seeded.environment.id, key)).valueBoolean).toBe(false);

  const newKey = `sneaky_${uniqueSuffix()}`;
  await expectRefused(await reader.send('POST', `/application/${seeded.application.id}/features`,
    { key: newKey, name: newKey, valueType: 'BOOLEAN' }), 'create a feature');
  await expectRefused(await reader.send('DELETE', `/application/${seeded.application.id}/features/${key}`),
    'delete a feature');
  const keys = await mr.featureKeys(seeded.application.id);
  expect(keys).toContain(key);
  expect(keys).not.toContain(newKey);
});

test('someone who can change values cannot unlock a locked value, or change it', async ({ baseURL }) => {
  const key = await newFlag('locked_down');
  const changer = await apiAs(baseURL!, 'value changer', {
    environments: { [seeded.environment.id]: ['READ', 'CHANGE_VALUE'] },
  });
  const value = await mr.featureValue(seeded.environment.id, key);
  expect(value.locked).toBe(true);

  await expectRefused(await changer.send('PUT', `/features/${seeded.environment.id}/feature/${key}`,
    { ...value, locked: false }), 'unlock a value', [403, 409]);
  await expectRefused(await changer.send('PUT', `/features/${seeded.environment.id}/feature/${key}`,
    { ...value, value: true, valueBoolean: true }), 'change a locked value', [409]);

  const after = await mr.featureValue(seeded.environment.id, key);
  expect(after.locked).toBe(true);
  expect(after.valueBoolean).toBe(false);
});

test('someone who can set values cannot retire one, and someone who can retire cannot set one', async ({ baseURL }) => {
  const key = await newFlag('split', true);
  const path = `/features/${seeded.environment.id}/feature/${key}`;
  const setter = await apiAs(baseURL!, 'value setter', {
    environments: { [seeded.environment.id]: ['READ', 'SET_VALUE'] },
  });
  const retirer = await apiAs(baseURL!, 'retirer', { environments: { [seeded.environment.id]: ['READ', 'RETIRE'] } });

  const value = await mr.featureValue(seeded.environment.id, key);
  await expectRefused(await setter.send('PUT', path, { ...value, retired: true }), 'retire a value');
  await expectRefused(await retirer.send('PUT', path, { ...value, value: true, valueBoolean: true }), 'set a value');
  const unchanged = await mr.featureValue(seeded.environment.id, key);
  expect([unchanged.valueBoolean, unchanged.retired]).toEqual([false, false]);

  expect((await setter.send('PUT', path, { ...unchanged, value: true, valueBoolean: true })).status()).toBe(200);
  const set = await mr.featureValue(seeded.environment.id, key);
  expect((await retirer.send('PUT', path, { ...set, retired: true })).status()).toBe(200);
  const after = await mr.featureValue(seeded.environment.id, key);
  expect([after.valueBoolean, after.retired]).toEqual([true, true]);
});

test('someone who is not an administrator cannot give a group access to an environment', async ({ baseURL }) => {
  const group = await mr.createGroup(seeded.portfolio.id, `Fiona ${uniqueSuffix()}`);
  const setter = await apiAs(baseURL!, 'not an administrator', {
    environments: { [seeded.environment.id]: ['READ', 'SET_VALUE'] },
  });
  const { version } = (await (await mr.send('GET', `/group/${group.id}`)).json());

  await expectRefused(await setter.send('PUT',
    `/portfolio/${seeded.portfolio.id}/v2/group?updateEnvironmentGroupRoles=true`, {
      id: group.id, version,
      environmentRoles: [{ environmentId: seeded.environment.id, groupId: group.id, roles: ['READ', 'RETIRE'] }],
    }), 'give a group a role', [403, 404]);
  expect((await mr.groupEnvironmentRoles(group.id))[seeded.environment.id] ?? []).toEqual([]);
});

test('someone who can create and edit features cannot delete one', async ({ baseURL }) => {
  // FeatureResource.deleteFeatureForApplication checks only featureEditorCheck, which FEATURE_EDIT passes: the server
  // archives the feature. Remove this line once the server requires FEATURE_EDIT_AND_DELETE.
  test.fail(true, 'the MR API lets FEATURE_EDIT delete features');
  const key = await newFlag('keeper');
  const editor = await apiAs(baseURL!, 'editor', readPlus({
    applicationId: seeded.application.id, application: ['FEATURE_CREATE', 'FEATURE_EDIT'],
  }));

  await expectRefused(await editor.send('DELETE', `/application/${seeded.application.id}/features/${key}`),
    'delete a feature');
  expect(await mr.featureKeys(seeded.application.id)).toContain(key);
});

test('someone who can edit application strategies, but not delete them, cannot delete one', async ({ baseURL }) => {
  const strategy = await mr.createApplicationStrategy(seeded.application.id, `Isaan ${uniqueSuffix()}`, 'thailand');
  const editor = await apiAs(baseURL!, 'strategy editor', readPlus({
    applicationId: seeded.application.id, application: ['APP_STRATEGY_EDIT'],
  }));

  await expectRefused(await editor.send('DELETE',
    `/application/${seeded.application.id}/rollout-strategy/${strategy.id}`), 'delete an application strategy');
  expect((await mr.applicationStrategies(seeded.application.id)).map(s => s.strategy.id)).toContain(strategy.id);
});

test('someone who cannot manage group members cannot add someone to a group', async ({ baseURL }) => {
  const group = await mr.createGroup(seeded.portfolio.id, `Uni ${uniqueSuffix()}`);
  const other = await mr.createPerson(`Orm bystander ${uniqueSuffix()}`, []);
  const reader = await apiAs(baseURL!, 'not a manager', readPlus());

  // they cannot see the group, so the server does not say it exists
  await expectRefused(await reader.send('POST', `/group/${group.id}/person/${other.id}`), 'add someone to a group',
    [403, 404]);
  expect(await mr.groupMemberEmails(group.id)).not.toContain(other.email);
});

test('someone who is not a portfolio admin cannot create an environment', async ({ baseURL }) => {
  const reader = await apiAs(baseURL!, 'not an admin', readPlus());
  const name = `sneaky-${uniqueSuffix()}`;

  await expectRefused(await reader.send('POST', `/application/${seeded.application.id}/environment`,
    { name, description: name }),
    'create an environment');
  expect((await mr.environments(seeded.application.id)).map(e => e.name)).not.toContain(name);
});
