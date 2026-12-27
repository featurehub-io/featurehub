import { expect, Page, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { choose, escapeRegExp, idle, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * The top bar: the portfolio and application buttons and their lists, the search (which only finds what the person
 * could already open, in the UI and in the API), and the help menu's documentation and GitHub links.
 */

let mr: MrApi;
let bakery: Seeded;
let studio: Seeded;
let orm: Person;
let suffix: string;
/** the ids of the features the search looks for: their rows are known by id, as keys repeat across applications */
let keepSilent: string;
let alwaysSilent: string;
/** the feature group called Tofu Tuesday in each portfolio */
const tofuTuesday: Record<string, string> = {};

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  suffix = uniqueSuffix();
  bakery = await mr.seedApplicationWithServiceAccount();
  studio = await mr.seedApplicationWithServiceAccount();
  keepSilent = (await mr.createFeature(bakery.application.id, `keep_silent_${suffix}`)).id;
  alwaysSilent = (await mr.createFeature(studio.application.id, `always_silent_${suffix}`)).id;

  // orm can read the bakery's application, and has nothing in the studio
  const readers = await mr.createGroup(bakery.portfolio.id, `Readers ${suffix}`);
  await mr.setGroupRoles(bakery.portfolio.id, readers.id, { environments: { [bakery.environment.id]: ['READ'] } });
  orm = await mr.createPerson(`Orm reader ${suffix}`, [readers.id]);

  // one of the other kinds in each portfolio, with the same name, so only what the person may see tells them apart
  for (const where of [bakery, studio]) {
    const group = await mr.send('POST', `/application/${where.application.id}/feature-groups`,
      { name: `Tofu Tuesday ${suffix}`, description: 'tofu tuesday', environmentId: where.environment.id, features: [] });
    expect(group.ok(), await group.text()).toBeTruthy();
    tofuTuesday[where.portfolio.id] = (await group.json()).id;
    await mr.createApplicationStrategy(where.application.id, `Isaan only ${suffix}`, 'thailand');
    await mr.createPortfolioStrategy(where.portfolio.id, `Khon Kaen ${suffix}`, 'city', ['khon kaen']);
  }
});

test.afterAll(async () => {
  await mr?.dispose();
});

async function search(page: Page, text: string) {
  await page.getByTestId('global-search-open').click();
  await typeInto(page, page.getByTestId('global-search-field'), text);
}

test('the search finds only the features the person can read, and opens one in its portfolio and application',
  async ({ page, baseURL }) => {
    await signIn(page, orm);
    await idle(page);
    await search(page, `silent_${suffix}`);
    // orm can see only the bakery, so this portfolio and everywhere are the same search, and no choice is offered
    await expect(page.getByTestId('global-search-scope-everywhere')).toHaveCount(0);
    await expect(page.getByTestId('global-search-scope-portfolio')).toHaveCount(0);

    await expect(page.getByTestId(`search-feature-${keepSilent}`)).toBeVisible();
    await expect(page.getByTestId(`search-feature-${alwaysSilent}`)).toHaveCount(0);
    // someone who may not search for people gets no people heading at all
    await expect(page.getByText('PEOPLE', { exact: true })).toHaveCount(0);

    // and the API gives them no more than the UI shows
    const asOrm = await MrApi.connectAs(baseURL!, orm);
    const response = await asOrm.send('GET', `/search?q=silent_${suffix}`);
    expect(response.ok()).toBeTruthy();
    const found = await response.json();
    expect(found.features.map((f: any) => f.key)).toEqual([`keep_silent_${suffix}`]);
    expect(found.applications).toEqual([]);
    expect(found.peopleSearched).toBe(false);
    expect(found.people).toEqual([]);
    const theirs = await asOrm.send('GET', `/search?q=${encodeURIComponent(studio.application.name)}`);
    expect((await theirs.json()).applications).toEqual([]);
    await asOrm.dispose();

    await page.getByTestId(`search-feature-${keepSilent}`).click();
    await idle(page);
    await expect(page.getByTestId('portfolio-selector'))
      .toHaveAccessibleName(new RegExp(escapeRegExp(bakery.portfolio.name)));
    await expect(page.getByTestId('current-application-selector'))
      .toHaveAccessibleName(new RegExp(escapeRegExp(bakery.application.name)));
  });

