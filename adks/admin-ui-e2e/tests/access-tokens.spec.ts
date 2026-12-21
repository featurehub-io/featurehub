import { expect, Page, request, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { idle, signIn, typeInto } from './support/admin';

/**
 * Personal access tokens: someone makes one for themselves, uses it against the MR API, and revokes it, and a superuser
 * revokes someone else's.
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

async function portfolioAdmin(): Promise<Person> {
  const admins = await mr.portfolioAdminGroup(seeded.portfolio.id);
  return mr.createPerson(`Orm Kornaphat ${uniqueSuffix()}`, [admins.id]);
}

/** The status of a call to the MR API made with [token]. */
async function statusWith(baseURL: string, token: string, method: 'GET' | 'POST', path: string, data?: object) {
  const api = await request.newContext({ baseURL, extraHTTPHeaders: { Authorization: `Bearer ${token}` } });
  const status = (await api.fetch(`/mr-api${path}`, { method, data })).status();
  await api.dispose();
  return status;
}

async function openAccessTokens(page: Page) {
  await page.getByTestId('profile-menu').click();
  await page.getByRole('menuitem', { name: 'Access tokens' }).click();
  await idle(page);
}

test('a portfolio admin makes a read only token, which can read but not change anything, and revokes it',
  async ({ page, context, baseURL }) => {
    const person = await portfolioAdmin();
    const name = `chago laptop ${uniqueSuffix()}`;
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    await signIn(page, person);
    await openAccessTokens(page);

    await page.getByTestId('access-token-new').click();
    await typeInto(page, page.getByRole('textbox', { name: 'Token name' }), name);
    await expect(page.getByTestId('access-token-scope-read')).toBeChecked();
    await expect(page.getByTestId('access-token-scope-full')).not.toBeChecked();
    await page.getByTestId('access-token-create').click();

    await page.getByRole('button', { name: 'Copy access token to clipboard' }).click();
    const token = await page.evaluate(() => navigator.clipboard.readText());
    expect(token).toMatch(/^fhp_/);
    await page.getByTestId('access-token-reveal-close').click();
    await expect(page.getByTestId('access-token-reveal-close')).toHaveCount(0);

    // they may create an application themselves, so only the token's scope stops this
    const application = { name: `Isaan ${uniqueSuffix()}`, description: 'isaan' };
    const applications = `/portfolio/${seeded.portfolio.id}/application`;
    expect(await statusWith(baseURL!, token, 'GET', applications)).toBe(200);
    expect(await statusWith(baseURL!, token, 'POST', applications, application)).toBe(403);
    const self = await MrApi.connectAs(baseURL!, person);
    expect((await self.send('POST', applications, application)).ok()).toBeTruthy();
    // nor may they see everyone's tokens
    expect((await self.send('GET', '/access-tokens')).status()).toBe(403);
    await self.dispose();

    await page.getByTestId(`access-token-revoke-${name}`).click();
    await page.getByTestId('access-token-revoke-confirm').click();
    await expect(page.getByText('You have no access tokens.').first()).toBeVisible();
    expect(await statusWith(baseURL!, token, 'GET', applications)).toBe(401);
  });

test('a superuser revokes all of someone\'s tokens', async ({ page, baseURL }) => {
  const person = await portfolioAdmin();
  const self = await MrApi.connectAs(baseURL!, person);
  const created = await self.send('POST', '/person/self/access-tokens', { name: 'tofu', scopes: ['read'] });
  expect(created.status()).toBe(201);
  const { token } = await created.json();
  await self.dispose();
  expect(await statusWith(baseURL!, token, 'GET', '/person/self')).toBe(200);

  await signIn(page);
  await page.getByRole('button', { name: 'Access tokens', exact: true }).click();
  await idle(page);
  await page.getByTestId(`access-tokens-revoke-all-${person.email}`).click();
  await page.getByTestId('access-token-revoke-confirm').click();

  // the page behind the dialog is hidden from accessibility, so its button being gone isn't enough on its own
  await expect(page.getByText('Access revoked').first()).toBeVisible();
  await expect(page.getByTestId(`access-tokens-revoke-all-${person.email}`)).toHaveCount(0);
  expect(await statusWith(baseURL!, token, 'GET', '/person/self')).toBe(401);
});
