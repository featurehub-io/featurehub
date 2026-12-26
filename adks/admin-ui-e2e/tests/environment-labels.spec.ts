import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, menuOption, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * Environment labels: a portfolio admin (here the superuser) lists, creates, edits and deletes a portfolio's labels on
 * Portfolio Settings, Environment Labels, and picks an environment's labels in the create and edit environment
 * dialogs, which no longer have a production checkbox. Each test has a portfolio of its own, whose application comes
 * with a "production" environment that has the portfolio's built-in production label.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

async function openLabels(page: Page, seeded: Seeded) {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'environmentLabels').click();
  await idle(page);
}

async function openEnvironments(page: Page, seeded: Seeded) {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await page.getByRole('button', { name: 'Environments', exact: true }).click();
  await choose(page, 'application-selector', seeded.application.name);
  await idle(page);
}

test('a label is created, and says how new features start', async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Label created');
  await openLabels(page, seeded);

  // the portfolio's production label, which its production environment has
  await expect(page.getByText(`production (${seeded.application.name})`)).toBeVisible();

  await page.getByTestId('environment-label-create').click();
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Create environment label' });
  await typeInto(page, dialog.getByRole('textbox', { name: 'Label name' }), 'isaan');
  await typeInto(page, dialog.getByRole('textbox', { name: 'Description (optional)' }), 'kohn kaen');
  await choose(page, 'environment-label-lock-default', 'Locked');
  await choose(page, 'environment-label-retire-default', 'Retired');
  await choose(page, 'environment-label-mcp-writes', 'Each change must be confirmed');
  await page.getByTestId('environment-label-save').click();

  await expect(page.getByText('New features start locked, retired').first()).toBeVisible();
  await expect.poll(() => mr.environmentLabel(seeded.portfolio.id, 'isaan')).toMatchObject({
    description: 'kohn kaen', lockDefault: true, retireDefault: true, shownAsProduction: false, mcpWrites: 'CONFIRM',
  });
});

test('a label is changed to mark production environments, then deleted', async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Label changed');
  const label = await mr.createEnvironmentLabel(seeded.portfolio.id, { name: 'tofu', lockDefault: false });
  await mr.setEnvironmentLabels(seeded.application.id, seeded.environment.id,
    [...(await mr.environmentLabels(seeded.portfolio.id)).map(l => l.id)]);
  await openLabels(page, seeded);

  await page.getByTestId('environment-label-edit-tofu').click();
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Edit environment label' });
  await expect(dialog.getByRole('textbox', { name: 'Label name' })).toHaveValue('tofu');
  await typeInto(page, dialog.getByRole('textbox', { name: 'Label name' }), 'char-siu');
  await page.getByTestId('environment-label-shown-as-production').click();
  await page.getByTestId('environment-label-save').click();

  await expect(page.getByTestId('environment-label-edit-char-siu')).toBeVisible();
  await expect.poll(() => mr.environmentLabel(seeded.portfolio.id, 'char-siu')).toMatchObject({
    id: label.id, lockDefault: false, shownAsProduction: true,
  });

  await page.getByTestId('environment-label-delete-char-siu').click();
  const confirm = page.getByRole('alertdialog');
  await expect(confirm).toContainText("environment label 'char-siu'");
  await expect(confirm).toContainText('It is taken off the environment that has it');
  await confirm.getByRole('button', { name: 'Delete', exact: true }).click();

  await expect(page.getByTestId('environment-label-edit-char-siu')).toHaveCount(0);
  await expect.poll(() => mr.environmentLabel(seeded.portfolio.id, 'char-siu')).toBeUndefined();
  await expect.poll(() => mr.environmentLabelNames(seeded.application.id, seeded.environment.name))
    .toEqual(['production']);
});

test("the portfolio's production label can't be deleted or stop marking production environments", async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Production label kept');
  await mr.createEnvironmentLabel(seeded.portfolio.id, { name: 'uni' });
  await openLabels(page, seeded);

  await expect(page.getByTestId('environment-label-delete-uni')).toBeVisible();
  await expect(page.getByTestId('environment-label-delete-production')).toHaveCount(0);

  await page.getByTestId('environment-label-edit-production').click();
  const production = page.getByTestId('environment-label-shown-as-production');
  await expect(production).toBeChecked();
  await expect(production).toBeDisabled();
});

test('a new environment is created with the labels picked', async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('New env labels');
  await mr.createEnvironmentLabel(seeded.portfolio.id, { name: 'uni', retireDefault: true });
  await openEnvironments(page, seeded);

  await page.getByRole('button', { name: 'Create new environment' }).click();
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Create new environment' });
  await expect(dialog).not.toContainText('Mark as production environment');
  await typeInto(page, dialog.getByRole('textbox', { name: 'Environment name' }), 'kwong');
  await page.getByTestId('environment-label-choice-uni').click();
  await expect(page.getByTestId('environment-label-choice-uni')).toBeChecked();
  await expect(page.getByTestId('environment-label-choice-production')).not.toBeChecked();
  await dialog.getByRole('button', { name: 'Create', exact: true }).click();

  await expect(page.getByRole('button', { name: 'Edit kwong' })).toBeVisible();
  await expect.poll(() => mr.environmentLabelNames(seeded.application.id, 'kwong')).toEqual(['uni']);
  // the environment's row is a group named by its labels and what they mean
  await expect(page.getByRole('group', { name: 'uni New features start locked if they are flags, otherwise unlocked, retired', exact: true })
    .filter({ has: page.getByRole('button', { name: 'Edit kwong' }) })).toBeVisible();
});

test("an environment's labels are changed, and whether it is a production one follows them", async ({ page }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Env labels changed');
  await mr.createEnvironmentLabel(seeded.portfolio.id, { name: "fwend" });
  await openEnvironments(page, seeded);

  // the seeded environment has the built-in production label
  await expect(page.getByRole('group', { name: /^Production environment/ })).toBeVisible();

  await page.getByRole('button', { name: 'Edit production' }).click();
  await expect(page.getByTestId('environment-label-choice-production')).toBeChecked();
  await page.getByTestId('environment-label-choice-production').click();
  await page.getByRole('alertdialog').getByRole('button', { name: 'Update' }).click();

  await expect.poll(() => mr.environmentLabelNames(seeded.application.id, 'production')).toEqual([]);
  await expect(page.getByRole('group', { name: /^Production environment/ })).toHaveCount(0);

  // no longer a production one, so deleting it has no production warning
  await page.getByRole('button', { name: 'Delete production' }).click();
  await expect(page.getByRole('alertdialog')).toContainText("delete the environment 'production'");
});

test('someone who is not a portfolio admin is refused changing labels by the server', async ({ baseURL }) => {
  const seeded = await mr.seedApplicationWithServiceAccount('Labels refused');
  const group = await mr.createGroup(seeded.portfolio.id, `Omu and Co readers ${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, { environments: { [seeded.environment.id]: ['READ'] } });
  const person = await mr.createPerson(`Ling reader ${uniqueSuffix()}`, [group.id]);
  const asPerson = await MrApi.connectAs(baseURL!, person);
  try {
    const response = await asPerson.send('POST', `/portfolio/${seeded.portfolio.id}/environment-label`,
      { name: 'juad' });
    expect(response.status()).toBe(403);
    expect(await mr.environmentLabel(seeded.portfolio.id, 'juad')).toBeUndefined();
  } finally {
    await asPerson.dispose();
  }
});