test('feature groups, strategies and service accounts are found only where the person may see them', async ({ page, baseURL }) => {
  await signIn(page, orm);
  await selectPortfolio(page, bakery.portfolio.name);
  await idle(page);
  await search(page, `Tofu Tuesday ${suffix}`);
  // orm can see only the bakery, so this portfolio and everywhere are the same search, and no choice is offered
  await expect(page.getByTestId('global-search-scope-everywhere')).toHaveCount(0);
  await expect(page.getByTestId('global-search-scope-portfolio')).toHaveCount(0);
  // the bakery's group is in the environment orm reads; the studio's, with the same name, is not found
  await expect(page.getByTestId(`search-feature-group-${tofuTuesday[bakery.portfolio.id]}`)).toBeVisible();
  await expect(page.getByTestId(`search-feature-group-${tofuTuesday[studio.portfolio.id]}`)).toHaveCount(0);

  // and the API, asked as orm, agrees for every kind
  const asOrm = await MrApi.connectAs(baseURL!, orm);
  try {
    const found = await (await asOrm.send('GET', `/search?q=${encodeURIComponent(suffix)}&max=20`)).json();
    expect(found.featureGroups.map((g: any) => g.applicationId)).toEqual([bakery.application.id]);
    expect(found.applicationStrategies.map((g: any) => g.applicationId)).toEqual([bakery.application.id]);
    expect(found.portfolioStrategies.map((g: any) => g.portfolioId)).toEqual([bakery.portfolio.id]);
    const accounts = await (await asOrm.send('GET',
      `/search?q=${encodeURIComponent(bakery.serviceAccount.name)}`)).json();
    expect(accounts.serviceAccounts.map((a: any) => a.name)).toEqual([bakery.serviceAccount.name]);
    const studioAccounts = await (await asOrm.send('GET',
      `/search?q=${encodeURIComponent(studio.serviceAccount.name)}`)).json();
    expect(studioAccounts.serviceAccounts).toEqual([]);
  } finally {
    await asOrm.dispose();
  }
});

test('a feature group found by the search opens its settings, in its portfolio and application', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, bakery.portfolio.name);
  await idle(page);
  await search(page, `Tofu Tuesday ${suffix}`);
  await page.getByTestId('global-search-scope-everywhere').click();
  const studioGroup = page.getByTestId(`search-feature-group-${tofuTuesday[studio.portfolio.id]}`);
  await expect(studioGroup).toHaveAccessibleName(new RegExp(escapeRegExp(studio.application.name)));
  await studioGroup.click();
  await idle(page);
  await expect(page).toHaveURL(/edit-feature-group-strategy-values/);
  await expect(page.getByTestId('portfolio-selector'))
    .toHaveAccessibleName(new RegExp(escapeRegExp(studio.portfolio.name)));
});

test('a scheduled rollout found by the search opens in its own environment, not the one being looked at',
  async ({ page }) => {
    // the bakery's application gets a second environment, and the rollout is in that one
    const isaan = await mr.createEnvironment(bakery.application.id, `Isaan dev ${suffix}`);
    const key = `char_siu_${suffix}`;
    await mr.createFeature(bakery.application.id, key, 'STRING');
    await mr.setFeatureValue(isaan.id, key, { locked: false, value: 'tofu', valueString: 'tofu' });
    const value = await mr.featureValue(isaan.id, key);
    const name = `Juad ramp ${suffix}`;
    const rollout = await mr.send('POST', `/environment/${isaan.id}/scheduled-rollouts`, {
      name, featureValues: [{
        featureValueId: value.id,
        targets: [{ type: 'FV_DEFAULT', steps: [{ at: '2099-01-04T10:00:00Z', value: { set: 'juad' } }] }],
      }],
    });
    expect(rollout.ok(), await rollout.text()).toBeTruthy();

    await signIn(page);
    await selectPortfolio(page, bakery.portfolio.name);
    await page.getByRole('button', { name: 'Scheduled Rollouts', exact: true }).click();
    await choose(page, 'application-selector', bakery.application.name);
    await idle(page);
    // the page starts in the application's first environment, where this rollout isn't
    await expect(page.getByTestId(`rollout-status-${name}`)).toHaveCount(0);

    await search(page, name);
    await page.getByTestId(`search-scheduled-rollout-${(await rollout.json()).id}`).click();
    await idle(page);
    await expect(page.getByTestId(`rollout-status-${name}`)).toBeVisible();
  });

