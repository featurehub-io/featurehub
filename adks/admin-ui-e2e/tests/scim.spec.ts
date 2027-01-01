import { expect, Page, request, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { idle, signIn, typeInto, useClipboard } from './support/admin';
import { skipWithToken } from './support/token';

skipWithToken('turns user provisioning off and on, for everyone, and FEATUREHUB_TOKEN is set');

/**
 * User provisioning through SCIM: a superuser turns it on, makes a token for the identity provider, and maps the
 * directory group the identity provider then pushes to a FeatureHub group, which its members join. Someone who isn't a
 * superuser has no such page, and the server refuses them too.
 */

// the e2e build reaches the Admin UI over plain http, where a page has no navigator.clipboard of its own
test.beforeEach(async ({ context }) => {
  await useClipboard(context);
});

let mr: MrApi;
let seeded: Seeded;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterAll(async () => {
  await mr?.dispose();
});

/** Sets SCIM's System Config settings through the API, so a test starts from a known state. */
async function setScimSettings(values: Record<string, unknown>) {
  const stored = await (await mr.send('GET', '/system-api?filters=scim.')).json();
  const versions: Record<string, number> =
    Object.fromEntries(stored.configs.map((c: { key: string; version: number }) => [c.key, c.version]));
  const response = await mr.send('POST', '/system-api', {
    configs: Object.entries(values).map(([key, value]) => ({ key, value, version: versions[key] ?? -1 })),
  });
  expect(response.ok(), `saving ${Object.keys(values)}: ${response.status()}`).toBeTruthy();
}

/** What this test names its SCIM tokens, so it only ever revokes its own. */
const TOKEN_PREFIX = 'Admin UI test ';

/** This test's tokens, left by an earlier run that stopped before taking them away, or made by this one. */
async function revokeOurTokens() {
  for (const token of (await (await mr.send('GET', '/scim/config')).json()).tokens) {
    if (token.name.startsWith(TOKEN_PREFIX)) {
      expect((await mr.send('DELETE', `/scim/tokens/${token.id}`)).status()).toBe(204);
    }
  }
}

/** The site settings in the menu on the left, below the portfolio's. */
function siteMenuOption(page: Page, name: string) {
  return page.getByRole('group').getByRole('button', { name, exact: true });
}

async function openScim(page: Page) {
  await siteMenuOption(page, 'User provisioning').click();
  await idle(page);
  await expect(page.getByTestId('scim-base-url')).toBeVisible();
}

/** The SCIM API as the identity provider, with [token]. */
async function identityProvider(baseURL: string, token: string) {
  return request.newContext({
    baseURL, extraHTTPHeaders: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/scim+json' },
  });
}

/** The steps of the first test, between taking away its old tokens and putting the settings back. */
async function provision(page: Page, baseURL: string, suffix: string, tokenName: string, bakersId: string) {
  await signIn(page);
  await openScim(page);

  // turn it on
  await expect(page.getByTestId('scim-enabled')).not.toBeChecked();
  await page.getByTestId('scim-enabled').click();
  await page.getByTestId('scim-settings-save').click();
  await expect.poll(async () => (await (await mr.send('GET', '/scim/config')).json()).enabled).toBe(true);

  // a token for the identity provider: its value is shown once
  await page.getByTestId('scim-token-create').click();
  await typeInto(page, page.getByTestId('scim-token-name'), tokenName);
  await page.getByTestId('scim-token-create-confirm').click();
  await page.getByRole('button', { name: 'Copy access token to clipboard' }).click();
  const token = await page.evaluate(() => navigator.clipboard.readText());
  expect(token).toMatch(/^fhs_/);
  await page.getByTestId('scim-token-reveal-close').click();
  await expect(page.getByText(tokenName, { exact: true })).toBeVisible();

  // the identity provider pushes a person and a group with them in it
  const idp = await identityProvider(baseURL, token);
  const user = await idp.post('/scim/v2/Users', {
    data: { userName: `kornaphat.${suffix}@omuandco.example`, displayName: 'Orm Kornaphat' },
  });
  expect(user.status()).toBe(201);
  const directoryGroup = await idp.post('/scim/v2/Groups', {
    data: { displayName: `Pastry Team ${suffix}`, members: [{ value: (await user.json()).id }] },
  });
  expect(directoryGroup.status()).toBe(201);
  await idp.dispose();

  // it shows on the page (searching asks the server again), giving nothing until it is mapped
  await typeInto(page, page.getByTestId('scim-directory-group-filter'), suffix);
  await idle(page);
  // Flutter merges a card's text into its accessible name
  const card = (text: string) => page.getByRole('group', { name: new RegExp(`^Directory groups .*${text}`) });
  await expect(card(`Pastry Team ${suffix} 1 member Not mapped: gives no access`)).toBeVisible();
  expect(await mr.groupMemberEmails(bakersId)).toEqual([]);

  // map it: the superuser group can't be ticked while its switch is off
  await page.getByTestId(`scim-directory-group-map-Pastry Team ${suffix}`).click();
  await expect(page.getByRole('checkbox', { name: /Needs scim.mapping.allow-superuser to be on/ })).toBeDisabled();
  await typeInto(page, page.getByTestId('scim-mapping-filter'), `Bakers ${suffix}`);
  const choice = page.getByTestId(`scim-mapping-${seeded.portfolio.name}-Bakers ${suffix}`);
  await choice.click();
  await expect(choice).toBeChecked();
  await page.getByTestId('scim-mapping-save').click();
  await idle(page);

  const mapped = page.getByRole('group', { name: /^Directory groups/ })
    .getByText(`${seeded.portfolio.name}: Bakers ${suffix}`, { exact: true });
  await expect(mapped).toBeVisible();
  // a mapping is shown, not something to tick
  await expect(mapped).not.toHaveRole('checkbox');
  await expect.poll(() => mr.groupMemberEmails(bakersId)).toEqual([`kornaphat.${suffix}@omuandco.example`]);
}

test('a superuser turns SCIM on, makes a token, and maps a directory group the identity provider pushes',
  async ({ page, baseURL }) => {
    const suffix = uniqueSuffix();
    const tokenName = `${TOKEN_PREFIX}${suffix}`;
    const bakers = await mr.createGroup(seeded.portfolio.id, `Bakers ${suffix}`);
    // put back as they were afterwards
    const before = await (await mr.send('GET', '/scim/config')).json();
    // at most two tokens may be active: take away any an earlier run of this test left, and no one else's
    await revokeOurTokens();
    const others = (await (await mr.send('GET', '/scim/config')).json()).tokens.length;
    expect(others, 'this test needs room for one SCIM token: revoke one of the two this installation has').toBeLessThan(2);
    await setScimSettings({ 'scim.enabled': false, 'scim.mapping.allow-superuser': false });
    try {
      await provision(page, baseURL!, suffix, tokenName, bakers.id);
    } finally {
      await revokeOurTokens();
      await setScimSettings({
        'scim.enabled': before.enabled, 'scim.mapping.allow-superuser': before.allowSuperuserMapping,
      });
    }
  });


test('someone who is not a superuser has no SCIM page, and the server refuses them', async ({ page, baseURL }) => {
  const admins = await mr.portfolioAdminGroup(seeded.portfolio.id);
  const person = await mr.createPerson(`Lingling Kwong ${uniqueSuffix()}`, [admins.id]);

  await signIn(page, person);
  // the menu has loaded (a portfolio admin has no site settings in it)
  await expect(siteMenuOption(page, 'Groups')).toBeVisible();
  await expect(siteMenuOption(page, 'User provisioning')).toHaveCount(0);

  const asThem = await MrApi.connectAs(baseURL!, person);
  expect((await asThem.send('GET', '/scim/config')).status()).toBe(403);
  expect((await asThem.send('GET', '/scim/directory-groups')).status()).toBe(403);
  await asThem.dispose();
});
