import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, superuser, uniqueSuffix } from './support/mr';
import {
  idle, menuOption, openFeatures, pickFromMenu, saveValueAndClose, selectApplication, selectPortfolio, signIn, typeInto,
} from './support/admin';
import { usingToken } from './support/token';

/**
 * People who can change feature values make a shared strategy and use it in two feature values: an application
 * strategy (country is Thailand), and, for someone who may also create and edit portfolio strategies, a portfolio
 * strategy (custom brand is "Always Wonder" or "Keep Silent"). Everything else is seeded through the MR API.
 *
 * With FEATUREHUB_TOKEN, where people cannot be registered with a password, each test is done by the person the token
 * belongs to instead, who can do all of it: so the strategies are still made, used, renamed and deleted, but the
 * roles are not what is tested.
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

/** Two new flags in the seeded application, unlocked in the seeded environment so their values can be changed. */
async function twoUnlockedFlags(prefix: string): Promise<string[]> {
  const keys = [`${prefix}_one_${uniqueSuffix()}`, `${prefix}_two_${uniqueSuffix()}`];
  for (const key of keys) {
    await mr.createFeature(seeded.application.id, key);
    await mr.unlockFeatureValue(seeded.environment.id, key);
  }
  return keys;
}

/**
 * With FEATUREHUB_TOKEN, picks the seeded portfolio, as the token's person is in others too. A person registered here is
 * only in the seeded portfolio, which the Admin UI opens for them, as it always has.
 */
async function toSeededPortfolio(page: Page) {
  if (usingToken()) await selectPortfolio(page, seeded.portfolio.name);
}

/**
 * A new person in a new group of the seeded portfolio that can read and change values in the seeded environment. With
 * FEATUREHUB_TOKEN, the person it belongs to.
 */
