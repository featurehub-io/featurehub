import { expect, Page, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, pickFromMenu, selectPortfolio, signIn, typeInto } from './support/admin';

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
async function seedFeature(): Promise<Seeded> {
  const seeded = await mr.seedApplicationWithServiceAccount();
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
  await choose(page, 'application-selector', seeded.application.name);
  await idle(page);
}

async function rollouts(seeded: Seeded): Promise<any[]> {
  const response = await mr.send('GET', `/environment/${seeded.environment.id}/scheduled-rollouts`);
  expect(response.ok()).toBeTruthy();
  return (await response.json()).scheduledRollouts;
}

test('a ramp is drafted, scrubbed through, saved and enabled', async ({ page }) => {
  const seeded = await seedFeature();
  await openRollouts(page, seeded);

  await page.getByTestId('rollout-new').click();
  await typeInto(page, page.getByTestId('rollout-name'), 'Always Wonder ramp');
  await pickFromMenu(page, page.getByTestId('rollout-add-feature'), key);

  await page.getByTestId('rollout-fill-ramp').click();
  await typeInto(page, page.getByTestId('rollout-ramp-from'), '25');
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
});

test('someone who can only read sees them, and can not change them', async ({ page, baseURL }) => {
  const seeded = await seedFeature();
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
  await expect(page.getByRole('slider')).toHaveAttribute('aria-valuetext', 'Now');
  await page.getByRole('button', { name: 'Next point' }).click();
  await expect(page.getByRole('slider')).toHaveAttribute('aria-valuetext', /^Point 1 of 1/);
  await expect(page.getByTestId('rollout-save')).toHaveCount(0);
  await page.getByTestId('rollout-back').click();
  await expect(page.getByTestId('rollout-status-Keep Silent')).toBeVisible();

  const asReader = await MrApi.connectAs(baseURL!, reader);
  const refused = await asReader.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(refused.status()).toBe(403);
  await asReader.dispose();
});

test('someone who can only see another environment sees none of them', async ({ baseURL }) => {
  const seeded = await seedFeature();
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
  const seeded = await seedFeature();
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
  await expect(page.getByText('juad', { exact: true })).toBeVisible();

  expect((await tick()).ok()).toBeTruthy();
  await expect(scrubber).toHaveAttribute('aria-valuetext', /^Point 2 of 2.*\(now\)$/, { timeout: 45_000 });
  await expect(page.getByText('chago', { exact: true })).toBeVisible();
  await expect(page.getByTestId('rollout-view-status')).toContainText('Completed');
});

test("a point sets an inline strategy's percentage, on its own", async ({ page }) => {
  const seeded = await seedFeature();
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

test('the list shows one starting without asking the server, until it is refreshed', async ({ page }) => {
  const seeded = await seedFeature();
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
  await openRollouts(page, seeded);
  const status = page.getByTestId('rollout-status-Char siu');
  await expect(status).toContainText('Scheduled');
  const before = lists;
  await expect(status).toContainText('Running', { timeout: 40_000 });
  expect(lists).toBe(before);

  await page.getByTestId('rollouts-refresh').click();
  await expect(status).toContainText('Scheduled');
  expect(lists).toBe(before + 1);
});

test('a cancelled one is copied, and the copy is saved and enabled in one go', async ({ page }) => {
  const seeded = await seedFeature();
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
  await page.getByTestId('rollout-save-enable').click();
  await expect(page.getByTestId('rollout-status-Copy of Tofu')).toContainText('Scheduled');
  await expect(page.getByTestId('rollout-status-Tofu')).toContainText('Cancelled');

  const copy = (await rollouts(seeded)).find((r) => r.name === 'Copy of Tofu');
  expect(copy.status).toBe('SCHEDULED');
  expect(copy.featureValues[0].unlock).toBe(true);
  expect(copy.featureValues[0].targets[0].steps[0].value.set).toBe('juad');
});

test("its owner is told it started, and View opens it on its portfolio, application and environment", async ({ page }) => {
  const seeded = await seedFeature();
  const elsewhere = await seedFeature();
  const value = await mr.featureValue(seeded.environment.id, key);
  const name = `Omu started ${uniqueSuffix()}`;
  const created = await mr.send('POST', `/environment/${seeded.environment.id}/scheduled-rollouts`, {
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
  const notice = await started();

  // looking at another portfolio, as a reader may be
  await signIn(page);
  await selectPortfolio(page, elsewhere.portfolio.name);
  await page.getByTestId('notifications-bell').click();
  await expect(page.getByTestId(`notification-${notice.id}`))
    .toContainText(`Scheduled rollout "${name}" in ${seeded.environment.name} has started.`);
  await page.getByTestId(`notification-view-${notice.id}`).click();
  await idle(page);
  await expect(page.getByTestId(`rollout-status-${name}`)).toContainText('Running');
});
