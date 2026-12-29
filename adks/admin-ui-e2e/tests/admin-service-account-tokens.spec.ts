import { expect, Page, request, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { idle, menuOption, said, signIn, typeInto, useClipboard } from './support/admin';

/**
 * An admin service account's tokens are personal access tokens. A superuser creates, sees and revokes them on the
 * account's edit page. A portfolio admin (who doesn't have the admin service account pages in their menu) may do the
 * same through the API, but only for an account in their own portfolio's groups.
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
  return mr.createPerson(`Kornaphat ${uniqueSuffix()}`, [admins.id]);
}

/** a new admin service account in [groupIds], made by the superuser */
async function adminServiceAccount(name: string, groupIds: string[]): Promise<{ id: string; token: string }> {
  const response = await mr.send('POST', '/person', { name, personType: 'serviceAccount', groupIds });
  expect(response.status(), await response.text()).toBe(200);
  const { personId, token } = await response.json();
  return { id: personId, token };
}

/** The status of a call to the MR API made with [token]. */
async function statusWith(baseURL: string, token: string, method: 'GET' | 'POST', path: string, data?: object) {
  const api = await request.newContext({ baseURL, extraHTTPHeaders: { Authorization: `Bearer ${token}` } });
  const status = (await api.fetch(`/mr-api${path}`, { method, data })).status();
  await api.dispose();
  return status;
}

async function openAccounts(page: Page, name: string) {
  await menuOption(page, 'adminServiceAccounts').click();
  await idle(page);
  await expect(page.getByTestId(/^admin-sa-edit-/).first()).toBeVisible();
  // the field is only there when a FeatureHub has more than ten, as one that many of these tests have used does
  const find = page.getByTestId('admin-sa-find');
  if (await find.count()) await typeInto(page, find.getByRole('textbox'), name);
  await expect(page.getByTestId(`admin-sa-edit-${name}`)).toBeVisible();
}

async function openAccount(page: Page, name: string) {
  await openAccounts(page, name);
  await page.getByTestId(`admin-sa-edit-${name}`).click();
  await idle(page);
}

const ACCOUNT_TOKEN = 'Admin service account token';

test('a superuser gives an admin service account another token, which it uses, and revokes it',
  async ({ page, context, baseURL }) => {
    const admins = await mr.portfolioAdminGroup(seeded.portfolio.id);
    const accountName = `Isaan bot ${uniqueSuffix()}`;
    const account = await adminServiceAccount(accountName, [admins.id]);
    const tokenName = `khon kaen pipeline ${uniqueSuffix()}`;
    // the e2e build reaches the Admin UI over plain http, where a page has no navigator.clipboard of its own
    await useClipboard(context);

    await signIn(page);
    await openAccount(page, accountName);
    // the token made with the account is listed, and it isn't a moved one
    await expect(page.getByTestId(`access-token-revoke-${ACCOUNT_TOKEN}`)).toBeVisible();
    await expect(page.getByText('Legacy', { exact: true })).toHaveCount(0);

    await page.getByTestId('access-token-new').click();
    await typeInto(page, page.getByRole('textbox', { name: 'Token name' }), tokenName);
    await page.getByTestId('access-token-create').click();
    await expect(page.getByTestId('access-token-expires')).toContainText('This token expires on');
    await page.getByRole('button', { name: 'Copy access token to clipboard' }).click();
    const token = await page.evaluate(() => navigator.clipboard.readText());
    expect(token).toMatch(/^fhp_/);
    await page.getByTestId('access-token-reveal-close').click();
    await expect(page.getByTestId(`access-token-revoke-${tokenName}`)).toBeVisible();

    // it acts as the account, not the superuser, with the read scope it was given: the account may create applications
    const applications = `/portfolio/${seeded.portfolio.id}/application`;
    const api = await request.newContext({ baseURL, extraHTTPHeaders: { Authorization: `Bearer ${token}` } });
    expect((await (await api.get('/mr-api/person/self')).json()).id.id).toBe(account.id);
    await api.dispose();
    expect(await statusWith(baseURL!, token, 'GET', applications)).toBe(200);
    const application = () => ({ name: `Tofu ${uniqueSuffix()}`, description: 'tofu' });
    expect(await statusWith(baseURL!, token, 'POST', applications, application())).toBe(403);
    expect(await statusWith(baseURL!, account.token, 'POST', applications, application())).toBe(200);

    await page.getByTestId(`access-token-revoke-${tokenName}`).click();
    await page.getByTestId('access-token-revoke-confirm').click();
    await expect.poll(() => statusWith(baseURL!, token, 'GET', '/person/self')).toBe(401);
    // the account's other token still works
    expect(await statusWith(baseURL!, account.token, 'GET', '/person/self')).toBe(200);
  });

test('a superuser manages the tokens of an account in no group', async ({ page, baseURL }) => {
  const accountName = `Ormkorn bot ${uniqueSuffix()}`;
  const account = await adminServiceAccount(accountName, []);

  await signIn(page);
  await openAccount(page, accountName);
  await expect(page.getByTestId(`access-token-revoke-${ACCOUNT_TOKEN}`)).toBeVisible();
  await page.getByTestId('access-tokens-revoke-all').click();
  await page.getByTestId('access-token-revoke-confirm').click();
  await expect(page.getByText('This account has no active access tokens.')).toBeVisible();
  expect(await statusWith(baseURL!, account.token, 'GET', '/person/self')).toBe(401);
});

test('a portfolio admin manages the tokens of an account in their portfolio through the API, and of no other',
  async ({ baseURL }) => {
    const admins = await mr.portfolioAdminGroup(seeded.portfolio.id);
    const ours = await adminServiceAccount(`Fiona bot ${uniqueSuffix()}`, [admins.id]);
    const inNoGroup = await adminServiceAccount(`Uni bot ${uniqueSuffix()}`, []);
    const self = await MrApi.connectAs(baseURL!, await portfolioAdmin());

    const made = await self.send('POST', `/person/${ours.id}/access-tokens`, { name: 'chago', scopes: ['read'] });
    expect(made.status(), await made.text()).toBe(201);
    const { id, token } = await made.json();
    expect(await statusWith(baseURL!, token, 'GET', '/person/self')).toBe(200);
    expect((await self.send('GET', `/person/${ours.id}/access-tokens`)).status()).toBe(200);
    expect((await self.send('DELETE', `/person/${ours.id}/access-tokens/${id}`)).status()).toBe(204);
    expect(await statusWith(baseURL!, token, 'GET', '/person/self')).toBe(401);

    // its token would get whatever groups the account is put in later, so only a superuser may
    expect((await self.send('GET', `/person/${inNoGroup.id}/access-tokens`)).status()).toBe(403);
    expect((await self.send('POST', `/person/${inNoGroup.id}/access-tokens`, { name: 'chago', scopes: ['read'] }))
      .status()).toBe(403);
    expect((await self.send('POST', `/person/${inNoGroup.id}/token-reset`)).status()).toBe(403);
    expect((await self.send('POST', '/person', { name: `Fwend bot ${uniqueSuffix()}`, personType: 'serviceAccount' }))
      .status()).toBe(400);
    await self.dispose();
  });

test('resetting an account replaces every token it has, and deleting it stops the new one', async ({ page, context, baseURL }) => {
  const admins = await mr.portfolioAdminGroup(seeded.portfolio.id);
  const name = `Char-siu bot ${uniqueSuffix()}`;
  const account = await adminServiceAccount(name, [admins.id]);
  const made = await mr.send('POST', `/person/${account.id}/access-tokens`, { name: 'juad', scopes: ['read'] });
  expect(made.status(), await made.text()).toBe(201);
  const { token: second } = await made.json();
  const works = (token: string) => statusWith(baseURL!, token, 'GET', '/person/self');
  await useClipboard(context);

  await signIn(page);
  await openAccounts(page, name);
  await expect(said(page, admins.name)).toBeVisible();
  await page.getByTestId(`admin-sa-reset-${name}`).click();
  await page.getByTestId('confirm-keep').click();
  expect([await works(account.token), await works(second)]).toEqual([200, 200]);

  await page.getByTestId(`admin-sa-reset-${name}`).click();
  await page.getByTestId('admin-sa-confirm-reset').click();
  await page.getByRole('button', { name: 'Copy access token to clipboard' }).click();
  const token = await page.evaluate(() => navigator.clipboard.readText());
  expect([await works(account.token), await works(second), await works(token)]).toEqual([401, 401, 200]);
  await page.getByTestId('admin-sa-token-done').click();
  await expect(page.getByTestId('admin-sa-token-done')).toHaveCount(0);

  await page.getByTestId(`admin-sa-delete-${name}`).click();
  await page.getByTestId('admin-sa-confirm-delete').click();
  await expect(said(page, `Service account '${name}' deleted!`)).toBeVisible();
  await expect(page.getByTestId(`admin-sa-edit-${name}`)).toHaveCount(0);
  expect(await works(token)).toBe(401);
});
