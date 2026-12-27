import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { chooseIn, idle, menuOption, pickFromMenu, scrollTo, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * Environment policies: a portfolio admin (here the superuser) lists, creates, edits and deletes a portfolio's policies
 * on Portfolio, Environment policies, and gives one to an environment that has none. Each test has a portfolio of its
 * own, which starts with the policies dev, test and production, and whose application comes with a "production"
 * environment that has the last. Picking an environment's policy on the Environments page is in environments.spec.ts.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

async function openPolicies(page: Page, seeded: Seeded) {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'environmentPolicies').click();
  await expect(page.getByTestId('environment-policy-edit-production')).toBeVisible();
  await idle(page);
}

async function press(page: Page, testId: string) {
  await scrollTo(page, page.getByTestId(testId));
  await page.getByTestId(testId).click();
}

test('a policy is created, and says how new features start', async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Policy created');
  await openPolicies(page, seeded);

  await page.getByTestId('environment-policy-create').click();
  await typeInto(page, page.getByRole('textbox', { name: 'Policy name' }), 'isaan');
  await press(page, 'environment-policy-colour-PINK');
  await press(page, 'environment-policy-locked-true');
  await press(page, 'environment-policy-retired-true');
  await press(page, 'environment-policy-ai-false');
  await press(page, 'environment-policy-save');

  await expect(page.getByTestId('environment-policy-edit-isaan')).toBeVisible();
  await expect.poll(() => mr.environmentPolicy(seeded.portfolio.id, 'isaan')).toMatchObject({
    colour: 'PINK', lockDefault: true, retireDefault: true, aiChanges: false, deleteWarning: true,
    legacyProduction: false, originalProduction: false,
  });
});

test('a policy is changed, then deleted and its environment moved to another', async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Policy changed');
  const policy = await mr.createEnvironmentPolicy(seeded.portfolio.id, { name: 'tofu' });
  await mr.setEnvironmentPolicy(seeded.application.id, seeded.environment.id, policy.id);
  await openPolicies(page, seeded);

  await page.getByTestId('environment-policy-edit-tofu').click();
  await typeInto(page, page.getByRole('textbox', { name: 'Policy name' }), 'char-siu');
  await press(page, 'environment-policy-legacy-production');
  await press(page, 'environment-policy-save');

  await expect(page.getByTestId('environment-policy-edit-char-siu')).toBeVisible();
  await expect.poll(() => mr.environmentPolicy(seeded.portfolio.id, 'char-siu'))
    .toMatchObject({ id: policy.id, legacyProduction: true });

  await page.getByTestId('environment-policy-edit-char-siu').click();
  await press(page, 'environment-policy-delete');
  await scrollTo(page, page.getByTestId('confirm-delete'));
  await expect(page.getByText('Move its 1 environment to')).toBeVisible();
  await chooseIn(page, page.getByTestId('environment-policy-replacement'), 'test');
  await press(page, 'confirm-delete');

  await expect(page.getByTestId('environment-policy-edit-char-siu')).toHaveCount(0);
  await expect.poll(() => mr.environmentPolicy(seeded.portfolio.id, 'char-siu')).toBeUndefined();
  await expect.poll(() => mr.environmentPolicyName(seeded.application.id, seeded.environment.name)).toBe('test');
});

test("the portfolio's original production policy can be renamed, but not deleted", async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Production policy kept');
  await openPolicies(page, seeded);

  await page.getByTestId('environment-policy-edit-production').click();
  await typeInto(page, page.getByRole('textbox', { name: 'Policy name' }), 'live');
  await scrollTo(page, page.getByTestId('environment-policy-save'));
  await expect(page.getByTestId('environment-policy-delete')).toHaveCount(0);
  await page.getByTestId('environment-policy-save').click();

  await expect(page.getByTestId('environment-policy-edit-live')).toBeVisible();
  await expect.poll(() => mr.environmentPolicyName(seeded.application.id, seeded.environment.name)).toBe('live');

  // another can be deleted
  await page.getByTestId('environment-policy-edit-dev').click();
  await scrollTo(page, page.getByTestId('environment-policy-delete'));
});

test('an environment with no policy is given one', async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Policy assigned');
  await mr.createEnvironment(seeded.application.id, 'kwong');
  await openPolicies(page, seeded);

  const picker = page.getByTestId(`environment-policy-assign-${seeded.application.name}-kwong`);
  await scrollTo(page, picker);
  await pickFromMenu(page, picker, 'dev');

  await expect(picker).toHaveCount(0);
  await expect.poll(() => mr.environmentPolicyName(seeded.application.id, 'kwong')).toBe('dev');
});

test('someone who is not a portfolio admin is refused changing policies by the server', async ({ baseURL }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Policies refused');
  const group = await mr.createGroup(seeded.portfolio.id, `Omu and Co readers ${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, { environments: { [seeded.environment.id]: ['READ'] } });
  const person = await mr.createPerson(`Ling reader ${uniqueSuffix()}`, [group.id]);
  const asPerson = await MrApi.connectAs(baseURL!, person);
  try {
    const response = await asPerson.send('POST', `/portfolio/${seeded.portfolio.id}/environment-policy`,
      { name: 'juad' });
    expect(response.status()).toBe(403);
    expect(await mr.environmentPolicy(seeded.portfolio.id, 'juad')).toBeUndefined();
  } finally {
    await asPerson.dispose();
  }
});