async function valueChanger(who: string, more: Parameters<MrApi['setGroupRoles']>[2]): Promise<{ email: string; password: string }> {
  if (usingToken()) return superuser;
  const group = await mr.createGroup(seeded.portfolio.id, `Omu and Co ${who} ${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id,
    { ...more, environments: { [seeded.environment.id]: ['READ', 'CHANGE_VALUE'] } });
  return mr.createPerson(`Ling ${who} ${uniqueSuffix()}`, [group.id]);
}

/**
 * In the value editor of [key] in the seeded environment, adds the application or portfolio strategy called [name],
 * which serves On, and saves.
 */
async function serveOnWithStrategy(page: Page, key: string, kind: 'app' | 'portfolio', name: string) {
  await page.getByTestId(`feature-value-${key}-${seeded.environment.name}`).click();
  await expect(page.getByTestId('feature-value-editor')).toBeVisible();

  await page.getByTestId('feature-value-add-strategy').click();
  await typeInto(page, page.getByRole('textbox', { name: 'Search shared strategies' }), name);
  await page.getByRole('button', { name }).click();

  // the strategy's row in the editor: its value dropdown is the one next to its Remove button. The flag is off for
  // everyone else, so what is added starts as On.
  const row = page.getByRole('group').filter({ has: page.getByRole('button', { name: `Remove ${name}` }) }).last();
  await expect(row.getByRole('button', { name: 'On' }).first()).toBeVisible();

  await saveValueAndClose(page);
}

/** The strategies used by [key]'s value in the seeded environment, as {name: value} for app or portfolio ones. */
async function strategiesOnValue(key: string, kind: 'app' | 'portfolio'): Promise<Record<string, any>> {
  const value = await mr.featureValue(seeded.environment.id, key);
  const instances: any[] = (kind === 'app' ? value.rolloutStrategyInstances : value.portfolioStrategyInstances) ?? [];
  return Object.fromEntries(instances.map(i => [i.name, i.value]));
}

test('someone who can change values makes an application strategy for Thailand and uses it in two flags', async ({ page }) => {
  // creating application strategies is a role of its own (the "Create app strategy" feature permission)
  const person = await valueChanger('app strategist', {
    applicationId: seeded.application.id, application: ['APP_STRATEGY_CREATE'],
  });
  const keys = await twoUnlockedFlags('isaan');
  const name = `Kohn Kaen ${uniqueSuffix()}`;

  await signIn(page, person);
  await idle(page);
  await toSeededPortfolio(page);

  await menuOption(page, 'applicationStrategies').click();
  await selectApplication(page, seeded.application.name);
  await idle(page);
  await page.getByRole('button', { name: 'Create new strategy' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Split strategy name' }), name);
  await page.getByRole('button', { name: '+ COUNTRY' }).click();
  await pickFromMenu(page, page.getByRole('button', { name: 'Select condition' }), 'equals');
  await pickFromMenu(page, page.getByRole('button', { name: 'Select Country' }), 'Thailand');
  await expect(page.getByRole('checkbox', { name: 'Thailand' })).toBeVisible();
  await page.getByRole('button', { name: 'Add', exact: true }).click();
  await expect(page.getByRole('row', { name: new RegExp(`^${name} `) })).toBeVisible();

  const strategy = (await mr.applicationStrategies(seeded.application.id)).find(s => s.strategy.name === name);
  expect(strategy, 'the application strategy was saved').toBeDefined();
  expect(strategy!.strategy.attributes).toEqual([expect.objectContaining({
    fieldName: 'country', conditional: 'EQUALS', values: [expect.stringMatching(/^thailand$/i)],
  })]);

  await openFeatures(page, seeded.application.name);
  for (const key of keys) {
    await serveOnWithStrategy(page, key, 'app', name);
  }

  for (const key of keys) {
    await expect.poll(() => strategiesOnValue(key, 'app'), { message: `${key} uses ${name}` })
      .toEqual({ [name]: true });
  }
  await menuOption(page, 'applicationStrategies').click();
  await expect(page.getByRole('row', { name: new RegExp(`^${name} `) })).toContainText('feature values: 2');
});

test('someone who can also edit portfolio strategies makes one for two brands and uses it in two flags', async ({ page }) => {
  const person = await valueChanger('portfolio strategist', { portfolio: ['PORTFOLIO_STRATEGY_EDIT'] });
  const keys = await twoUnlockedFlags('fwend');
  const name = `Fwend brands ${uniqueSuffix()}`;
  const brands = ['Always Wonder', 'Keep Silent'];

  await signIn(page, person);
  await idle(page);
  await toSeededPortfolio(page);

  await menuOption(page, 'portfolioStrategies').click();
  await page.getByRole('button', { name: 'Create new strategy' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Split strategy name' }), name);
  await page.getByRole('button', { name: '+ CUSTOM' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Custom key' }), 'brand');
  await pickFromMenu(page, page.getByRole('button', { name: 'Select value type' }), 'string');
  await pickFromMenu(page, page.getByRole('button', { name: 'Select condition' }), 'equals');
  for (const brand of brands) {
    await typeInto(page, page.getByRole('textbox', { name: 'Custom value(s)' }), brand);
    // the rule's own Add button comes before the one that saves the strategy
    await page.getByRole('button', { name: 'Add', exact: true }).first().click();
    await expect(page.getByRole('checkbox', { name: brand })).toBeVisible();
  }
  await page.getByRole('button', { name: 'Add', exact: true }).last().click();
  await expect(page.getByRole('row', { name: new RegExp(`^${name} `) })).toBeVisible();

  const strategy = (await mr.portfolioStrategies(seeded.portfolio.id)).find(s => s.strategy.name === name);
  expect(strategy, 'the portfolio strategy was saved').toBeDefined();
  expect(strategy!.strategy.attributes).toEqual([expect.objectContaining({
    fieldName: 'brand', conditional: 'EQUALS', type: 'STRING', values: brands,
  })]);

  await openFeatures(page, seeded.application.name);
  for (const key of keys) {
    await serveOnWithStrategy(page, key, 'portfolio', name);
  }

  for (const key of keys) {
    await expect.poll(() => strategiesOnValue(key, 'portfolio'), { message: `${key} uses ${name}` })
      .toEqual({ [name]: true });
  }
  await menuOption(page, 'portfolioStrategies').click();
  await expect(page.getByRole('row', { name: new RegExp(`^${name} `) })).toContainText('feature values: 2');
});

/**
 * Editing a shared strategy does not include deleting it: the list only offers Delete to people who may delete
 * (APP_STRATEGY_EDIT_AND_DELETE, PORTFOLIO_STRATEGY_EDIT_AND_DELETE), as the server only lets them.
 */
for (const kind of ['application', 'portfolio'] as const) {
  const menu = kind === 'application' ? 'applicationStrategies' : 'portfolioStrategies';

  async function seedStrategy(): Promise<{ id: string; name: string }> {
    const name = `Chago ${kind} ${uniqueSuffix()}`;
    return kind === 'application'
      ? mr.createApplicationStrategy(seeded.application.id, name, 'thailand')
      : mr.createPortfolioStrategy(seeded.portfolio.id, name, 'brand', ['Always Wonder']);
  }

  async function strategyNames(): Promise<string[]> {
    const strategies = kind === 'application'
      ? await mr.applicationStrategies(seeded.application.id)
      : await mr.portfolioStrategies(seeded.portfolio.id);
    return strategies.map(s => s.strategy.name);
  }

  /** The strategy [id] as the server has it, with its rules (attributes). */
  async function sharedStrategy(id: string) {
    const strategies = kind === 'application'
      ? await mr.applicationStrategies(seeded.application.id)
      : await mr.portfolioStrategies(seeded.portfolio.id);
    const found = strategies.find(s => s.strategy.id === id);
    expect(found, `${kind} strategy ${id} exists`).toBeDefined();
    return found!.strategy;
  }

  async function openStrategies(page: Page, application = seeded.application.name) {
    await menuOption(page, menu).click();
    if (kind === 'application') {
      await selectApplication(page, application);
    }
    await idle(page);
  }

  test(`on a laptop, Edit and Delete of ${kind} strategies are inside the window`, async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 810 });
    // a portfolio of its own: a table is as wide as its longest name and email address, and other tests make long ones
    const own = await mr.seedApplicationWithServiceAccount();
    const name = `Chago ${kind} ${uniqueSuffix()}`;
    await (kind === 'application'
      ? mr.createApplicationStrategy(own.application.id, name, 'thailand')
      : mr.createPortfolioStrategy(own.portfolio.id, name, 'brand', ['Always Wonder']));

    await signIn(page);
    await selectPortfolio(page, own.portfolio.name);
    await openStrategies(page, own.application.name);

    for (const action of ['Edit', 'Delete']) {
      const button = page.getByRole('button', { name: `${action} ${name}` });
      await expect(button).toBeVisible();
      const box = (await button.boundingBox())!;
      expect(box.x + box.width, `${action} is inside the window`).toBeLessThanOrEqual(page.viewportSize()!.width);
    }
  });

  test(`someone who can edit ${kind} strategies, but not delete them, is not offered Delete`, async ({ page }) => {
    test.skip(usingToken(), 'needs someone without the delete role, and FEATUREHUB_TOKEN is set');
    const strategy = await seedStrategy();
    const person = await valueChanger(`${kind} strategy editor`, kind === 'application'
      ? { applicationId: seeded.application.id, application: ['APP_STRATEGY_EDIT'] }
      : { portfolio: ['PORTFOLIO_STRATEGY_EDIT'] });

    await signIn(page, person);
    await idle(page);
    await toSeededPortfolio(page);
    await openStrategies(page);

    await expect(page.getByRole('button', { name: `Edit ${strategy.name}` })).toBeVisible();
    await expect(page.getByRole('button', { name: `Delete ${strategy.name}` })).toHaveCount(0);
  });

  test(`someone who can edit ${kind} strategies renames one, and its rule is kept`, async ({ page }) => {
    const strategy = await seedStrategy();
    // the rule as the server has it (field, condition, type and values), to compare after the rename
    const rulesBefore = (await sharedStrategy(strategy.id)).attributes;
    const newName = `Kanom ${kind} ${uniqueSuffix()}`;
    const person = await valueChanger(`${kind} strategy renamer`, kind === 'application'
      ? { applicationId: seeded.application.id, application: ['APP_STRATEGY_EDIT'] }
      : { portfolio: ['PORTFOLIO_STRATEGY_EDIT'] });

    await signIn(page, person);
    await idle(page);
    await toSeededPortfolio(page);
    await openStrategies(page);

    await page.getByRole('button', { name: `Edit ${strategy.name}` }).click();
    const name = page.getByRole('textbox', { name: 'Split strategy name' });
    // some Flutter web builds only give the field its value in the page once it has the focus
    await name.click();
    await expect(name).toHaveValue(strategy.name);
    await typeInto(page, name, newName);
    await page.getByRole('button', { name: 'Update', exact: true }).click();

    await expect(page.getByRole('row', { name: new RegExp(`^${newName} `) })).toBeVisible();
    await expect.poll(strategyNames).toContain(newName);
    const renamed = await sharedStrategy(strategy.id);
    expect(renamed.name).toBe(newName);
    expect(rulesBefore).toEqual([expect.objectContaining(kind === 'application'
      ? { fieldName: 'country', conditional: 'EQUALS', type: 'STRING', values: ['thailand'] }
      : { fieldName: 'brand', conditional: 'EQUALS', type: 'STRING', values: ['Always Wonder'] })]);
    expect(renamed.attributes).toEqual(rulesBefore);
  });

  test(`someone who can edit and delete ${kind} strategies deletes one`, async ({ page }) => {
    const strategy = await seedStrategy();
    const person = await valueChanger(`${kind} strategy deleter`, kind === 'application'
      ? { applicationId: seeded.application.id, application: ['APP_STRATEGY_EDIT_AND_DELETE'] }
      : { portfolio: ['PORTFOLIO_STRATEGY_EDIT_AND_DELETE'] });

    await signIn(page, person);
    await idle(page);
    await toSeededPortfolio(page);
    await openStrategies(page);

    await expect(page.getByRole('button', { name: `Edit ${strategy.name}` })).toBeVisible();
    await page.getByRole('button', { name: `Delete ${strategy.name}` }).click();
    await page.getByRole('button', { name: 'Delete', exact: true }).click();
    await expect(page.getByRole('row', { name: new RegExp(`^${strategy.name} `) })).toHaveCount(0);
    await expect.poll(strategyNames).not.toContain(strategy.name);
  });
}

/**
 * An application role is enough to find the application: the person has no permission in any of its environments, so
 * there are no feature values for them to see, but its strategies are theirs to change.
 */
test('someone with only an application role finds the application and edits and deletes its strategies', async ({ page }) => {
  // a portfolio of its own, so the application is the only one they could be shown
  const own = await mr.seedApplicationWithServiceAccount();
  const name = `Char-siu ${uniqueSuffix()}`;
  const newName = `Kwong pastry ${uniqueSuffix()}`;
  const key = `tofu_${uniqueSuffix()}`;
  await mr.createFeature(own.application.id, key);
  await mr.createApplicationStrategy(own.application.id, name, 'thailand');
  const group = await mr.createGroup(own.portfolio.id, `Always Wonder ${uniqueSuffix()}`);
  await mr.setGroupRoles(own.portfolio.id, group.id,
    { applicationId: own.application.id, application: ['APP_STRATEGY_EDIT_AND_DELETE'] });
  const person = await mr.createPerson(`Ling only strategies ${uniqueSuffix()}`, [group.id]);
  const names = async () => (await mr.applicationStrategies(own.application.id)).map(s => s.strategy.name);

  await signIn(page, person);
  await idle(page);
  await menuOption(page, 'applicationStrategies').click();
  await selectApplication(page, own.application.name);
  await idle(page);

  await page.getByRole('button', { name: `Edit ${name}` }).click();
  const field = page.getByRole('textbox', { name: 'Split strategy name' });
  await expect(field).toHaveValue(name);
  await typeInto(page, field, newName);
  await page.getByRole('button', { name: 'Update', exact: true }).click();
  await expect.poll(names).toEqual([newName]);

  await page.getByRole('button', { name: `Delete ${newName}` }).click();
  await page.getByRole('button', { name: 'Delete', exact: true }).click();
  await expect.poll(names).toEqual([]);

  // the features page lists the features, without values, rather than loading forever
  await openFeatures(page, own.application.name);
  await expect(page.getByLabel(key).first()).toBeVisible();
  await expect(page.getByTestId(`feature-value-${key}-${own.environment.name}`)).toHaveCount(0);
});
