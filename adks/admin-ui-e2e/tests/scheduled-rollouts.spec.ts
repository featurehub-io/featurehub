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

  const asReader = await MrApi.connectAs(baseURL!, reader);
  const refused = await asReader.send('POST', `/scheduled-rollout/${rollout.id}/enable`, { version: rollout.version });
  expect(refused.status()).toBe(403);
  await asReader.dispose();
});
