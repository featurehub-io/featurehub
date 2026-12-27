import { expect, Locator, Page, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, menuOption, selectPortfolio, signIn, useClipboard } from './support/admin';

/**
 * The API Keys page: what it loads, what each copy button copies, how its columns line up, and that someone sees only
 * the keys of the environments they can see. A service account has READ in production, and READ and CHANGE_VALUE in a
 * second environment, isaan.
 */

let mr: MrApi;
let seeded: Seeded;
let isaan: { id: string; name: string };

test.beforeEach(async ({ context }) => {
  await useClipboard(context);
});

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
  isaan = await mr.createEnvironment(seeded.application.id, 'isaan');
  const serviceAccount = await (await mr.send('GET', `/service-account/${seeded.serviceAccount.id}?includePermissions=true`)).json();
  const response = await mr.send('PUT', `/portfolio/${seeded.portfolio.id}/service-account`, {
    ...serviceAccount,
    permissions: [
      { environmentId: seeded.environment.id, permissions: ['READ'] },
      { environmentId: isaan.id, permissions: ['READ', 'CHANGE_VALUE'] },
    ],
  });
  expect(response.ok(), `give the service account access: ${response.status()}`).toBeTruthy();
});

test.afterAll(async () => {
  await mr?.dispose();
});

interface ApiKeys {
  serviceAccounts: Array<{ name: string; permissions: Array<{ environmentId: string; permissions: string[];
    sdkUrlClientEval?: string; sdkUrlServerEval?: string }> }>;
  config: Record<string, unknown>;
}

/** The API Keys page of the seeded application, and what the page loaded from the server. */
async function openApiKeys(page: Page, as?: Person): Promise<ApiKeys> {
  await signIn(page, as);
  await selectPortfolio(page, seeded.portfolio.name);
  // listening before the page opens: its only application is already selected, so opening it is what loads them
  const loaded = page.waitForResponse(r => r.url().includes(`/mr-api/portfolio/${seeded.portfolio.id}/api-keys?`)
    && r.url().includes(`applicationId=${seeded.application.id}`));
  await menuOption(page, 'apiKeys').click();
  await idle(page);
  await choose(page, 'application-selector', seeded.application.name);
  const response = await loaded;
  expect(response.status()).toBe(200);
  await idle(page);
  return response.json();
}

/**
 * The row of the seeded service account: a group named by everything in it, which starts with the service account's
 * name, unless a key is unavailable, when the message saying so comes first.
 */
function serviceAccountRow(page: Page): Locator {
  return page.getByRole('group', { name: new RegExp(`(^| )${seeded.serviceAccount.name} `) });
}

const unavailable = 'API Key is unavailable because your current permissions for this environment are lower level';

/** The keys a service account has in [environmentId], as the server gave them. */
function keysIn(apiKeys: ApiKeys, environmentId: string) {
  const sa = apiKeys.serviceAccounts.find(s => s.name === seeded.serviceAccount.name);
  return sa?.permissions.find(p => p.environmentId === environmentId);
}

test('the page loads the service accounts with their keys, and each copy button copies its key', async ({ page }) => {
  const apiKeys = await openApiKeys(page);

  expect(apiKeys.config).toEqual({});
  const production = keysIn(apiKeys, seeded.environment.id)!;
  const isaanKeys = keysIn(apiKeys, isaan.id)!;
  expect(production.permissions).toEqual(['READ']);
  expect(isaanKeys.permissions.sort()).toEqual(['CHANGE_VALUE', 'READ']);

  const row = serviceAccountRow(page);
  // everything is available to the superuser
  await expect(row).toHaveAccessibleName(
    `${seeded.serviceAccount.name} READ Client eval API Key Server eval API Key READ, CHANGE_VALUE Client eval API Key Server eval API Key`);

  // each key is a button named by the key; a client evaluated key is the one with a *
  for (const key of [production.sdkUrlClientEval!, production.sdkUrlServerEval!,
    isaanKeys.sdkUrlClientEval!, isaanKeys.sdkUrlServerEval!]) {
    await row.getByRole('button', { name: key, exact: true }).click();
    await expect.poll(() => page.evaluate(() => navigator.clipboard.readText())).toBe(key);
  }
  expect(production.sdkUrlClientEval).toContain('*');
  expect(production.sdkUrlServerEval).not.toContain('*');
});

