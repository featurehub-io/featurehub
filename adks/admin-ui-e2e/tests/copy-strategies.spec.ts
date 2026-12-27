import { expect, Page, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, pickFromMenu, scrollTo, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * Copying strategies between environments in the Admin UI: features are chosen in isaan, their strategies are given
 * values for production, that is reviewed, and it is copied. What was copied is checked through the MR API.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

const thailand = [{
  id: 'thai', conditional: 'EQUALS', fieldName: 'country', values: ['thailand'], type: 'STRING',
}];
const china = [{ ...thailand[0], id: 'china', values: ['china'] }];

interface Copying extends Seeded {
  isaan: { id: string; name: string };
}

/** An application whose two features have strategies in isaan, and none in production, where both are unlocked. */
async function seedStrategies(label: string): Promise<Copying> {
  const seeded = await mr.seedApplicationWithServiceAccount(label);
  const isaan = await mr.createEnvironment(seeded.application.id, 'isaan');
  await mr.createFeature(seeded.application.id, 'kwong_pastry', 'BOOLEAN');
  await mr.createFeature(seeded.application.id, 'tofu', 'STRING');
  for (const [key, type] of [['kwong_pastry', 'valueBoolean'], ['tofu', 'valueString']]) {
    const value = key === 'tofu' ? 'soft' : false;
    await mr.setFeatureValue(seeded.environment.id, key, { locked: false, value, [type]: value });
  }
  await mr.setFeatureValue(isaan.id, 'kwong_pastry', {
    locked: false, value: false, valueBoolean: false,
    rolloutStrategies: [{ name: 'ling', value: true, attributes: thailand }],
  });
  await mr.setFeatureValue(isaan.id, 'tofu', {
    locked: false, value: 'soft', valueString: 'soft',
    rolloutStrategies: [{ name: 'silken', percentage: 200000, value: 'silken', attributes: [] }],
  });
  return { ...seeded, isaan };
}

async function openCopy(page: Page, seeded: Copying, as?: Person) {
  await signIn(page, as);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: /^Copy strategies( NEW)?$/ }).click();
  await choose(page, 'application-selector', seeded.application.name);
  await idle(page);
  await expect(page.getByTestId('copy-from')).toBeVisible();
}

async function press(page: Page, testId: string) {
  await scrollTo(page, page.getByTestId(testId));
  await page.getByTestId(testId).click();
}

/** Finds features with the search, and adds each of [keys]. What it finds stays open until they are all added. */
async function add(page: Page, text: string, ...keys: string[]) {
  await typeInto(page, page.getByTestId('copy-search'), text);
  if (!text) await page.keyboard.press('Delete');
  for (const key of keys) {
    await page.getByTestId(`copy-feature-${key}`).click();
    await expect(page.getByTestId(`copy-feature-${key}`)).toHaveAccessibleName(/is added/);
  }
  await page.keyboard.press('Escape');
  await expect(page.getByTestId('copy-search-close')).toHaveCount(0);
}

const strategies = async (seeded: Copying, key: string): Promise<any[]> =>
  (await mr.featureValue(seeded.environment.id, key)).rolloutStrategies ?? [];

