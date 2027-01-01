import { expect, Locator, Page, test } from '@playwright/test';
import { MrApi, Person, Seeded, superuser, uniqueSuffix } from './support/mr';
import {
  choose, escapeRegExp, idle, menuOption, pickFromMenu, said, selectApplication, selectPortfolio, signIn, typeInto,
} from './support/admin';

/**
 * Scheduled rollouts in the Admin UI: a draft is made with the ramp helper, scrubbed through in the preview, saved and
 * enabled. Its points are far enough off that none runs during the test.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

const key = 'kwong_pastry';

/** An application whose feature has a strategy at 5% in production, where it is locked as new values there are. */
async function seedFeature(label?: string): Promise<Seeded> {
  const seeded = await mr.seedApplicationWithServiceAccount(label);
  await mr.createFeature(seeded.application.id, key, 'STRING');
  await mr.setFeatureValue(seeded.environment.id, key, {
    locked: false, value: 'tofu', valueString: 'tofu',
    rolloutStrategies: [{ name: 'isaan', percentage: 50000, value: 'char-siu', attributes: [] }],
  });
  await mr.setFeatureValue(seeded.environment.id, key, { locked: true });
  return seeded;
}

async function openRollouts(page: Page, seeded: Seeded, as?: Person) {
  await signIn(page, as);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Scheduled Rollouts', exact: true }).click();
  await selectApplication(page, seeded.application.name);
  await idle(page);
}

/** Moves a slider with the keyboard, as someone who tabbed to it would. */
async function press(page: Page, slider: Locator, arrow: 'ArrowLeft' | 'ArrowRight') {
  // just after a click it can't be focused
  await expect(slider).toBeEnabled();
  await slider.focus();
  await expect(slider).toBeFocused();
  await idle(page);
  await page.keyboard.press(arrow);
}

async function rollouts(seeded: Seeded): Promise<any[]> {
  const response = await mr.send('GET', `/environment/${seeded.environment.id}/scheduled-rollouts`);
  expect(response.ok()).toBeTruthy();
  return (await response.json()).scheduledRollouts;
}

