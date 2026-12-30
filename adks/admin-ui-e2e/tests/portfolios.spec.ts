import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded } from './support/mr';
import { idle, menuOption, said, signIn, typeInto } from './support/admin';

/**
 * The Portfolios page: a card for each, which goes to its applications and groups, and deleting one asked about inside
 * the card. Seeded, and checked, through the MR API.
 */

let mr: MrApi;
let seeded: Seeded;

test.beforeEach(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterEach(async () => {
  await mr?.dispose();
});

async function openPortfolios(page: Page) {
  await signIn(page);
  await menuOption(page, 'portfolios').click();
  await idle(page);
  // the field is only there when a FeatureHub has more than ten, as one that many of these tests have used does
  const find = page.getByTestId('portfolio-find');
  await expect(page.getByTestId(/^portfolio-applications-/).first()).toBeVisible();
  if (await find.count()) await typeInto(page, find.getByRole('textbox'), seeded.portfolio.name);
  await expect(page.getByTestId(`portfolio-applications-${seeded.portfolio.name}`)).toBeVisible();
}

const exists = async () => (await mr.send('GET', `/portfolio/${seeded.portfolio.id}`)).ok();

test('a portfolio says how many applications and groups it has, without reading them', async ({ page }) => {
  const reads: string[] = [];
  page.on('request', request => {
    const url = new URL(request.url());
    if (request.method() === 'GET' && url.searchParams.has('includeCounts')) reads.push(url.search);
  });
  await openPortfolios(page);
  await expect(page.getByTestId(`portfolio-applications-${seeded.portfolio.name}`)).toHaveAccessibleName(/1 application$/);
  await expect(page.getByTestId(`portfolio-groups-${seeded.portfolio.name}`)).toHaveAccessibleName(/1 group$/);
  expect(reads.length).toBeGreaterThan(0);
  expect(reads.filter(read => /includeGroups|includeApplications/.test(read))).toEqual([]);
});

test('a portfolio is only deleted once its name is typed', async ({ page }) => {
  const name = seeded.portfolio.name;
  await openPortfolios(page);
  await page.getByTestId(`portfolio-delete-${name}`).click();
  const typed = page.getByTestId('portfolio-confirm-name').getByRole('textbox');
  await typeInto(page, typed, name.slice(0, -1));
  await expect(page.getByTestId('portfolio-confirm-delete')).toBeDisabled();
  await page.getByTestId('confirm-keep').click();
  await expect(page.getByTestId('portfolio-confirm-delete')).toHaveCount(0);
  expect(await exists()).toBe(true);

  await page.getByTestId(`portfolio-delete-${name}`).click();
  await typeInto(page, typed, name);
  await page.getByTestId('portfolio-confirm-delete').click();
  await expect(said(page, `Portfolio '${name}' deleted!`)).toBeVisible();
  await expect(page.getByTestId(`portfolio-delete-${name}`)).toHaveCount(0);
  expect(await exists()).toBe(false);
});

for (const [kind, where] of [['applications', 'applications'], ['groups', 'groups']] as const) {
  test(`its ${kind} open in that portfolio`, async ({ page }) => {
    await openPortfolios(page);
    await page.getByTestId(`portfolio-${kind}-${seeded.portfolio.name}`).click();
    await expect(page).toHaveURL(new RegExp(`/${where}`));
    await expect(page.getByTestId('portfolio-selector')).toHaveAccessibleName(new RegExp(seeded.portfolio.name));
  });
}