test('strategies are found, given values, reviewed and copied', async ({ page }) => {
  const seeded = await seedStrategies('Copy strategies');
  await openCopy(page, seeded);
  const production = seeded.environment.name;

  // it starts from the first environment with anything to copy, which production doesn't have
  await expect(page.getByTestId('copy-from')).toContainText('isaan');
  await press(page, `copy-to-${production}`);
  await typeInto(page, page.getByTestId('copy-search'), 'silken');
  await expect(page.getByTestId('copy-feature-tofu')).toBeVisible();
  await expect(page.getByTestId('copy-feature-kwong_pastry')).toHaveCount(0);
  await expect(page.getByRole('group', { name: /silken at 20%/ })).toBeVisible();
  // several are added while it is open, and those added are listed under it, where they can be removed
  await add(page, '', 'kwong_pastry', 'tofu');
  await press(page, 'copy-remove-tofu');
  await expect(page.getByTestId('copy-remove-tofu')).toHaveCount(0);
  await expect(page.getByTestId('copy-remove-kwong_pastry')).toBeVisible();
  await add(page, 'tofu', 'tofu');
  await press(page, 'copy-next');

  await press(page, `copy-on-kwong_pastry-ling-${production}`);
  await press(page, 'copy-next');
  await expect(page.getByTestId(`copy-review-${production}`)).toContainText('People will see a change');
  expect(await strategies(seeded, 'kwong_pastry')).toHaveLength(0);

  await press(page, 'copy-next');
  await expect(page.getByTestId(`copy-outcome-${production}`)).toContainText('Copied');
  expect(await strategies(seeded, 'kwong_pastry')).toEqual([expect.objectContaining({
    name: 'ling', value: true, attributes: [expect.objectContaining({ fieldName: 'country', values: ['thailand'] })],
  })]);
  // the value everyone gets, to nobody yet
  expect(await strategies(seeded, 'tofu')).toEqual([
    expect.objectContaining({ name: 'silken', value: 'soft', percentage: 0 }),
  ]);

  // the same ones are there now, so there is nothing more to copy
  // (a new page, as Flutter leaves the controls it mirrors out of place once a scrolled page gets too short to scroll)
  await page.reload();
  await idle(page);
  await pickFromMenu(page, page.getByTestId('copy-from'), 'No policy isaan');
  await idle(page);
  await press(page, `copy-to-${production}`);
  await add(page, 'tofu', 'tofu');
  await press(page, 'copy-next');
  await press(page, 'copy-next');
  await expect(page.getByTestId(`copy-review-${production}`)).toContainText('Nothing to copy');
});

test('a locked feature is unlocked for the copy, and a strategy of the same name is added to, not replaced', async ({ page }) => {
  const seeded = await seedStrategies('Copy locked');
  const production = seeded.environment.name;
  await mr.setFeatureValue(seeded.environment.id, 'kwong_pastry', {
    value: false, valueBoolean: false, rolloutStrategies: [{ name: 'ling', value: false, attributes: china }],
  });
  await mr.setFeatureValue(seeded.environment.id, 'kwong_pastry', { locked: true });
  await openCopy(page, seeded);

  // production has a strategy too, and comes first
  await pickFromMenu(page, page.getByTestId('copy-from'), 'No policy isaan');
  await idle(page);
  await press(page, `copy-to-${production}`);
  await add(page, 'kwong_pastry', 'kwong_pastry');
  await press(page, 'copy-next');
  await press(page, `copy-unlock-kwong_pastry-${production}`);
  await press(page, `copy-add-kwong_pastry-ling-${production}`);
  await press(page, 'copy-next');
  await press(page, 'copy-next');

  await expect(page.getByTestId(`copy-outcome-${production}`)).toContainText('Copied');
  const value = await mr.featureValue(seeded.environment.id, 'kwong_pastry');
  expect(value.locked).toBe(true);
  expect(value.rolloutStrategies.map((s: any) => [s.name, s.attributes[0].values])).toEqual([
    ['ling', ['china']], ['ling (from isaan)', ['thailand']],
  ]);
});

test('an environment that changed meanwhile is not copied to, until it is reviewed again', async ({ page }) => {
  const seeded = await seedStrategies('Copy conflict');
  const production = seeded.environment.name;
  await openCopy(page, seeded);
  await press(page, `copy-to-${production}`);
  await add(page, 'tofu', 'tofu');
  await press(page, 'copy-next');
  await press(page, 'copy-next');
  await expect(page.getByTestId(`copy-review-${production}`)).toBeVisible();

  await mr.setFeatureValue(seeded.environment.id, 'tofu', { value: 'firm', valueString: 'firm' });
  await press(page, 'copy-next');
  await expect(page.getByTestId(`copy-outcome-${production}`)).toContainText('Nothing was copied');
  expect(await strategies(seeded, 'tofu')).toHaveLength(0);

  await press(page, 'copy-try-again');
  await idle(page);
  await press(page, 'copy-next');
  await expect(page.getByTestId(`copy-outcome-${production}`)).toContainText('Copied');
  expect(await strategies(seeded, 'tofu')).toHaveLength(1);

  // and a scheduled rollout can start with what was copied, where it was copied to
  await press(page, `copy-rollout-${production}`);
  await expect(page.getByTestId('rollout-name')).toBeVisible();
  await expect(page.getByText('silken').first()).toBeVisible();
});