test('a ramp is drafted, scrubbed through, saved and enabled', async ({ page }) => {
  const seeded = await seedFeature('Rollout ramp');
  await openRollouts(page, seeded);

  await page.getByTestId('rollout-new').click();
  await typeInto(page, page.getByTestId('rollout-name'), 'Always Wonder ramp');
  await pickFromMenu(page, page.getByTestId('rollout-add-feature'), key);

  await page.getByTestId('rollout-fill-ramp').click();
  await typeInto(page, page.getByTestId('rollout-ramp-from'), '25');
  await expect(page.getByTestId('rollout-ramp-ok')).toContainText('Fill in ramp');
  await page.getByTestId('rollout-ramp-ok').click();
  await expect(page.getByText('75%')).toBeVisible();
  await idle(page);

  const scrubber = page.getByRole('slider');
  await expect(scrubber).toHaveAttribute('aria-valuetext', 'Now');
  await expect(page.getByText('5%', { exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Next point' }).click();
  await expect(scrubber).toHaveAttribute('aria-valuetext', /^Point 1 of 4/);
  await page.getByRole('button', { name: 'Play', exact: true }).click();
  await expect(scrubber).toHaveAttribute('aria-valuetext', /^Point 4 of 4/, { timeout: 10_000 });

  await page.getByTestId(`rollout-unlock-${key}`).click();
  await page.getByTestId('rollout-save').click();
  await expect(page.getByTestId('rollout-status-Always Wonder ramp')).toContainText('Draft');

  const [draft] = await rollouts(seeded);
  expect(draft.featureValues[0].targets.map((t: any) => t.steps.map((s: any) => s.percentage.set)))
    .toEqual([[250000, 500000, 750000, 1000000]]);
  expect(draft.featureValues[0].unlock).toBe(true);

  await page.getByRole('button', { name: 'Actions for Always Wonder ramp' }).click();
  await page.getByRole('menuitem', { name: 'Enable' }).click();
  await page.getByTestId('rollout-action-ok').click();
  await expect(page.getByTestId('rollout-status-Always Wonder ramp')).toContainText('Scheduled');
  expect((await rollouts(seeded))[0].status).toBe('SCHEDULED');

  // cancelling it can be thought better of
  await page.getByRole('button', { name: 'Actions for Always Wonder ramp' }).click();
  await page.getByRole('menuitem', { name: 'Cancel rollout' }).click();
  await expect(said(page, 'This rollout stops for good')).toBeVisible();
  await page.getByRole('button', { name: 'Keep rollout' }).click();
  await expect(page.getByTestId('rollout-action-ok')).toHaveCount(0);
  expect((await rollouts(seeded))[0].status).toBe('SCHEDULED');
});

test('someone who can only read sees them, and can not change them', async ({ page, baseURL }) => {
  const seeded = await seedFeature('Rollout read only');
  const value = await mr.featureValue(seeded.environment.id, key);
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Keep Silent', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [{ at: '2099-01-04T10:00:00Z', value: { set: 'juad' } }] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();

  const group = await mr.createGroup(seeded.portfolio.id, `fwend-${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, { environments: { [seeded.environment.id]: ['READ'] } });
  const reader = await mr.createPerson(`Fiona ${uniqueSuffix()}`, [group.id]);

  await openRollouts(page, seeded, reader);
  await expect(page.getByTestId('rollout-status-Keep Silent')).toContainText('Draft');
  await expect(page.getByRole('button', { name: 'Edit Keep Silent' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Actions for Keep Silent' })).toHaveCount(0);

  await page.getByRole('button', { name: 'View Keep Silent' }).click();
  await expect(page.getByTestId('rollout-view-status')).toContainText('Draft');
  const slider = page.getByRole('slider');
  await expect(slider).toHaveAttribute('aria-valuetext', 'Before it started (now)');
  await press(page, slider, 'ArrowRight');
  await expect(slider).toHaveAttribute('aria-valuetext', /^Point 1 of 1/);
  await expect(page.getByText('juad', { exact: true })).toBeVisible();
  await expect(page.getByTestId('rollout-view-edit')).toHaveCount(0);
  await expect(page.getByTestId('rollout-view-enable')).toHaveCount(0);
  await expect(page.getByTestId('rollout-save')).toHaveCount(0);
  await page.getByTestId('rollout-back').click();
  await expect(page.getByTestId('rollout-status-Keep Silent')).toBeVisible();

  const asReader = await MrApi.connectAs(baseURL!, reader);
  const refused = await asReader.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(refused.status()).toBe(403);
  await asReader.dispose();
});

/** People who can change values in the seeded environment, and one who can only look. */
async function seedPeople(seeded: Seeded) {
  const suffix = uniqueSuffix();
  const changers = await mr.createGroup(seeded.portfolio.id, `omu-${suffix}`);
  await mr.setGroupRoles(seeded.portfolio.id, changers.id,
    { environments: { [seeded.environment.id]: ['READ', 'LOCK', 'UNLOCK', 'CHANGE_VALUE'] } });
  const readers = await mr.createGroup(seeded.portfolio.id, `fwend-${suffix}`);
  await mr.setGroupRoles(seeded.portfolio.id, readers.id, { environments: { [seeded.environment.id]: ['READ'] } });
  return {
    orm: await mr.createPerson(`Orm ${suffix}`, [changers.id]),
    // in the same group as Orm
    tofu: await mr.createPerson(`Tofu ${suffix}`, [changers.id]),
    fiona: await mr.createPerson(`Fiona ${suffix}`, [readers.id]),
  };
}

test('its owner gives it to someone, who then chooses its editors', async ({ page, baseURL }) => {
  test.setTimeout(120_000);
  const seeded = await seedFeature('Rollout owner');
  const { orm, tofu, fiona } = await seedPeople(seeded);
  const value = await mr.featureValue(seeded.environment.id, key);
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Keep Silent hours', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [{ at: '2099-01-04T10:00:00Z', value: { set: 'juad' } }] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const { id } = await created.json();
  const editors = async () => (await (await mr.send('GET', `/scheduled-rollout/${id}/editors`)).json()).editors
    .map((e: any) => e.id);

  await openRollouts(page, seeded);
  await page.getByRole('button', { name: 'View Keep Silent hours' }).click();
  await expect(page.getByTestId('rollout-view-status')).toBeVisible();
  const actions = page.getByRole('button', { name: 'Actions for Keep Silent hours' });
  await actions.click();
  await page.getByRole('menuitem', { name: 'Editors' }).click();
  await typeInto(page, page.getByTestId('rollout-person-search'), fiona.name);
  await page.getByRole('button', { name: fiona.name }).click();
  await page.getByTestId('rollout-editors-ok').click();
  await expect.poll(editors).toEqual([fiona.id]);

  // an editor is offered without searching, and what they lack is said
  await actions.click();
  await page.getByRole('menuitem', { name: 'Transfer ownership' }).click();
  await page.getByRole('button', { name: fiona.name }).click();
  await expect(said(page, `${fiona.name} is missing 2 permissions in ${seeded.environment.name}`)).toBeVisible();
  await expect(said(page, 'Set value')).toBeVisible();
  await page.getByRole('button', { name: 'Choose someone else' }).click();
  await typeInto(page, page.getByTestId('rollout-person-search'), orm.name);
  await page.getByRole('button', { name: orm.name }).click();
  await expect(said(page, `${orm.name} has every permission`)).toBeVisible();
  await page.getByTestId('rollout-transfer-ok').click();
  await expect(page.getByText(`Owner: ${orm.name}`)).toBeVisible();

  // the new owner isn't an administrator, so can choose people in their own groups, but not others
  const theirs = await page.context().browser()!.newContext({ baseURL, viewport: { width: 1400, height: 900 } });
  try {
    const own = await theirs.newPage();
    await openRollouts(own, seeded, orm);
    await own.getByRole('button', { name: 'View Keep Silent hours' }).click();
    await expect(own.getByTestId('rollout-view-status')).toBeVisible();
    await own.getByRole('button', { name: 'Actions for Keep Silent hours' }).click();
    await own.getByRole('menuitem', { name: 'Editors' }).click();
    await own.getByRole('button', { name: `Remove ${fiona.name}` }).click();
    // what is typed while the dialog is still changing can be lost
    await expect(async () => {
      await typeInto(own, own.getByTestId('rollout-person-search'), tofu.name);
      await expect(own.getByRole('button', { name: tofu.name })).toBeVisible({ timeout: 5000 });
    }).toPass();
    await own.getByRole('button', { name: tofu.name }).click();
    await own.getByTestId('rollout-editors-ok').click();
    await expect.poll(editors).toEqual([tofu.id]);
    await own.getByRole('button', { name: 'Actions for Keep Silent hours' }).click();
    await own.getByRole('menuitem', { name: 'Editors' }).click();
    await typeInto(own, own.getByTestId('rollout-person-search'), fiona.name);
    await expect(said(own, `Nobody you can choose matches “${fiona.name}”`)).toBeVisible();
    await expect(said(own, 'You can choose people who share a group with you')).toBeVisible();
  } finally {
    await theirs.close();
  }
});

test('someone takes over one whose enabler has gone, and takes it when its owner has', async ({ page, baseURL }) => {
  test.setTimeout(150_000);
  const seeded = await seedFeature('Rollout enabler gone');
  const { orm } = await seedPeople(seeded);
  const value = await mr.featureValue(seeded.environment.id, key);
  const theirs = await MrApi.connectAs(baseURL!, orm);
  const created = await theirs.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Abu Chicken Kwong', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [
        { at: '2099-01-04T10:00:00Z', value: { set: 'juad' } },
        { at: '2099-01-05T10:00:00Z', value: { set: 'chago' } },
      ] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await theirs.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();
  await theirs.dispose();
  expect((await mr.send('DELETE', `/person/${orm.id}`)).ok()).toBeTruthy();
  const ticked = await mr.send('POST', `/test/scheduled-rollout/${rollout.id}/tick-now`);
  test.skip(ticked.status() === 404, 'the server does not let tests run a point early');
  expect(ticked.ok()).toBeTruthy();

  await openRollouts(page, seeded);
  await page.getByRole('button', { name: 'View Abu Chicken Kwong' }).click();
  await page.getByTestId('rollout-view-takeOver').click();
  await page.getByTestId('rollout-action-ok').click();
  await expect.poll(async () => (await rollouts(seeded))[0].enabler.email).toBe(superuser.email);
  await expect(page.getByTestId('rollout-view-status')).toContainText('Paused');
  await expect(page.getByTestId('rollout-view-takeOver')).toHaveCount(0);

  // its owner has gone too, which the server looks for every so often
  const taken = page.getByTestId('rollout-view-takeOwnership');
  await expect(taken).toBeVisible({ timeout: 90_000 });
  await taken.click();
  await page.getByTestId('rollout-action-ok').click();
  await expect.poll(async () => (await rollouts(seeded))[0].owner.email).toBe(superuser.email);
  await expect(page.getByText('Owner: Superuser')).toBeVisible();
  await expect(taken).toHaveCount(0);
});

test('a draft whose owner has gone can be taken', async ({ page, baseURL }) => {
  const seeded = await seedFeature('Rollout draft left');
  const { orm } = await seedPeople(seeded);
  const value = await mr.featureValue(seeded.environment.id, key);
  const theirs = await MrApi.connectAs(baseURL!, orm);
  const created = await theirs.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Khon Kaen hours', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [{ at: '2099-01-04T10:00:00Z', value: { set: 'juad' } }] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  await theirs.dispose();
  expect((await mr.send('DELETE', `/person/${orm.id}`)).ok()).toBeTruthy();

  await openRollouts(page, seeded);
  await page.getByRole('button', { name: 'View Khon Kaen hours' }).click();
  const taken = page.getByTestId('rollout-view-takeOwnership');
  await taken.click();
  await page.getByTestId('rollout-action-ok').click();
  await expect.poll(async () => (await rollouts(seeded))[0].owner.email).toBe(superuser.email);
  await expect(taken).toHaveCount(0);
});

test('someone who can only see another environment sees none of them', async ({ baseURL }) => {
  const seeded = await seedFeature('Rollout other env');
  const value = await mr.featureValue(seeded.environment.id, key);
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Chago', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [{ at: '2099-01-04T10:00:00Z', value: { set: 'juad' } }] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const other = await mr.send('POST', `/application/${seeded.application.id}/environment`,
    { name: 'isaan', description: 'isaan' });
  expect(other.ok(), await other.text()).toBeTruthy();

  const group = await mr.createGroup(seeded.portfolio.id, `uni-${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, { environments: { [(await other.json()).id]: ['READ'] } });
  const elsewhere = await MrApi.connectAs(baseURL!, await mr.createPerson(`Uni ${uniqueSuffix()}`, [group.id]));
  expect((await elsewhere.send('GET', `/environment/${seeded.environment.id}/scheduled-rollouts`)).status()).toBe(404);
  expect((await elsewhere.send('GET', `/scheduled-rollout/${(await created.json()).id}`)).status()).toBe(404);
  await elsewhere.dispose();
});

test('one being looked at moves on when its next point is applied', async ({ page }) => {
  // it only looks once a minute while nothing is due
  test.setTimeout(120_000);
  const seeded = await seedFeature('Rollout moves on');
  const value = await mr.featureValue(seeded.environment.id, key);
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Kwong hours', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [
        { at: '2099-01-04T10:00:00Z', value: { set: 'juad' } },
        { at: '2099-01-05T10:00:00Z', value: { set: 'chago' } },
      ] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();
  // runs the next point now, where the server lets tests do that (mr.scheduled-rollout.test-tick-now=true)
  const tick = () => mr.send('POST', `/test/scheduled-rollout/${rollout.id}/tick-now`);
  const first = await tick();
  test.skip(first.status() === 404, 'the server does not let tests run a point early');
  expect(first.ok()).toBeTruthy();

  await openRollouts(page, seeded);
  await page.getByRole('button', { name: 'View Kwong hours' }).click();
  const scrubber = page.getByRole('slider');
  await expect(scrubber).toHaveAttribute('aria-valuetext', /^Point 1 of 2.*\(now\)$/);
  // now, and at the point it is at
  await expect(page.getByText('juad', { exact: true })).toHaveCount(2);

  expect((await tick()).ok()).toBeTruthy();
  await expect(scrubber).toHaveAttribute('aria-valuetext', /^Point 2 of 2.*\(now\)$/, { timeout: 75_000 });
  await expect(page.getByText('chago', { exact: true })).toHaveCount(2);
  await expect(page.getByTestId('rollout-view-status')).toContainText('Completed');
});

test("a point sets an inline strategy's percentage, on its own", async ({ page }) => {
  const seeded = await seedFeature('Rollout inline percent');
  await openRollouts(page, seeded);
  await page.getByTestId('rollout-new').click();
  await typeInto(page, page.getByTestId('rollout-name'), 'Fwend share');
  await pickFromMenu(page, page.getByTestId('rollout-add-feature'), key);
  await page.getByTestId('rollout-add-point').click();
  await page.getByTestId('rollout-point-ok').click();

  await page.getByRole('button', { name: /isaan/ }).last().click();
  await typeInto(page, page.getByTestId('rollout-step-percentage'), '35');
  await page.getByTestId('rollout-step-ok').click();
  await expect(page.getByText('35%', { exact: true })).toBeVisible();
  await page.getByTestId(`rollout-unlock-${key}`).click();
  await page.getByTestId('rollout-save').click();
  await expect(page.getByTestId('rollout-status-Fwend share')).toContainText('Draft');
  const [draft] = await rollouts(seeded);
  expect(draft.featureValues[0].targets.map((t: any) => t.steps.map((s: any) => s.percentage.set))).toEqual([[350000]]);
});

test('removing a strategy that one changes is warned of, and can be thought better of', async ({ page }) => {
  const seeded = await seedFeature('Rollout impact');
  const value = await mr.featureValue(seeded.environment.id, key);
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Isaan ramp', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_INLINE', strategyRef: value.rolloutStrategies[0].id,
        steps: [{ at: '2099-01-04T10:00:00Z', percentage: { set: 250000 } }] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();
  await mr.unlockFeatureValue(seeded.environment.id, key);
  const strategies = async () => (await mr.featureValue(seeded.environment.id, key)).rolloutStrategies ?? [];

  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Features', exact: true }).click();
  await selectApplication(page, seeded.application.name);
  await page.getByTestId(`feature-value-${key}-${seeded.environment.name}`).click();
  await page.getByRole('button', { name: 'Delete isaan' }).click();
  const save = page.getByRole('button', { name: 'Save', exact: true });
  await save.click();
  await expect(said(page, `${key}: Strategy isaan`)).toBeVisible();
  await expect(said(page, 'Saving affects 1 scheduled rollout')).toBeVisible();
  await page.getByRole('button', { name: 'Keep editing', exact: true }).click();
  await expect(page.getByTestId('rollout-impact-save')).toHaveCount(0);
  expect(await strategies()).toHaveLength(1);

  await save.click();
  await page.getByTestId('rollout-impact-save').click();
  await expect.poll(async () => (await strategies()).length).toBe(0);
});

test('deleting a shared strategy that one changes is warned of', async ({ page, baseURL }) => {
  const seeded = await seedFeature('Rollout impact shared');
  const strategy = await mr.createApplicationStrategy(seeded.application.id, 'uni', 'thailand');
  await mr.setFeatureValue(seeded.environment.id, key, {
    locked: false, rolloutStrategyInstances: [{ strategyId: strategy.id, value: 'chago' }],
  });
  const value = await mr.featureValue(seeded.environment.id, key);
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Uni hours', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_APP_LINK', strategyRef: strategy.id,
        steps: [{ at: '2099-01-04T10:00:00Z', value: { set: 'juad' } }] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();

  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Application Strategies', exact: true }).click();
  await selectApplication(page, seeded.application.name);
  await page.getByRole('button', { name: 'Delete uni' }).click();
  await expect(said(page, "Delete application strategy 'uni'?")).toBeVisible();
  await expect(said(page, 'This affects 1 scheduled rollout')).toBeVisible();
  await expect(said(page, 'Uni hours')).toBeVisible();
  await page.getByRole('button', { name: 'Cancel', exact: true }).click();
  expect(await mr.applicationStrategies(seeded.application.id)).toHaveLength(1);

  // someone who can't see the environment it is in is only told that there are some
  const other = await mr.createEnvironment(seeded.application.id, 'khon kaen');
  const group = await mr.createGroup(seeded.portfolio.id, `omu-${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, {
    applicationId: seeded.application.id, application: ['APP_STRATEGY_EDIT_AND_DELETE'],
    environments: { [other.id]: ['READ'] },
  });
  const theirs = await page.context().browser()!.newContext({ baseURL, viewport: { width: 1400, height: 900 } });
  try {
    const own = await theirs.newPage();
    await signIn(own, await mr.createPerson(`Ormkorn ${uniqueSuffix()}`, [group.id]));
    await selectPortfolio(own, seeded.portfolio.name);
    await own.getByRole('button', { name: 'Application Strategies', exact: true }).click();
    await selectApplication(own, seeded.application.name);
    await own.getByRole('button', { name: 'Delete uni' }).click();
    await expect(said(own, "This affects scheduled rollouts you can't see")).toBeVisible();
    await expect(said(own, 'Uni hours')).toHaveCount(0);
  } finally {
    await theirs.close();
  }
});

test('deleting a shared strategy that one changes is warned of without seeing any environment', async ({ page, baseURL }) => {
  const seeded = await seedFeature('Rollout impact unseen');
  const uni = await mr.createApplicationStrategy(seeded.application.id, 'uni', 'thailand');
  const chago = await mr.createPortfolioStrategy(seeded.portfolio.id, 'chago', 'brand', ['kwong']);
  await mr.setFeatureValue(seeded.environment.id, key, {
    locked: false,
    rolloutStrategyInstances: [{ strategyId: uni.id, value: 'chago' }],
    portfolioStrategyInstances: [{ strategyId: chago.id, value: 'fiona' }],
  });
  const value = await mr.featureValue(seeded.environment.id, key);
  const steps = [{ at: '2099-01-04T10:00:00Z', value: { set: 'juad' } }];
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Fwend hours', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [
        { type: 'FV_APP_LINK', strategyRef: uni.id, steps }, { type: 'FV_PORTFOLIO_LINK', strategyRef: chago.id, steps },
      ],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();

  const suffix = uniqueSuffix();
  const applicationOnly = await mr.createGroup(seeded.portfolio.id, `omu-${suffix}`);
  await mr.setGroupRoles(seeded.portfolio.id, applicationOnly.id,
    { applicationId: seeded.application.id, application: ['APP_STRATEGY_EDIT_AND_DELETE'] });
  const portfolioOnly = await mr.createGroup(seeded.portfolio.id, `fwend-${suffix}`);
  await mr.setGroupRoles(seeded.portfolio.id, portfolioOnly.id, { portfolio: ['PORTFOLIO_STRATEGY_EDIT_AND_DELETE'] });
  const orm = await mr.createPerson(`Ormkorn ${suffix}`, [applicationOnly.id]);
  const kornaphat = await mr.createPerson(`Kornaphat ${suffix}`, [portfolioOnly.id]);

  // each is told only yes or no, and only of what they can delete
  const ofUni = `/application/${seeded.application.id}/rollout-strategy/${uni.id}/scheduled-rollouts`;
  const ofChago = `/portfolio/${seeded.portfolio.id}/rollout-strategy/${chago.id}/scheduled-rollouts`;
  for (const [person, theirs, others] of [[orm, ofUni, ofChago], [kornaphat, ofChago, ofUni]] as const) {
    const api = await MrApi.connectAs(baseURL!, person);
    expect(await (await api.send('GET', theirs)).json()).toEqual({ affected: true });
    expect((await api.send('GET', others)).status()).toBe(403);
    await api.dispose();
  }

  await signIn(page, kornaphat);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'portfolioStrategies').click();
  await page.getByRole('button', { name: 'Delete chago' }).click();
  await expect(said(page, "This affects scheduled rollouts you can't see")).toBeVisible();
  await expect(said(page, 'Fwend hours')).toHaveCount(0);
  await page.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect.poll(async () => (await mr.portfolioStrategies(seeded.portfolio.id)).length).toBe(0);
});

test('the list shows one starting without asking the server, until it is refreshed', async ({ page }) => {
  const seeded = await seedFeature('Rollout list refresh');
  const value = await mr.featureValue(seeded.environment.id, key);
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Char siu', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [
        { at: '2099-01-04T10:00:00Z', value: { set: 'juad' } },
        { at: '2099-01-05T10:00:00Z', value: { set: 'chago' } },
      ] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();

  // the features table asks for them too, so the page is there before what it is told is changed
  await openRollouts(page, seeded);
  const status = page.getByTestId('rollout-status-Char siu');
  await expect(status).toContainText('Scheduled');
  // the first list says its first point is a few seconds away, rather than having the test wait for a real one
  let lists = 0;
  await page.route('**/scheduled-rollouts*', async (route) => {
    if (route.request().method() !== 'GET') return route.continue();
    const response = await route.fetch();
    const body = await response.json();
    if (lists++ === 0) {
      const soon = new Date(Date.now() + 5000).toISOString();
      for (const r of body.scheduledRollouts) {
        r.points[0] = soon;
        r.nextPointAt = soon;
      }
    }
    await route.fulfill({ response, json: body });
  });
  await page.getByTestId('rollouts-refresh').click();
  await expect.poll(() => lists).toBe(1);
  const before = lists;
  await expect(status).toContainText('Running', { timeout: 40_000 });
  expect(lists).toBe(before);

  await page.getByTestId('rollouts-refresh').click();
  await expect(status).toContainText('Scheduled');
  expect(lists).toBe(before + 1);
});

test('a cancelled one is copied beside itself, and the copy is enabled', async ({ page }) => {
  const seeded = await seedFeature('Rollout copied');
  const value = await mr.featureValue(seeded.environment.id, key);
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Tofu', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [{ at: '2099-01-04T10:00:00Z', value: { set: 'juad' } }] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();
  const cancelled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/cancel`);
  expect(cancelled.ok(), await cancelled.text()).toBeTruthy();

  await openRollouts(page, seeded);
  await page.getByRole('button', { name: 'Copy Tofu' }).click();
  await page.getByTestId('rollout-copy-create').click();
  await expect(page.getByTestId('rollout-view-status')).toContainText('Draft');
  await expect(page.getByText('Copied from Tofu')).toBeVisible();
  await page.getByTestId('rollout-view-enable').click();
  await page.getByTestId('rollout-action-ok').click();
  await expect(page.getByTestId('rollout-view-status')).toContainText('Scheduled');
  await page.getByTestId('rollout-back').click();
  await expect(page.getByTestId('rollout-status-Copy of Tofu')).toContainText('Scheduled');
  await expect(page.getByTestId('rollout-status-Tofu')).toContainText('Cancelled');

  const copy = (await rollouts(seeded)).find((r) => r.name === 'Copy of Tofu');
  expect(copy.status).toBe('SCHEDULED');
  expect(copy.featureValues[0].unlock).toBe(true);
  expect(copy.featureValues[0].targets[0].steps[0].value.set).toBe('juad');
});

test('one is copied to another environment, once its strategies there are chosen', async ({ page }) => {
  const seeded = await seedFeature('Rollout copied elsewhere');
  const thailand = [{ conditional: 'EQUALS', fieldName: 'country', type: 'STRING', values: ['thailand'] }];
  const japan = [{ ...thailand[0], values: ['japan'] }];
  await mr.setFeatureValue(seeded.environment.id, key, {
    locked: false,
    rolloutStrategies: [
      { name: 'isaan', percentage: 50000, value: 'char-siu', attributes: thailand },
      { name: 'uni', percentage: 50000, value: 'char-siu', attributes: thailand },
      { name: 'chago', percentage: 50000, value: 'char-siu', attributes: [] },
    ],
  });
  const khonKaen = await mr.createEnvironment(seeded.application.id, 'khon kaen');
  await mr.setFeatureValue(khonKaen.id, key, {
    locked: false, value: 'tofu', valueString: 'tofu',
    rolloutStrategies: [
      { name: 'isaan', percentage: 50000, value: 'char-siu', attributes: thailand },
      { name: 'uni', percentage: 50000, value: 'char-siu', attributes: japan },
    ],
  });
  const from = await mr.featureValue(seeded.environment.id, key);
  const strategy = (name: string) => from.rolloutStrategies.find((s: any) => s.name === name).id;
  const ramp = [250000, 1000000].map((set, i) => ({ at: `2099-01-0${4 + i}T10:00:00Z`, percentage: { set } }));
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Fiona', featureValues: [{
      featureValueId: from.id,
      targets: [
        ...['isaan', 'uni', 'chago'].map((name) => ({ type: 'FV_INLINE', strategyRef: strategy(name), steps: ramp })),
        { type: 'FV_DEFAULT', steps: [{ at: '2099-01-05T10:00:00Z', value: { set: 'juad' } }] },
      ],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();

  await openRollouts(page, seeded);
  await page.getByRole('button', { name: 'Copy Fiona' }).click();
  // in its own environment there is nothing to ask
  await expect(page.getByTestId('rollout-copy-create')).toBeEnabled();
  await page.getByTestId('rollout-copy-to-khon kaen').click();
  await expect(page.getByText('Match strategies (3 to choose)')).toBeVisible();
  await expect(page.getByTestId('rollout-copy-next')).toBeDisabled();
  await page.getByTestId('rollout-copy-use-same').click();
  await expect(page.getByText('Match strategies (2 to choose)')).toBeVisible();
  await page.getByTestId(`rollout-match-${key}-uni-uni`).click();
  await page.getByTestId(`rollout-match-${key}-chago-leave-out`).click();
  await idle(page);
  await page.getByTestId('rollout-copy-next').click();
  await expect(said(page, '1 change is left out')).toBeVisible();
  await typeInto(page, page.getByTestId('rollout-copy-first'), '2099-02-01 09:00');
  await expect(page.getByRole('columnheader', { name: '2099-02-02 09:00' })).toBeVisible();
  await page.getByTestId('rollout-copy-create').click();

  await expect(page.getByTestId('rollout-view-status')).toContainText('Draft');
  await expect(page.getByText(`Copied from ${seeded.environment.name}`)).toBeVisible();
  const [copy] = (await (await mr.send('GET', `/environment/${khonKaen.id}/scheduled-rollouts`)).json()).scheduledRollouts;
  expect(copy.name).toBe('Fiona');
  expect(copy.points.map((p: string) => new Date(p).getTime())).toEqual(
    [new Date('2099-02-01T09:00:00').getTime(), new Date('2099-02-02T09:00:00').getTime()]);
  expect(copy.featureValues[0].targets.map((t: any) => t.strategyName ?? 'default').sort()).toEqual(['default', 'isaan', 'uni']);

  // back in the list, which is now of the environment it was copied to, its copy is chosen to go the other way
  await page.getByTestId('rollout-back').click();
  await expect(page.getByTestId('rollout-status-Fiona')).toContainText('Draft');
  await page.getByTestId('rollout-copy-from').click();
  await typeInto(page, page.getByTestId('rollout-pick-find'), 'FIO');
  await page.getByTestId('rollout-pick-Fiona').click();
  await page.getByTestId('rollout-pick-ok').click();
  await expect(page.getByTestId(`rollout-match-${key}-isaan-isaan`)).toBeVisible();
});

/** a rollout, and a copy of it in khon kaen */
async function seedCopy(name: string) {
  const seeded = await seedFeature(name);
  const khonKaen = await mr.createEnvironment(seeded.application.id, 'khon kaen');
  await mr.setFeatureValue(khonKaen.id, key, {
    locked: false, value: 'tofu', valueString: 'tofu',
    rolloutStrategies: [
      { name: 'isaan', percentage: 50000, value: 'char-siu', attributes: [] },
      { name: 'uni', percentage: 50000, value: 'char-siu', attributes: [] },
    ],
  });
  await mr.setFeatureValue(seeded.environment.id, key, {
    locked: false,
    rolloutStrategies: [
      { name: 'isaan', percentage: 50000, value: 'char-siu', attributes: [] },
      { name: 'uni', percentage: 50000, value: 'char-siu', attributes: [] },
    ],
  });
  const send = async (method: 'POST' | 'PUT' | 'GET', path: string, body?: any) => {
    const response = await mr.send(method, path, body);
    expect(response.ok(), await response.text()).toBeTruthy();
    return response.json();
  };
  const value = await mr.featureValue(seeded.environment.id, key);
  const strategy = (name: string) => value.rolloutStrategies.find((s: any) => s.name === name).id;
  const ramp = (name: string, steps: Record<string, number>) => ({
    type: 'FV_INLINE', strategyRef: strategy(name),
    steps: Object.entries(steps).map(([day, percent]) => ({ at: `2099-01-${day}T10:00:00Z`, percentage: { set: percent * 10000 } })),
  });
  const covering = (...targets: any[]) => [{ featureValueId: value.id, targets }];
  const original = await send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Always Wonder', featureValues: covering(ramp('isaan', { '04': 25, '06': 60 })),
  });
  const change = async (...targets: any[]) => {
    const now = await send('GET', `/scheduled-rollout/${original.id}`);
    await send('PUT', `/scheduled-rollout/${original.id}`, {
      name: now.name, timeZone: now.timeZone, version: now.version, featureValues: covering(...targets),
    });
  };
  const preview = await send('POST', `/scheduled-rollout/${original.id}/copy/preview`, { environmentId: khonKaen.id });
  const asked = preview.featureValues[0].targets[0];
  const copy = await send('POST', `/scheduled-rollout/${original.id}/copy`, {
    environmentId: khonKaen.id, revision: preview.revision, name: 'Keep Silent', firstPointAt: '2099-02-04T10:00:00Z',
    matches: [{ targetId: asked.targetId, strategyRef: asked.candidates.find((c: any) => c.name === 'isaan').strategyRef }],
  });
  const steps = async () => Object.fromEntries((await send('GET', `/scheduled-rollout/${copy.id}`)).featureValues[0].targets
    .map((t: any) => [t.strategyName, t.steps.map((s: any) => [s.at.substring(0, 10), s.percentage.set / 10000])]));
  return { seeded, copy, send, ramp, change, steps };
}

test('a copy pulls the changes made to its original, skips some, and is unlinked', async ({ page }) => {
  const { seeded, copy, send, ramp, change, steps } = await seedCopy('Rollout pulled');
  await change(ramp('isaan', { '04': 15, '05': 50, '06': 60 }), ramp('uni', { '05': 40 }));

  await openRollouts(page, seeded);
  await choose(page, 'environment-selector', 'khon kaen');
  await expect(said(page, 'Changes to pull')).toBeVisible();
  await page.getByRole('button', { name: 'View Keep Silent' }).click();
  await expect(said(page, `The original in ${seeded.environment.name} has changed`)).toBeVisible();
  await expect(said(page, '1 percentage, 1 new point and 1 new strategy')).toBeVisible();

  await page.getByTestId('rollout-pull-review').click();
  await expect(page.getByTestId('rollout-pull-ok')).toBeDisabled();
  await page.getByTestId(`rollout-match-${key}-uni-uni`).click();
  await expect(said(page, '15%, was 25%')).toBeVisible();
  await expect(said(page, 'New: 40%')).toBeVisible();
  await idle(page);
  await page.getByTestId('rollout-pull-ok').click();
  await expect(page.getByTestId('rollout-view-status')).toContainText('Draft');
  await expect(said(page, 'Up to date')).toBeVisible();

  expect(await steps()).toEqual({
    isaan: [['2099-02-04', 15], ['2099-02-05', 50], ['2099-02-06', 60]], uni: [['2099-02-05', 40]],
  });

  // the next change is skipped
  await change(ramp('isaan', { '04': 5, '05': 50, '06': 60 }), ramp('uni', { '05': 40 }));
  await page.getByTestId('rollout-back').click();
  await expect(said(page, 'Changes to pull')).toBeVisible();
  await page.getByRole('button', { name: 'View Keep Silent' }).click();
  await page.getByTestId('rollout-pull-skip').click();
  await page.getByTestId('rollout-confirm-ok').click();
  await expect(said(page, 'Up to date')).toBeVisible();
  await expect(page.getByTestId('rollout-pull-review')).toHaveCount(0);
  expect((await steps()).isaan[0]).toEqual(['2099-02-04', 15]);

  // the original lists it, until it is unlinked
  await page.getByTestId(`rollout-linked-${seeded.environment.name}-Always Wonder`).click();
  await expect(said(page, '1 copy was made from this one')).toBeVisible();
  await page.getByTestId('rollout-linked-khon kaen-Keep Silent').click();

  await page.getByTestId('rollout-unlink').click();
  await page.getByTestId('rollout-confirm-ok').click();
  await expect.poll(async () => (await send('GET', `/scheduled-rollout/${copy.id}`)).upstream).toBeFalsy();
  await expect(page.getByTestId('rollout-confirm-ok')).toHaveCount(0);
  await expect(page.getByTestId('rollout-view-status')).toBeVisible();
  await expect(said(page, 'Linked rollouts')).toHaveCount(0);
});

test('a copy that is running is paused to pull', async ({ page }) => {
  const { seeded, copy, send, ramp, change, steps } = await seedCopy('Rollout pulled while running');
  await send('POST', `/scheduled-rollout/${copy.id}/enable`, { version: copy.version });
  const ticked = await mr.send('POST', `/test/scheduled-rollout/${copy.id}/tick-now`);
  test.skip(ticked.status() === 404, 'the server does not let tests run a point early');
  expect(ticked.ok()).toBeTruthy();
  await expect.poll(async () => (await send('GET', `/scheduled-rollout/${copy.id}`)).status).toBe('RUNNING');
  await change(ramp('isaan', { '04': 25, '05': 45, '06': 60 }));

  await openRollouts(page, seeded);
  await choose(page, 'environment-selector', 'khon kaen');
  await page.getByRole('button', { name: 'View Keep Silent' }).click();
  await page.getByTestId('rollout-pull-review').click();
  await page.getByTestId('rollout-pull-ok').click();
  await page.getByTestId('rollout-confirm-ok').click();
  await expect(page.getByTestId('rollout-view-status')).toContainText('Paused');
  expect((await steps()).isaan).toEqual([['2099-02-04', 25], ['2099-02-05', 45], ['2099-02-06', 60]]);
});

test('one is stepped back, keeping or overwriting what someone changed since, then to the start and cancelled', async ({ page }) => {
  const seeded = await seedFeature();
  const value = await mr.featureValue(seeded.environment.id, key);
  const at = ['2099-01-04T10:00:00Z', '2099-01-05T10:00:00Z', '2099-01-06T10:00:00Z'];
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Khon Kaen', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [
        { type: 'FV_DEFAULT', steps: [{ at: at[0], value: { set: 'juad' } }, { at: at[1], value: { set: 'chago' } }] },
        { type: 'FV_INLINE', strategyRef: value.rolloutStrategies[0].id,
          steps: [250000, 500000, 750000].map((set, i) => ({ at: at[i], percentage: { set } })) },
      ],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();
  const tick = () => mr.send('POST', `/test/scheduled-rollout/${rollout.id}/tick-now`);
  const first = await tick();
  test.skip(first.status() === 404, 'the server does not let tests run a point early');
  expect(first.ok()).toBeTruthy();
  expect((await tick()).ok()).toBeTruthy();
  await mr.setFeatureValue(seeded.environment.id, key, { value: 'tofu', valueString: 'tofu' });

  const served = async () => {
    const now = await mr.featureValue(seeded.environment.id, key);
    return [now.valueString ?? now.value, now.rolloutStrategies[0].percentage, now.locked];
  };
  expect(await served()).toEqual(['tofu', 500000, false]);

  await openRollouts(page, seeded);
  const actions = page.getByRole('button', { name: 'Actions for Khon Kaen' });
  const to = page.getByRole('slider');
  await actions.click();
  await page.getByRole('menuitem', { name: 'Pause and step back' }).click();
  await page.getByTestId('rollout-action-ok').click();
  await expect(page.getByTestId('rollout-step-back-ok')).toBeDisabled();

  await expect(page.getByText('Paused for stepping back')).toBeVisible();

  // from where it is now, at the second point
  await expect(to).toHaveAttribute('aria-valuetext', /^Step back to Point 2 of 3/);
  await press(page, to, 'ArrowLeft');
  await expect(to).toHaveAttribute('aria-valuetext', /^Step back to Point 1 of 3/);
  await expect(page.getByText('Goes back to 25%')).toBeVisible();
  await expect(page.getByText(/after this rollout set chago/)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Step back to Point 1 · 1 change' })).toBeVisible();
  await page.getByText('Overwrite with juad').click();
  await expect(page.getByRole('button', { name: 'Step back to Point 1 · 2 changes' })).toBeVisible();
  await page.getByText('Keep tofu').click();
  await page.getByRole('button', { name: 'Step back to Point 1 · 1 change' }).click();
  // it is then being looked at, where it says that someone's change was kept
  const status = page.getByTestId('rollout-view-status');
  await expect(status).toContainText('Paused');
  await expect(to).toHaveAttribute('aria-valuetext', /^Point 1 of 3.*\(now\)$/);
  await expect(page.getByText(/Default value has been changed since this rollout set it to juad/)).toBeVisible();
  expect(await served()).toEqual(['tofu', 250000, false]);

  await press(page, to, 'ArrowLeft');
  await page.getByTestId('rollout-view-step-back').click();
  await expect(to).toHaveAttribute('aria-valuetext', 'Step back to Before it started');
  await expect(page.getByText('Goes back to Locked')).toBeVisible();
  await page.getByTestId('rollout-step-back-cancel').click();
  await page.getByTestId('rollout-step-back-ok').click();
  await expect(status).toContainText('Cancelled');
  expect(await served()).toEqual(['tofu', 50000, true]);
});

test('its history says what ran, and what was undone', async ({ page }) => {
  const seeded = await seedFeature('Rollout history');
  const value = await mr.featureValue(seeded.environment.id, key);
  const at = ['2099-01-04T10:00:00Z', '2099-01-05T10:00:00Z', '2099-01-06T10:00:00Z'];
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Kwong history', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: ['juad', 'chago', 'char-siu'].map((set, i) => ({ at: at[i], value: { set } })) }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();
  const tick = () => mr.send('POST', `/test/scheduled-rollout/${rollout.id}/tick-now`);
  const first = await tick();
  test.skip(first.status() === 404, 'the server does not let tests run a point early');
  expect(first.ok()).toBeTruthy();
  // someone locks it, so the second point can't change it
  await mr.setFeatureValue(seeded.environment.id, key, { locked: true });
  expect((await tick()).ok()).toBeTruthy();

  await openRollouts(page, seeded);
  await page.getByRole('button', { name: 'View Kwong history' }).click();
  await page.getByTestId('rollout-history-toggle').click();
  await expect(page.getByText(`${key} · Default value · Changed`)).toBeVisible();
  await expect(page.getByText(new RegExp(`${key} · Default value · .*locked`))).toBeVisible();

  // it is read again once a step back has run
  await page.getByTestId('rollout-view-pause').click();
  await page.getByTestId('rollout-action-ok').click();
  await expect(page.getByTestId('rollout-view-status')).toContainText('Paused');
  await mr.setFeatureValue(seeded.environment.id, key, { locked: false });
  await page.getByRole('button', { name: 'Actions for Kwong history' }).click();
  await page.getByRole('menuitem', { name: 'Step back' }).click();
  const to = page.getByRole('slider');
  await expect(to).toHaveAttribute('aria-valuetext', /^Step back to Point 2 of 3/);
  await press(page, to, 'ArrowLeft');
  await press(page, to, 'ArrowLeft');
  await expect(to).toHaveAttribute('aria-valuetext', 'Step back to Before it started');
  await page.getByTestId('rollout-step-back-ok').click();
  await expect(page.getByTestId('rollout-view-status')).toContainText('Paused');
  await page.getByTestId('rollout-history-toggle').click();
  await expect(page.getByText('Step back to before it started')).toBeVisible();
  await expect(page.getByText(/^Finished .* · Undone /).first()).toBeVisible();
});

/**
 * A scheduled rollout that has started, in the second environment of the second application of its portfolio, and the
 * notice that tells its owner so.
 */
async function startedInSecondEnvironment() {
  const seeded = await seedFeature();
  const application = await (await mr.send('POST', `/portfolio/${seeded.portfolio.id}/application`,
    { name: `Keep Silent ${uniqueSuffix()}`, description: 'keep silent' })).json();
  const environment = await mr.createEnvironment(application.id, 'khon kaen');
  await mr.createFeature(application.id, key, 'STRING');
  const value = await mr.featureValue(environment.id, key);
  const name = `Omu started ${uniqueSuffix()}`;
  const created = await mr.send('POST', `/environment/${environment.id}/scheduled-rollouts`, {
    name, featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [
        { at: '2099-01-04T10:00:00Z', value: { set: 'juad' } },
        { at: '2099-01-05T10:00:00Z', value: { set: 'chago' } },
      ] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();
  const first = await mr.send('POST', `/test/scheduled-rollout/${rollout.id}/tick-now`);
  test.skip(first.status() === 404, 'the server does not let tests run a point early');
  expect(first.ok()).toBeTruthy();

  // the notice is written once the point has been applied
  const started = async () => ((await (await mr.send('GET', '/notifications')).json()) as any[])
    .find((n) => n.subjectId === rollout.id && n.code === 'scheduled-rollout.started');
  await expect.poll(started, { timeout: 30_000 }).toBeTruthy();
  return { seeded, application, environment, name, notice: await started() };
}

async function viewNotice(page: Page, { notice, name, environment }: Awaited<ReturnType<typeof startedInSecondEnvironment>>) {
  await page.getByTestId('notifications-bell').click();
  await expect(page.getByTestId(`notification-${notice.id}`))
    .toContainText(`Scheduled rollout "${name}" in ${environment.name} has started.`);
  await page.getByTestId(`notification-view-${notice.id}`).click();
  await expect(page.getByTestId(`notification-view-${notice.id}`)).toHaveCount(0);
  await idle(page);
}

test('its owner is told it started, and View opens it on its portfolio, application and environment', async ({ page }) => {
  const started = await startedInSecondEnvironment();
  const elsewhere = await seedFeature();

  // looking at another portfolio, as a reader may be
  await signIn(page);
  await selectPortfolio(page, elsewhere.portfolio.name);
  await viewNotice(page, started);
  await expect(page.getByTestId('current-application-selector'))
    .toHaveAccessibleName(new RegExp(`${escapeRegExp(started.application.name)}$`));
  await expect(page.getByTestId('environment-selector')).toContainText(started.environment.name);
  await expect(page.getByTestId(`rollout-status-${started.name}`)).toContainText('Running');
});

test('View opens it when the page is already open on another environment of its application', async ({ page }) => {
  const started = await startedInSecondEnvironment();
  await openRollouts(page, { ...started.seeded, application: started.application });
  await choose(page, 'environment-selector', 'production');
  await expect(page.getByTestId(`rollout-status-${started.name}`)).toHaveCount(0);

  await viewNotice(page, started);
  await expect(page.getByTestId('environment-selector')).toContainText(started.environment.name);
  await expect(page.getByTestId(`rollout-status-${started.name}`)).toContainText('Running');
});

/** A feature with a scheduled rollout whose points are far off, looked at in the features table. */
async function bannerSeeded(page: Page, label: string) {
  const seeded = await seedFeature(label);
  const value = await mr.featureValue(seeded.environment.id, key);
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
    name: 'Always Wonder hours', featureValues: [{
      featureValueId: value.id, unlock: true,
      targets: [{ type: 'FV_DEFAULT', steps: [
        { at: '2099-01-04T10:00:00Z', value: { set: 'juad' } },
        { at: '2099-01-05T10:00:00Z', value: { set: 'chago' } },
      ] }],
    }],
  });
  expect(created.ok(), await created.text()).toBeTruthy();
  const rollout = await created.json();
  const enabled = await mr.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(enabled.ok(), await enabled.text()).toBeTruthy();

  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Features', exact: true }).click();
  await selectApplication(page, seeded.application.name);
  return { seeded, rollout };
}

test("the features table and the feature's page say it is changing the value", async ({ page }) => {
  const { seeded } = await bannerSeeded(page, 'Rollout banner');
  await expect(page.getByTestId('feature-rollout-badge')).toContainText('Changes 2099');

  await page.getByTestId(`feature-value-${key}-${seeded.environment.name}`).click();
  await expect(page.getByTestId('feature-rollout-banner')).toBeVisible();
  await expect(page.getByTestId('feature-rollout-status')).toContainText('Scheduled');
  await expect(page.getByTestId('feature-rollout-next')).toContainText('juad');

  await page.getByTestId('feature-rollout-open').click();
  await expect(page.getByTestId('rollout-view-status')).toBeVisible();
  await expect(page.getByText('Always Wonder hours').first()).toBeVisible();
});

test("the feature's page keeps up as its points run, and pauses it", async ({ page }) => {
  test.setTimeout(150_000);
  const { seeded, rollout } = await bannerSeeded(page, 'Rollout banner runs');
  await page.getByTestId(`feature-value-${key}-${seeded.environment.name}`).click();
  await expect(page.getByTestId('feature-rollout-next')).toContainText('juad');

  // runs the next point now, where the server lets tests do that (mr.scheduled-rollout.test-tick-now=true)
  const ticked = await mr.send('POST', `/test/scheduled-rollout/${rollout.id}/tick-now`);
  test.skip(ticked.status() === 404, 'the server does not let tests run a point early');
  expect(ticked.ok()).toBeTruthy();
  await expect(page.getByTestId('feature-rollout-next')).toContainText('chago', { timeout: 75_000 });
  // the default value, which is after the strategies
  const field = page.getByTestId('feature-value-string').last();
  await field.click();
  await expect(field.locator('input')).toHaveValue('juad');

  await page.getByTestId('feature-rollout-pause').click();
  await page.getByTestId('rollout-action-ok').click();
  await expect(page.getByTestId('feature-rollout-status')).toContainText('Paused');
  expect((await rollouts(seeded))[0].status).toBe('PAUSED');
});
