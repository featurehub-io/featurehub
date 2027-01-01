import { APIRequestContext, expect, Page, request, test } from '@playwright/test';
import { createHash, randomBytes } from 'crypto';
import { createServer } from 'http';
import { AddressInfo } from 'net';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, pickFromMenu, scrollTo, signIn } from './support/admin';
import { skipWithToken } from './support/token';

skipWithToken('chooses who may connect AI agents, for everyone, and FEATUREHUB_TOKEN is set');

/**
 * Connecting AI agents through MCP: a superuser chooses who may connect and how much their agents may do, a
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

// however a test ended: a skill left off would hide its tools from every test after it
test.afterEach(async () => {
  await setMcpSettings(allSkills(true));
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

/** Opens the AI agents' settings in System Configuration, as a superuser. */
async function openMcpSettings(page: Page) {
  await signIn(page);
  await siteMenuOption(page, 'System Config').click();
  await idle(page);
  // a section is named by its subtitle; click by its chevron, as its title is selectable text that keeps the click
  await page.getByRole('group', { name: 'Who may connect AI agents, which ones, and what they may do' })
    .click({ position: { x: 30, y: 32 } });
  await idle(page);
}

/** Scrolls to the control called [testId] and clicks it. */
async function press(page: Page, testId: string) {
  await scrollTo(page, page.getByTestId(testId));
  await page.getByTestId(testId).click();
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
 * Connects an AI agent called [clientName] as [person], the way an agent does: it registers, then sends the
 * person's browser to the server's sign-in and consent pages, and swaps the code it gets back for tokens. The browser
 * part is done in [page], so it is in the recording.
 */
async function connectAgent(page: Page, baseURL: string, person: Person, clientName: string,
  access: 'Read only' | 'Read and change') {
  // the agent listens on the loopback address for the browser to come back with the code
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
  await expect(page.getByRole('heading', { name: 'Connect an AI agent to FeatureHub' })).toBeVisible();
  await expect(page.getByText(clientName)).toBeVisible();
  await page.getByLabel('Email').fill(person.email);
  await page.getByLabel('Password').fill(person.password);
  await page.getByRole('button', { name: 'Sign in' }).click();

  await expect(page.getByRole('heading', { name: 'Allow this AI agent?' })).toBeVisible();
  await expectBesideItsText(page, access);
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

/** Checks the radio button labelled [choice] is level with the first line of its text, not above it. */
async function expectBesideItsText(page: Page, choice: string) {
  const [button, line] = await page.getByLabel(choice).evaluate((radio: HTMLInputElement) => {
    const middle = (box: DOMRect) => box.top + box.height / 2;
    const text = document.createRange();
    text.selectNodeContents(radio.labels![0]);
    return [middle(radio.getBoundingClientRect()), middle(text.getClientRects()[0])];
  });
  expect(Math.abs(button - line), `${choice}: the button's middle is at ${button}, its first line's at ${line}`)
    .toBeLessThan(4);
}

/** Whether the MCP endpoint still answers to [token]. */
async function mcpStatus(baseURL: string, token: string) {
  const agent: APIRequestContext = await request.newContext({
    baseURL, extraHTTPHeaders: {
      Authorization: `Bearer ${token}`, Accept: 'application/json, text/event-stream',
      'MCP-Protocol-Version': '2025-11-25',
    },
  });
  const status = (await agent.post('/mcp', { data: { jsonrpc: '2.0', id: 1, method: 'ping' } })).status();
  await agent.dispose();
  return status;
}

/** The names of the tools the MCP endpoint offers to [token]. */
async function mcpTools(baseURL: string, token: string): Promise<string[]> {
  const agent = await request.newContext({
    baseURL, extraHTTPHeaders: {
      Authorization: `Bearer ${token}`, Accept: 'application/json, text/event-stream',
      'MCP-Protocol-Version': '2025-11-25',
    },
  });
  const listed = await (await agent.post('/mcp', { data: { jsonrpc: '2.0', id: 1, method: 'tools/list' } })).json();
  await agent.dispose();
  return listed.result.tools.map((t: { name: string }) => t.name);
}

const skills = ['feature-values', 'strategy-values', 'retire-features', 'create-features', 'feature-details'];
const allSkills = (on: boolean) => Object.fromEntries(skills.map((s) => [`mcp.skills.${s}`, on]));

test('a superuser lets the members of chosen groups connect AI agents, and how much each group\'s may do',
  async ({ page }) => {
    const suffix = uniqueSuffix();
    const bakers = await mr.createGroup(seeded.portfolio.id, `Bakers ${suffix}`);
    await setMcpSettings({ 'mcp.access': 'NONE' });
    expect((await mr.send('PUT', '/mcp/access-groups', [])).ok()).toBeTruthy();

    await openMcpSettings(page);
    // while nobody may connect, there is nothing else to set
    await expect(page.getByTestId('mcp-access-NONE')).toBeVisible();
    await expect(page.getByTestId('mcp-skills-all-changes')).toHaveCount(0);

    await press(page, 'mcp-access-GROUPS');
    await expect(page.getByText('No groups are chosen, so nobody can connect.')).toBeVisible();
    await pickFromMenu(page, page.getByTestId('mcp-group-add'), `${seeded.portfolio.name}: Bakers ${suffix}`);
    await expect(page.getByTestId(`mcp-group-scope-${bakers.id}`)).toContainText('Read only');
    await choose(page, `mcp-group-scope-${bakers.id}`, 'Read and change');

    // one button saves the settings and the groups
    await press(page, 'mcp-settings-save');
    await expect.poll(() => mcpSetting('mcp.access')).toBe('GROUPS');

    await expect.poll(async () => (await (await mr.send('GET', '/mcp/access-groups')).json())
      .map((g: { groupId: string; maxScope: string }) => `${g.groupId} ${g.maxScope}`)).toEqual([`${bakers.id} full`]);
  });

test('a superuser chooses which changes agents can make, which reaches one already connected',
  async ({ page, baseURL }) => {
    await setMcpSettings({ 'mcp.access': 'EVERYONE', ...allSkills(true) });
    const person = await portfolioAdmin(`Kwong ${uniqueSuffix()}`);
    const token = await connectAgent(page, baseURL!, person, `Fiona Desktop ${uniqueSuffix()}`, 'Read and change');
    expect(await mcpTools(baseURL!, token)).toEqual(expect.arrayContaining(['create_feature', 'retire_feature']));

    await openMcpSettings(page);
    await press(page, 'mcp-skills-create-features');
    await expect(page.getByTestId('mcp-skills-create-features')).not.toBeChecked();
    await press(page, 'mcp-settings-save');
    await expect.poll(() => mcpSetting('mcp.skills.create-features')).toBe(false);
    await expect.poll(() => mcpTools(baseURL!, token)).not.toContain('create_feature');
    expect(await mcpTools(baseURL!, token)).toContain('retire_feature');

    // some are on: the first press turns the rest on, and the second turns them all off
    await press(page, 'mcp-skills-all-changes');
    await expect(page.getByTestId('mcp-skills-create-features')).toBeChecked();
    await press(page, 'mcp-skills-all-changes');
    await press(page, 'mcp-settings-save');
    await expect.poll(async () => (await mcpTools(baseURL!, token)).filter((t) => !/^(get|list)_/.test(t))).toEqual([]);
    expect(await mcpTools(baseURL!, token)).toContain('get_feature_value');
  });

test('a person connects an AI agent, sees it with the access they gave it, and disconnects it',
  async ({ page, baseURL }) => {
    await setMcpSettings({ 'mcp.access': 'EVERYONE' });
    const person = await portfolioAdmin(`Orm Kornaphat ${uniqueSuffix()}`);
    const agent = `Chago CLI ${uniqueSuffix()}`;
    const token = await connectAgent(page, baseURL!, person, agent, 'Read only');
    expect(await mcpStatus(baseURL!, token)).toBe(200);

    await signIn(page, person);
    await page.getByTestId('profile-menu').click();
    await page.getByRole('menuitem', { name: 'AI agents' }).click();
    await idle(page);
    await expect(page.getByTestId('mcp-address')).toBeVisible();
    const row = page.getByRole('row').filter({ hasText: agent });
    await expect(row).toContainText('Read only');

    await row.getByRole('button', { name: `Disconnect ${agent}?` }).click();
    await page.getByTestId('mcp-disconnect-confirm').click();
    await expect(page.getByText('Disconnected', { exact: true }).first()).toBeVisible();
    await expect(row).toContainText(/Ended .*: disconnected/);
    // the agent is refused from its next request
    await expect.poll(() => mcpStatus(baseURL!, token)).toBe(401);
  });

test('a superuser sees everyone\'s AI agents, whose each is, and can disconnect one', async ({ page, baseURL }) => {
  await setMcpSettings({ 'mcp.access': 'EVERYONE' });
  const person = await portfolioAdmin(`Lingling Kwong ${uniqueSuffix()}`);
  const agent = `Juad Desktop ${uniqueSuffix()}`;
  const token = await connectAgent(page, baseURL!, person, agent, 'Read and change');

  await signIn(page);
  await siteMenuOption(page, 'AI agent connections').click();
  await idle(page);
  const row = page.getByRole('row').filter({ hasText: agent });
  await expect(row).toContainText(person.name);
  await expect(row).toContainText('Read and change');

  await row.getByRole('button', { name: `Disconnect ${agent}?` }).click();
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
    await expect(siteMenuOption(page, 'AI agent connections')).toHaveCount(0);

    const asThem = await MrApi.connectAs(baseURL!, person);
    expect((await asThem.send('GET', '/mcp/sessions/all')).status()).toBe(403);
    expect((await asThem.send('GET', '/mcp/access-groups')).status()).toBe(403);
    expect((await asThem.send('PUT', '/mcp/access-groups', [])).status()).toBe(403);
    // their own connections are theirs to see
    expect((await asThem.send('GET', '/mcp/sessions')).status()).toBe(200);
    await asThem.dispose();
  });