test('a copy that is checked before a feature group giving something else is warned of', async ({ page }) => {
  const seeded = await seedStrategies('Copy before a group');
  const production = seeded.environment.name;
  await mr.createFeatureGroup(seeded.application.id, seeded.environment.id, 'keep silent', 'kwong_pastry', true, [
    { name: 'keep silent', attributes: thailand },
  ]);
  await openCopy(page, seeded);
  await pickFromMenu(page, page.getByTestId('copy-from'), 'No policy isaan');
  await idle(page);
  await press(page, `copy-to-${production}`);
  await add(page, '', 'kwong_pastry', 'tofu');
  await press(page, 'copy-next');
  await expect(page.getByRole('group', { name: /Checked before keep silent, so anyone who matches both gets OFF instead/ }))
    .toBeVisible();
  await press(page, 'copy-next');
  await expect(page.getByTestId(`copy-review-${production}`)).toContainText('People will see a change');
  // tofu's is for nobody yet
  await expect(page.getByTestId(`copy-review-${production}`)).toContainText('What people get changes for 1 feature');
});

test('what is chosen is kept when the window is made narrow, and wide again', async ({ page }) => {
  const seeded = await seedStrategies('Copy narrow');
  await openCopy(page, seeded);
  await press(page, `copy-to-${seeded.environment.name}`);
  await add(page, 'tofu', 'tofu');
  const { width, height } = page.viewportSize()!;
  await page.setViewportSize({ width: 420, height });
  await expect(page.getByTestId('copy-step-choose')).toHaveAccessibleName('Choose features (1 chosen)');
  await page.setViewportSize({ width, height });
  await expect(page.getByTestId('copy-step-choose')).toHaveAccessibleName('Choose features (1 chosen)');
  await expect(page.getByTestId(`copy-to-${seeded.environment.name}`)).toBeChecked();
});

test('someone who can only read an environment can not copy to it', async ({ page, baseURL }) => {
  const seeded = await seedStrategies('Copy read only');
  const group = await mr.createGroup(seeded.portfolio.id, 'always wonder');
  await mr.setGroupRoles(seeded.portfolio.id, group.id, {
    applicationId: seeded.application.id,
    environments: { [seeded.isaan.id]: ['READ', 'CHANGE_VALUE'], [seeded.environment.id]: ['READ'] },
  });
  const person = await mr.createPerson(`Orm copying ${uniqueSuffix()}`, [group.id]);
  await openCopy(page, seeded, person);
  const production = page.getByTestId(`copy-to-${seeded.environment.name}`);
  await expect(production).toHaveAccessibleName(/view only/);
  await expect(production).toBeDisabled();

  const orm = await MrApi.connectAs(baseURL!, person);
  const from = await mr.featureValue(seeded.isaan.id, 'tofu');
  const to = await mr.featureValue(seeded.environment.id, 'tofu');
  const refused = await orm.send('POST', `/environment/${seeded.environment.id}/copy-strategies`, {
    fromEnvironmentId: seeded.isaan.id,
    features: [{
      featureId: (await mr.feature(seeded.application.id, 'tofu')).id, fromVersion: from.version, version: to.version,
      strategies: [{ type: 'FEATURE', strategyId: from.rolloutStrategies[0].id, value: 'juad' }],
    }],
    groups: [],
  });
  expect(refused.status()).toBe(403);
  expect(await strategies(seeded, 'tofu')).toHaveLength(0);
  await orm.dispose();
});
