import { APIRequestContext, expect, Page, request, test } from '@playwright/test';
import { createHash, randomBytes } from 'crypto';
import { createServer } from 'http';
import { AddressInfo } from 'net';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, pickFromMenu, signIn } from './support/admin';

/**
 * Connecting AI assistants through MCP: a superuser chooses who may connect and how much their assistants may do, a
 * person connects one through the server's own sign-in and consent pages and then sees and disconnects it in the Admin
 * UI, and a superuser sees everyone's connections. Someone who isn't a superuser has neither the settings nor everyone's
 * connections, and the server refuses them too.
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

/** Sets the MCP System Config settings through the API, so a test starts from a known state. */
async function setMcpSettings(values: Record<string, unknown>) {
  const stored = await (await mr.send('GET', '/system-api?filters=mcp.')).json();
  const versions: Record<string, number> =
    Object.fromEntries(stored.configs.map((c: { key: string; version: number }) => [c.key, c.version]));
  const response = await mr.send('POST', '/system-api', {
    configs: Object.entries(values).map(([key, value]) => ({ key, value, version: versions[key] ?? -1 })),
  });
  expect(response.ok(), `saving ${Object.keys(values)}: ${response.status()}`).toBeTruthy();
}

async function mcpSetting(key: string) {
  const stored = await (await mr.send('GET', '/system-api?filters=mcp.')).json();
  return stored.configs.find((c: { key: string }) => c.key === key)?.value;
}

/** The site settings in the menu on the left, below the portfolio's. */
function siteMenuOption(page: Page, name: string) {
  return page.getByRole('group').getByRole('button', { name, exact: true });
}

async function portfolioAdmin(name: string): Promise<Person> {
  const admins = await mr.portfolioAdminGroup(seeded.portfolio.id);
  return mr.createPerson(name, [admins.id]);
}

/**
 * Connects an AI assistant called [clientName] as [person], the way an assistant does: it registers, then sends the
 * person's browser to the server's sign-in and consent pages, and swaps the code it gets back for tokens. The browser
 * part is done in [page], so it is in the recording.
 */
async function connectAssistant(page: Page, baseURL: string, person: Person, clientName: string,
  access: 'Read only' | 'Read and change') {
  // the assistant listens on the loopback address for the browser to come back with the code
  let returned: URL | undefined;
  const listener = createServer((req, res) => {
    // the browser asks for a favicon too, which has no code
    if (req.url!.startsWith('/callback')) returned = new URL(req.url!, 'http://127.0.0.1');
    res.writeHead(200, { 'Content-Type': 'text/html' });
    res.end(`<h1>${clientName} is connected</h1><p>You can close this window.</p>`);
  });
  await new Promise<void>((resolve) => listener.listen(0, '127.0.0.1', resolve));
  const callback = `http://127.0.0.1:${(listener.address() as AddressInfo).port}/callback`;

  const anonymous = await request.newContext({ baseURL });
  const registered = await anonymous.post('/mcp/oauth/register', {
    data: { client_name: clientName, redirect_uris: ['http://127.0.0.1/callback'], token_endpoint_auth_method: 'none' },
  });
  expect(registered.status()).toBe(201);
  const clientId = (await registered.json()).client_id;

  const verifier = randomBytes(48).toString('base64url');
  const challenge = createHash('sha256').update(verifier).digest('base64url');
  const authorize = new URLSearchParams({
    response_type: 'code', client_id: clientId, redirect_uri: callback, code_challenge: challenge,
    code_challenge_method: 'S256', scope: 'mcp:read mcp:full', state: 'tofu', resource: `${baseURL}/mcp`,
  });

  await page.goto(`/mcp/oauth/authorize?${authorize}`);
  await expect(page.getByRole('heading', { name: 'Connect an AI assistant to FeatureHub' })).toBeVisible();
  await expect(page.getByText(clientName)).toBeVisible();
  await page.getByLabel('Email').fill(person.email);
  await page.getByLabel('Password').fill(person.password);
  await page.getByRole('button', { name: 'Sign in' }).click();

  await expect(page.getByRole('heading', { name: 'Allow this AI assistant?' })).toBeVisible();
  await page.getByLabel(access).check();
  await page.getByRole('button', { name: 'Allow' }).click();
  await expect(page.getByRole('heading', { name: `${clientName} is connected` })).toBeVisible();
  listener.close();

  expect(returned?.searchParams.get('state')).toBe('tofu');
  const tokens = await anonymous.post('/mcp/oauth/token', {
    form: { grant_type: 'authorization_code', code: returned!.searchParams.get('code')!, redirect_uri: callback,
      client_id: clientId, code_verifier: verifier, resource: `${baseURL}/mcp` },
  });
  expect(tokens.status()).toBe(200);
  const accessToken = (await tokens.json()).access_token as string;
  await anonymous.dispose();
  return accessToken;
}

/** Whether the MCP endpoint still answers to [token]. */
async function mcpStatus(baseURL: string, token: string) {
  const assistant: APIRequestContext = await request.newContext({
    baseURL, extraHTTPHeaders: {
      Authorization: `Bearer ${token}`, Accept: 'application/json, text/event-stream',
      'MCP-Protocol-Version': '2025-11-25',
    },
  });
  const status = (await assistant.post('/mcp', { data: { jsonrpc: '2.0', id: 1, method: 'ping' } })).status();
  await assistant.dispose();
  return status;
}

