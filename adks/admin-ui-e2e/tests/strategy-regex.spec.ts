import { expect, Page, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { idle, menuOption, pickFromMenu, said, signIn, typeInto } from './support/admin';

/**
 * A regular expression that could take too long to check (catastrophic backtracking) is refused when a strategy is
 * saved, and the strategy editor says why; an ordinary one is saved. Seeded through the MR API; the strategies are
 * made in the portfolio strategy editor.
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

/** A new person in a new group of the seeded portfolio who may create and edit portfolio strategies. */
async function strategist(): Promise<Person> {
  const group = await mr.createGroup(seeded.portfolio.id, `Omu and Co strategists ${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, { portfolio: ['PORTFOLIO_STRATEGY_EDIT'] });
  return mr.createPerson(`Kornaphat ${uniqueSuffix()}`, [group.id]);
}

/** Starts a portfolio strategy called [name] with a rule for a custom string attribute, email, and the regex condition. */
async function startRegexRule(page: Page, name: string) {
  await menuOption(page, 'portfolioStrategies').click();
  await page.getByRole('button', { name: 'Create new strategy' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Split strategy name' }), name);
  await page.getByRole('button', { name: '+ CUSTOM' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Custom key' }), 'email');
  await pickFromMenu(page, page.getByRole('button', { name: 'Select value type' }), 'string');
  await pickFromMenu(page, page.getByRole('button', { name: 'Select condition' }), 'regex');
}

async function addPattern(page: Page, pattern: string) {
  await typeInto(page, page.getByRole('textbox', { name: 'Custom value(s)' }), pattern);
  // the rule's own Add button comes before the one that saves the strategy
  await page.getByRole('button', { name: 'Add', exact: true }).first().click();
  await expect(page.getByRole('checkbox', { name: pattern, exact: true })).toBeVisible();
}

/** Makes a portfolio strategy called [name] whose rule is: the custom string attribute email matches [pattern]. */
async function strategyMatchingEmail(page: Page, name: string, pattern: string) {
  await startRegexRule(page, name);
  await addPattern(page, pattern);
  await page.getByRole('button', { name: 'Add', exact: true }).last().click();
}

async function savedStrategy(name: string) {
  return (await mr.portfolioStrategies(seeded.portfolio.id)).find(s => s.strategy.name === name);
}

test('a regular expression that could take too long to check is refused, and the editor says why', async ({ page }) => {
  const name = `Slow match ${uniqueSuffix()}`;
  await signIn(page, await strategist());
  await idle(page);

  await strategyMatchingEmail(page, name, '(a+)+$');
  await expect(page.getByText(/This regular expression isn't valid JavaScript, which is how FeatureHub reads it .*or could take too long to check/)).toBeVisible();
  await idle(page);
  expect(await savedStrategy(name), 'nothing is saved').toBeUndefined();
});

test('an ordinary regular expression is saved', async ({ page }) => {
  const name = `Staff match ${uniqueSuffix()}`;
  const pattern = '^(ling|orm)@omuandco\\.example$';
  await signIn(page, await strategist());
  await idle(page);

  await strategyMatchingEmail(page, name, pattern);
  await expect(page.getByRole('row', { name: new RegExp(`^${name} `) })).toBeVisible();
  const saved = await savedStrategy(name);
  expect(saved, 'the strategy was saved').toBeDefined();
  expect(saved!.strategy.attributes).toEqual([expect.objectContaining({
    fieldName: 'email', conditional: 'REGEX', type: 'STRING', values: [pattern],
  })]);
});

test('patterns with commas are added one at a time, and are unchanged when the rule is opened again', async ({ page }) => {
  const name = `Pastry match ${uniqueSuffix()}`;
  const patterns = ['^kwong[,;]pastry$', '^[a-z]{2,5}, orm$'];
  await signIn(page, await strategist());
  await idle(page);

  await startRegexRule(page, name);
  for (const pattern of patterns) {
    await addPattern(page, pattern);
  }
  await expect(said(page, 'Add patterns one at a time')).toBeVisible();
  await page.getByRole('button', { name: 'Add', exact: true }).last().click();
  const row = page.getByRole('row', { name: new RegExp(`^${name} `) });
  await expect(row).toBeVisible();
  expect((await savedStrategy(name))!.strategy.attributes[0].values).toEqual(patterns);

  await page.getByRole('button', { name: `Edit ${name}` }).click();
  await expect(page.getByRole('textbox', { name: 'Split strategy name' })).toHaveValue(name);
  for (const pattern of patterns) {
    await expect(page.getByRole('checkbox', { name: pattern, exact: true })).toBeVisible();
  }
  await expect(page.getByRole('checkbox')).toHaveCount(patterns.length);
});