test('a superuser finds features in every portfolio, people and pages, and a result takes them there',
  async ({ page }) => {
    await signIn(page);
    await selectPortfolio(page, bakery.portfolio.name);
    await idle(page);

    await search(page, `silent_${suffix}`);
    // this portfolio first: only the bakery's feature
    await expect(page.getByTestId(`search-feature-${keepSilent}`)).toBeVisible();
    await expect(page.getByTestId(`search-feature-${alwaysSilent}`)).toHaveCount(0);
    await page.getByTestId('global-search-scope-everywhere').click();
    await expect(page.getByTestId(`search-feature-${alwaysSilent}`)).toBeVisible();

    await typeInto(page, page.getByTestId('global-search-field'), orm.name);
    await expect(page.getByTestId(`search-person-${orm.id}`)).toBeVisible();

    await typeInto(page, page.getByTestId('global-search-field'), 'Environment policies');
    await expect(page.getByTestId('search-page-/environment-policies')).toBeVisible();

    // Enter opens the first result: here the studio's feature, in the studio's portfolio
    await typeInto(page, page.getByTestId('global-search-field'), `always_silent_${suffix}`);
    await expect(page.getByTestId(`search-feature-${alwaysSilent}`)).toBeVisible();
    await page.keyboard.press('Enter');
    await idle(page);
    await expect(page.getByTestId('portfolio-selector'))
      .toHaveAccessibleName(new RegExp(escapeRegExp(studio.portfolio.name)));
    await expect(page.getByTestId('current-application-selector'))
      .toHaveAccessibleName(new RegExp(escapeRegExp(studio.application.name)));
  });

test('a portfolio name too long for its button is shown whole in its tooltip and list', async ({ page }) => {
  const long = `Kwong Pastry and Omu and Co, the Khon Kaen and Isaan bakery collaboration ${suffix}`;
  const portfolio = await mr.send('POST', '/portfolio', { name: long, description: 'char siu and tofu' });
  expect(portfolio.ok()).toBeTruthy();

  await signIn(page);
  await selectPortfolio(page, long);
  await expect(page.getByTestId('portfolio-selector')).toHaveAccessibleName(new RegExp(escapeRegExp(long)));

  await page.getByTestId('portfolio-selector').click();
  await expect(page.getByRole('button', { name: long, exact: true })).toBeVisible();
  await expect(page.getByText('char siu and tofu')).toBeVisible();
  await page.keyboard.press('Escape');
});

test('the help menu opens the documentation and GitHub in a new tab', async ({ page, context }) => {
  // the pages themselves aren't fetched: only where the tab was sent matters
  await context.route(/^https:\/\/(docs\.featurehub\.io|github\.com)\//,
    route => route.fulfill({ contentType: 'text/html', body: '<p>stand-in</p>' }));
  await signIn(page);

  for (const [item, url] of [['help-link-docs', 'https://docs.featurehub.io/'],
    ['help-link-github', 'https://github.com/featurehub-io/featurehub']]) {
    await page.getByTestId('help-menu').click();
    const tab = context.waitForEvent('page');
    await page.getByTestId(item).click();
    expect((await tab).url()).toBe(url);
    await (await tab).close();
  }
});

test('a search too short or too long is refused by the API', async () => {
  expect((await mr.send('GET', '/search?q=x')).status()).toBe(400);
  expect((await mr.send('GET', `/search?q=${'x'.repeat(101)}`)).status()).toBe(400);
  expect((await mr.send('GET', '/search?q=ling&max=21')).status()).toBe(400);
});

test('a service account or a person opens by what the person may do in its own portfolio, not the current one',
  async ({ page }) => {
    // kornaphat administers the studio, and is only a member of the bakery, which is where they are
    const studioAdmins = await mr.portfolioAdminGroup(studio.portfolio.id);
    const bakers = await mr.createGroup(bakery.portfolio.id, `Bakers ${suffix}`);
    const kornaphat = await mr.createPerson(`Kornaphat admin ${suffix}`, [studioAdmins.id, bakers.id]);
    await signIn(page, kornaphat);
    await selectPortfolio(page, bakery.portfolio.name);
    await idle(page);

    await search(page, bakery.serviceAccount.name);
    await page.getByTestId('global-search-scope-everywhere').click();
    // they may see the bakery's service accounts, but not open their list
    const bakerySa = page.getByTestId(`search-service-account-${bakery.serviceAccount.id}`);
    await expect(bakerySa).toBeVisible();
    await bakerySa.click({ force: true });
    await expect(page.getByTestId('global-search-field')).toBeVisible();

    // the studio's opens, in the studio
    await typeInto(page, page.getByTestId('global-search-field'), studio.serviceAccount.name);
    await page.getByTestId(`search-service-account-${studio.serviceAccount.id}`).click();
    await idle(page);
    await expect(page).toHaveURL(/service-accounts/);
    await expect(page.getByTestId('portfolio-selector'))
      .toHaveAccessibleName(new RegExp(escapeRegExp(studio.portfolio.name)));

    // back in the bakery, where they may not manage people, a person opens in the studio, where they may
    await selectPortfolio(page, bakery.portfolio.name);
    await idle(page);
    await search(page, orm.name);
    await page.getByTestId(`search-person-${orm.id}`).click();
    await idle(page);
    await expect(page).toHaveURL(/manage-user/);
    await expect(page.getByTestId('portfolio-selector'))
      .toHaveAccessibleName(new RegExp(escapeRegExp(studio.portfolio.name)));
  });