test('a superuser lets the members of chosen groups connect AI assistants, and how much each group\'s may do',
  async ({ page }) => {
    const suffix = uniqueSuffix();
    const bakers = await mr.createGroup(seeded.portfolio.id, `Kwong Pastry Bakers ${suffix}`);
    await setMcpSettings({ 'mcp.access': 'NONE' });
    expect((await mr.send('PUT', '/mcp/access-groups', [])).ok()).toBeTruthy();

    await signIn(page);
    await siteMenuOption(page, 'System Config').click();
    await idle(page);
    // a section is named by its subtitle; click by its chevron, as its title is selectable text that keeps the click
    await page.getByRole('group', { name: 'Who may connect AI assistants, which ones, and what they may change' })
      .click({ position: { x: 30, y: 32 } });

    await choose(page, 'mcp-access', 'Members of chosen groups');
    await choose(page, 'mcp-production-writes', 'Ask the person each time');
    await page.getByTestId('mcp-settings-save').click();
    await expect.poll(() => mcpSetting('mcp.access')).toBe('GROUPS');
    expect(await mcpSetting('mcp.production-writes')).toBe('CONFIRM');

    // nobody is chosen yet, so nobody may connect
    await expect(page.getByTestId('mcp-groups-save')).toBeDisabled();
    await pickFromMenu(page, page.getByTestId('mcp-group-add-choice'),
      `${seeded.portfolio.name}: Kwong Pastry Bakers ${suffix}`);
    await choose(page, 'mcp-group-add-scope', 'Read and change');
    await page.getByTestId('mcp-group-add').click();
    await expect(page.getByTestId(`mcp-group-scope-${bakers.id}`)).toContainText('Read and change');
    await page.getByTestId('mcp-groups-save').click();
    await expect(page.getByText('Groups that may connect AI assistants saved').first()).toBeVisible();

    await expect.poll(async () => (await (await mr.send('GET', '/mcp/access-groups')).json())
      .map((g: { groupId: string; maxScope: string }) => `${g.groupId} ${g.maxScope}`)).toEqual([`${bakers.id} full`]);
  });

test('a person connects an AI assistant, sees it with the access they gave it, and disconnects it',
  async ({ page, baseURL }) => {
    await setMcpSettings({ 'mcp.access': 'EVERYONE' });
    const person = await portfolioAdmin(`Orm Kornaphat ${uniqueSuffix()}`);
    const assistant = `Chago CLI ${uniqueSuffix()}`;
    const token = await connectAssistant(page, baseURL!, person, assistant, 'Read only');
    expect(await mcpStatus(baseURL!, token)).toBe(200);

    await signIn(page, person);
    await page.getByTestId('profile-menu').click();
    await page.getByRole('menuitem', { name: 'AI assistants' }).click();
    await idle(page);
    await expect(page.getByTestId('mcp-address')).toBeVisible();
    const row = page.getByRole('row').filter({ hasText: assistant });
    await expect(row).toContainText('Read only');

    await row.getByRole('button', { name: `Disconnect ${assistant}?` }).click();
    await page.getByTestId('mcp-disconnect-confirm').click();
    await expect(page.getByText('Disconnected', { exact: true }).first()).toBeVisible();
    await expect(row).toContainText(/Ended .*: disconnected/);
    // the assistant is refused from its next request
    await expect.poll(() => mcpStatus(baseURL!, token)).toBe(401);
  });

test('a superuser sees everyone\'s AI assistants, whose each is, and can disconnect one', async ({ page, baseURL }) => {
  await setMcpSettings({ 'mcp.access': 'EVERYONE' });
  const person = await portfolioAdmin(`Lingling Kwong ${uniqueSuffix()}`);
  const assistant = `Juad Desktop ${uniqueSuffix()}`;
  const token = await connectAssistant(page, baseURL!, person, assistant, 'Read and change');

  await signIn(page);
  await siteMenuOption(page, 'AI assistant connections').click();
  await idle(page);
  const row = page.getByRole('row').filter({ hasText: assistant });
  await expect(row).toContainText(person.name);
  await expect(row).toContainText('Read and change');

  await row.getByRole('button', { name: `Disconnect ${assistant}?` }).click();
  await page.getByTestId('mcp-disconnect-confirm').click();
  await expect(page.getByText('Disconnected', { exact: true }).first()).toBeVisible();
  await expect.poll(() => mcpStatus(baseURL!, token)).toBe(401);
});

test('someone who is not a superuser has no MCP settings or everyone\'s connections, and the server refuses them',
  async ({ page, baseURL }) => {
    const person = await portfolioAdmin(`Sirilak ${uniqueSuffix()}`);
    await signIn(page, person);
    // the menu has loaded (a portfolio admin has no site settings in it)
    await expect(siteMenuOption(page, 'Groups')).toBeVisible();
    await expect(siteMenuOption(page, 'System Config')).toHaveCount(0);
    await expect(siteMenuOption(page, 'AI assistant connections')).toHaveCount(0);

    const asThem = await MrApi.connectAs(baseURL!, person);
    expect((await asThem.send('GET', '/mcp/sessions/all')).status()).toBe(403);
    expect((await asThem.send('GET', '/mcp/access-groups')).status()).toBe(403);
    expect((await asThem.send('PUT', '/mcp/access-groups', [])).status()).toBe(403);
    // their own connections are theirs to see
    expect((await asThem.send('GET', '/mcp/sessions')).status()).toBe(200);
    await asThem.dispose();
  });