test('each heading is over its column, and each environment has its own line', async ({ page }) => {
  const apiKeys = await openApiKeys(page);
  const production = keysIn(apiKeys, seeded.environment.id)!;
  const isaanKeys = keysIn(apiKeys, isaan.id)!;

  const content = page.getByRole('group').filter({ has: page.getByText('Client & Server API Keys', { exact: true }) })
    .last();
  const heading = async (name: string) => (await content.getByText(name, { exact: true }).boundingBox())!;
  const name = await heading('Service account name');
  const environments = await heading('Environments');
  const permissions = await heading('Permissions');
  const keys = await heading('Client & Server API Keys');

  // the headings, on one line, in order
  for (const h of [environments, permissions, keys]) {
    expect(Math.abs(h.y - name.y)).toBeLessThan(2);
  }
  expect(name.x).toBeLessThan(environments.x);
  expect(environments.x).toBeLessThan(permissions.x);
  expect(permissions.x).toBeLessThan(keys.x);

  const row = serviceAccountRow(page);

  // each environment's name starts under the Environments heading (a few pixels in, inside the card), production's
  // line above isaan's
  const productionName = (await row.getByText(seeded.environment.name, { exact: true }).boundingBox())!;
  const isaanName = (await row.getByText(isaan.name, { exact: true }).boundingBox())!;
  for (const n of [productionName, isaanName]) {
    expect(n.x - environments.x).toBeGreaterThanOrEqual(0);
    expect(n.x - environments.x).toBeLessThan(30);
  }
  expect(isaanName.y).toBeGreaterThan(productionName.y + productionName.height / 2);

  const button = async (key: string) => (await row.getByRole('button', { name: key, exact: true }).boundingBox())!;
  const productionClient = await button(production.sdkUrlClientEval!);
  const productionServer = await button(production.sdkUrlServerEval!);
  const isaanClient = await button(isaanKeys.sdkUrlClientEval!);
  const isaanServer = await button(isaanKeys.sdkUrlServerEval!);

  // the copy buttons are under the keys heading (its cells start a few pixels to its left, inside the card), with
  // the server key after the client one, and each environment on a line of its own below the headings
  for (const b of [productionClient, productionServer, isaanClient, isaanServer]) {
    expect(b.x).toBeGreaterThan(keys.x - 30);
    expect(b.y).toBeGreaterThan(keys.y + keys.height);
  }
  expect(productionServer.x).toBeGreaterThan(productionClient.x);
  expect(Math.abs(productionServer.y - productionClient.y)).toBeLessThan(2);
  expect(Math.abs(isaanClient.x - productionClient.x)).toBeLessThan(2);
  expect(isaanClient.y).toBeGreaterThan(productionClient.y + productionClient.height / 2);
});

test('someone sees only the keys of the environments they can read', async ({ page, baseURL }) => {
  const group = await mr.createGroup(seeded.portfolio.id, `Omu and Co keys ${uniqueSuffix()}`);
  await mr.setGroupRoles(seeded.portfolio.id, group.id, { environments: { [seeded.environment.id]: ['READ'] } });
  const person = await mr.createPerson(`Kornaphat keys ${uniqueSuffix()}`, [group.id]);

  const apiKeys = await openApiKeys(page, person);

  const production = keysIn(apiKeys, seeded.environment.id);
  expect(production?.sdkUrlClientEval).toBeTruthy();
  expect(production?.sdkUrlServerEval).toBeTruthy();
  expect(keysIn(apiKeys, isaan.id)?.sdkUrlClientEval).toBeFalsy();
  expect(keysIn(apiKeys, isaan.id)?.sdkUrlServerEval).toBeFalsy();

  const row = serviceAccountRow(page);
  await expect(row.getByRole('button', { name: production!.sdkUrlClientEval!, exact: true })).toBeVisible();
  await expect(row.getByRole('button', { name: production!.sdkUrlServerEval!, exact: true })).toBeVisible();
  await expect(row.getByRole('button')).toHaveCount(2);
  await expect(row).toHaveAccessibleName(new RegExp(`^${unavailable} `));

  // and the server gives them nothing more when asked directly
  const asPerson = await MrApi.connectAs(baseURL!, person);
  try {
    const direct: ApiKeys = await (await asPerson.send('GET',
      `/portfolio/${seeded.portfolio.id}/api-keys?applicationId=${seeded.application.id}&includePermissions=true&includeSdkUrls=true`))
      .json();
    expect(keysIn(direct, isaan.id)?.sdkUrlClientEval).toBeFalsy();
    expect(keysIn(direct, isaan.id)?.sdkUrlServerEval).toBeFalsy();
    expect(keysIn(direct, seeded.environment.id)?.sdkUrlServerEval).toBe(production!.sdkUrlServerEval);
  } finally {
    await asPerson.dispose();
  }
});

test('someone who can read no environment sees no keys, whichever way the server is asked', async ({ page, baseURL }) => {
  const group = await mr.createGroup(seeded.portfolio.id, `Omu and Co no roles ${uniqueSuffix()}`);
  const person = await mr.createPerson(`Orm no roles ${uniqueSuffix()}`, [group.id]);

  const asPerson = await MrApi.connectAs(baseURL!, person);
  try {
    for (const operation of ['api-keys', 'service-account']) {
      for (const application of ['', `&applicationId=${seeded.application.id}`]) {
        const response = await asPerson.send('GET',
          `/portfolio/${seeded.portfolio.id}/${operation}?includePermissions=true&includeSdkUrls=true${application}`);
        expect(response.status()).toBe(200);
        const body = await response.text();
        expect(body).toContain(seeded.serviceAccount.name);
        expect(body, `${operation}${application}`).not.toMatch(/sdkUrl(Client|Server)Eval":"/);
      }
    }
  } finally {
    await asPerson.dispose();
  }

  // the page still opens for them
  await signIn(page, person);
  await menuOption(page, 'apiKeys').click();
  await idle(page);
  await expect(page.getByRole('button', { name: 'API Keys Documentation' })).toBeVisible();
});

test('someone outside the portfolio is refused its service accounts', async ({ baseURL }) => {
  const other = await mr.seedApplicationWithServiceAccount('API keys outsider');
  const group = await mr.createGroup(other.portfolio.id, `Fwend ${uniqueSuffix()}`);
  const person = await mr.createPerson(`Fiona outside ${uniqueSuffix()}`, [group.id]);

  const asPerson = await MrApi.connectAs(baseURL!, person);
  try {
    for (const operation of ['api-keys', 'service-account']) {
      expect((await asPerson.send('GET', `/portfolio/${seeded.portfolio.id}/${operation}`)).status()).toBe(403);
      expect((await asPerson.send('GET', `/portfolio/${other.portfolio.id}/${operation}`)).status()).toBe(200);
    }
  } finally {
    await asPerson.dispose();
  }
});
