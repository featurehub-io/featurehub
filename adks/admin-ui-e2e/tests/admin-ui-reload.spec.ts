import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded } from './support/mr';
import { idle, selectPortfolio, signIn } from './support/admin';

/**
 * A page from before an upgrade it isn't safe to use after is covered by a message asking for it to be reloaded. The
 * server under test works with this page, so its answers are changed to say that it needs a newer one.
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

// the message's text is the name of the group its button is in
const upgraded = (page: Page) => page.getByRole('group', { name: /^FeatureHub has been upgraded/ });
const stillOld = (page: Page) => page.getByRole('group', { name: /^This page is still out of date/ });

/** Makes every answer say the server needs the level [needed] gives at the time. */
async function serverNeeds(page: Page, needed: () => number) {
  await page.route('**/mr-api/**', async (route) => {
    try {
      const response = await route.fetch();
      await route.fulfill({ response, headers: { ...response.headers(), 'x-fh-admin-ui-minimum': `${needed()}` } });
    } catch {
      // the page was reloaded, or the test ended, while this request was on its way
    }
  });
}

test('a page that is too old asks to be reloaded, and carries on once it is new enough', async ({ page }) => {
  let level = 1;
  await serverNeeds(page, () => level);
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await idle(page);
  await expect(upgraded(page)).toHaveCount(0);

  level = 99;
  await page.getByRole('button', { name: 'API Keys' }).click();
  await expect(upgraded(page)).toBeVisible();
  // the page behind can't be used
  await expect(page.getByRole('button', { name: 'Sign out' })).toHaveCount(0);

  // the server gives the same page again
  await page.getByTestId('admin-ui-reload').click();
  await expect(stillOld(page)).toBeVisible();

  // the upgrade has finished
  level = 1;
  await page.getByTestId('admin-ui-reload').click();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
  await expect(stillOld(page)).toHaveCount(0);
});

test('every request says which level the page is', async ({ page }) => {
  const request = page.waitForRequest('**/mr-api/**');
  await page.goto('/?accessibility=on');
  expect((await request).headers()['baggage']).toMatch(/(^|,)x-fh-admin-ui=\d+(,|$)/);
});
