import { expect, Locator, Page, request, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { choose, contrastOf, findOnPages, fromProfileMenu, idle, signedIn, signIn, typeInto, useClipboard } from './support/admin';

/**
 * Personal access tokens: someone makes one for themselves, uses it against the MR API, and revokes it; the scopes they
 * tick decide what it can do; and a superuser revokes someone else's.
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

/**
 * Presses [key], then waits two frames: Flutter moves the browser's focus to the control it focused a frame later, so
 * document.activeElement read straight away is often still the one before.
 */
async function press(page: Page, key: string) {
  await page.keyboard.press(key);
  await page.evaluate(() => new Promise(done => requestAnimationFrame(() => requestAnimationFrame(done))));
}

test('the access tokens page can be reached with the keyboard alone', async ({ page }) => {
  await signIn(page, await portfolioAdmin());
  // the page is still loading after sign in, and a control rebuilt meanwhile loses the focus Tab gave it
  await idle(page);
  const focusedId = () => page.evaluate(() => document.activeElement?.getAttribute('flt-semantics-identifier'));
  for (let presses = 0; presses < 40 && await focusedId() !== 'profile-menu'; presses++) {
    await press(page, 'Tab');
  }
  expect(await focusedId(), 'Tab reaches the profile menu').toBe('profile-menu');
  await press(page, 'Enter');
  await expect(page.getByRole('menuitem', { name: 'Access tokens' })).toBeVisible();
  // Tab moves into an open menu in the Admin UI (the arrow keys don't)
  await expect.poll(async () => {
    await press(page, 'Tab');
    return focusedId();
  }, { intervals: [200] }).toBe('profile-menu-access-tokens');
  await press(page, 'Enter');
  await idle(page);
  await expect(page.getByTestId('access-token-new')).toBeVisible();
});

/** The least contrast for text, and for a button or an icon: the Admin UI's blue with white on it is 4.2 in light and dark. */
const forText = 4.5;
const forButtons = 3;

/** Checks each of [texts] can be read, by its contrast with what is behind it. */
async function expectReadable(page: Page, texts: Record<string, Locator>, least = forText) {
  for (const [what, text] of Object.entries(texts)) {
    // tried again until it is, as the theme fades from one to the other and dialogs fade in
    await expect(async () => {
      expect(await contrastOf(page, text.first()), `${what} can be read`).toBeGreaterThanOrEqual(least);
    }).toPass({ timeout: 10_000 });
  }
}

const scopes =
  ['read', 'feature-values', 'features', 'group-management', 'group-members', 'portfolios-applications', 'full'];

/** Checks exactly [ticked] are ticked, out of every scope the create dialog offers. */
async function expectTicked(page: Page, ticked: string[]) {
  for (const scope of scopes) {
    await expect(page.getByTestId(`access-token-scope-${scope}`), `${scope} is ticked`)
      .toBeChecked({ checked: ticked.includes(scope) });
  }
}

const presets = ['readOnly', 'features', 'limited', 'full'];

/** Checks [chosen] is the preset shown as chosen in the create dialog, and no other. */
async function expectPreset(page: Page, chosen: string) {
  for (const preset of presets) {
    await expect(page.getByTestId(`access-token-preset-${preset}`), `${preset} is the chosen preset`)
      .toBeChecked({ checked: preset === chosen });
  }
}

/** Creates the token in the open dialog, called [name], and gives its value, taken with the copy button. */
async function createAndCopy(page: Page, name: string): Promise<string> {
  await typeInto(page, page.getByRole('textbox', { name: 'Token name' }), name);
  await page.getByTestId('access-token-create').click();
  await page.getByRole('button', { name: 'Copy access token to clipboard' }).click();
  const token = await page.evaluate(() => navigator.clipboard.readText());
  await page.getByTestId('access-token-reveal-close').click();
  await expect(page.getByTestId('access-token-reveal-close')).toHaveCount(0);
  return token;
}

/** A time as the Admin UI shows it: yyyy-MM-dd HH:mm, in this machine's time zone. */
function shown(time: Date): string {
  const two = (n: number) => `${n}`.padStart(2, '0');
  return `${time.getFullYear()}-${two(time.getMonth() + 1)}-${two(time.getDate())} ` +
    `${two(time.getHours())}:${two(time.getMinutes())}`;
}

test('a portfolio admin makes a read only token that expires when they choose, uses it, and revokes it, in dark mode',
  async ({ page, context, baseURL }) => {
    const person = await portfolioAdmin();
    const name = `chago laptop ${uniqueSuffix()}`;
    await useClipboard(context);
    await signIn(page, person);
    await openAccessTokens(page);

    const introduction = page.getByText('Personal access tokens let a script');
    const lightIntroduction = await introduction.first().screenshot();
    await fromProfileMenu(page, 'Dark mode');
    await signedIn(page).click();
    await expect(page.getByRole('menuitem', { name: 'Light mode' })).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(page.getByRole('menuitem', { name: 'Light mode' })).toHaveCount(0);
    expect(await introduction.first().screenshot()).not.toEqual(lightIntroduction);
    await expectReadable(page, {
      'the introduction': introduction,
      'the empty list': page.getByText('You have no access tokens.'),
    });
    await expectReadable(page, { 'the create button': page.getByTestId('access-token-new') }, forButtons);

    await page.getByTestId('access-token-new').click();
    await page.getByTestId('access-token-create').click();
    // the field's own name has its error in it. The error is also announced, but only for a moment
    const complaining = page.getByRole('textbox', { name: 'Give the token a name' });
    await expect(complaining).toBeVisible();
    await typeInto(page, page.getByRole('textbox', { name: 'Token name' }), name);
    await expect(complaining, 'it has a name now').toHaveCount(0);
    await expect(page.getByRole('textbox', { name: 'Token name' })).toBeVisible();
    await expectTicked(page, ['read']);
    await choose(page, 'access-token-lifetime', 'In 90 days');
    await expectReadable(page, {
      'the name typed': page.getByTestId('access-token-name'),
      'the lifetime': page.getByTestId('access-token-lifetime'),
      'the chosen preset': page.getByTestId('access-token-preset-readOnly'),
      'another preset': page.getByTestId('access-token-preset-features'),
      'a scope': page.getByTestId('access-token-scope-features'),
    });
    await expectReadable(page, {
      'the dialog\'s create button': page.getByTestId('access-token-create'),
      'the dialog\'s cancel button': page.getByRole('button', { name: 'Cancel' }),
    }, forButtons);
    const createdAt = Date.now();
    await page.getByTestId('access-token-create').click();

    await page.getByRole('button', { name: 'Copy access token to clipboard' }).click();
    const token = await page.evaluate(() => navigator.clipboard.readText());
    expect(token).toMatch(/^fhp_/);
    await expectReadable(page, {
      'the warning that it is shown once': page.getByText('For security, you will not be able to view'),
    });
    // an icon, so it needs the contrast of a graphic
    await expectReadable(page, {
      'the copy button': page.getByRole('button', { name: 'Copy access token to clipboard' }),
    }, forButtons);
    await page.getByTestId('access-token-reveal-close').click();
    await expect(page.getByTestId('access-token-reveal-close')).toHaveCount(0);

    // they may create an application themselves, so only the token's scope stops this
    const application = { name: `Isaan ${uniqueSuffix()}`, description: 'isaan' };
    const applications = `/portfolio/${seeded.portfolio.id}/application`;
    expect(await statusWith(baseURL!, token, 'GET', applications)).toBe(200);
    expect(await statusWith(baseURL!, token, 'POST', applications, application)).toBe(403);
    const self = await MrApi.connectAs(baseURL!, person);
    const [made] = await (await self.send('GET', '/person/self/access-tokens')).json();
    const expires = new Date(made.whenExpires);
    const days = (expires.getTime() - createdAt) / (24 * 60 * 60 * 1000);
    expect(days, 'it expires in the 90 days chosen, not the default 30').toBeCloseTo(90, 1);
    await expect(page.getByText(shown(expires)).first()).toBeVisible();
    await expectReadable(page, {
      'the token in the list': page.getByText(name),
      'when it expires': page.getByText(shown(expires)),
    });
    expect((await self.send('POST', applications, application)).ok()).toBeTruthy();
    // nor may they see everyone's tokens
    expect((await self.send('GET', '/access-tokens')).status()).toBe(403);
    await self.dispose();

    await page.getByTestId(`access-token-revoke-${name}`).click();
    await expectReadable(page, {
      'the question whether to revoke': page.getByText('Anything using it stops working'),
    });
    await expectReadable(page, { 'the revoke button': page.getByTestId('access-token-revoke-confirm') }, forButtons);
    await page.getByTestId('access-token-revoke-confirm').click();
    await expect(page.getByText('You have no access tokens.').first()).toBeVisible();
    expect(await statusWith(baseURL!, token, 'GET', applications)).toBe(401);
  });

test('the scopes ticked for a token are the ones it has, and it can do nothing else',
  async ({ page, context, baseURL }) => {
    const person = await portfolioAdmin();
    const scope = (name: string) => page.getByTestId(`access-token-scope-${name}`);
    const preset = (name: string) => page.getByTestId(`access-token-preset-${name}`);
    await useClipboard(context);
    await signIn(page, person);
    await openAccessTokens(page);

    // a new token is read only, and read can't be unticked
    await page.getByTestId('access-token-new').click();
    await expectPreset(page, 'readOnly');
    await expectTicked(page, ['read']);
    await expect(scope('read'), 'every token can read').toBeDisabled();
    await expect(preset('limited'), 'nothing of its own has been ticked yet').toBeDisabled();

    // choosing a preset ticks its scopes
    await preset('features').click();
    await expectPreset(page, 'features');
    await expectTicked(page, ['read', 'feature-values', 'features']);
    await preset('full').click();
    await expectPreset(page, 'full');
    await expectTicked(page, scopes);
    await expect(scope('features'), 'full covers it').toBeDisabled();
    await expect(scope('full')).toBeEnabled();
    await preset('readOnly').click();
    await expectPreset(page, 'readOnly');
    await expectTicked(page, ['read']);

    // ticking and unticking scopes chooses the preset they match
    await scope('features').click();
    await expectPreset(page, 'limited');
    await scope('feature-values').click();
    await expectPreset(page, 'features');
    await scope('group-members').click();
    await expectPreset(page, 'limited');
    await scope('full').click();
    await expectPreset(page, 'full');
    await expectTicked(page, scopes);
    await scope('full').click();
    await expectPreset(page, 'limited');
    await expectTicked(page, ['read', 'feature-values', 'features', 'group-members']);
    await scope('group-members').click();
    await expectPreset(page, 'features');
    await scope('features').click();
    await scope('feature-values').click();
    await expectPreset(page, 'readOnly');
    await expectTicked(page, ['read']);

    // Limited brings back the last choice of the person's own
    await preset('limited').click();
    await expectPreset(page, 'limited');
    await expectTicked(page, ['read', 'feature-values']);

    // each can be ticked and unticked on its own
    await scope('feature-values').click();
    await scope('group-members').click();
    await scope('features').click();
    await scope('group-management').click();
    await expectPreset(page, 'limited');
    await expectTicked(page, ['read', 'features', 'group-management', 'group-members']);
    await scope('group-members').click();
    await expectTicked(page, ['read', 'features', 'group-management']);
    const some = await createAndCopy(page, `uni ${uniqueSuffix()}`);
    await expect(page.getByText('read, features, group-management').first()).toBeVisible();

    await page.getByTestId('access-token-new').click();
    await preset('full').click();
    const full = await createAndCopy(page, `fiona ${uniqueSuffix()}`);
    await expect(page.getByText('read, full').first()).toBeVisible();

    // the same calls with each token: the person may make all of them except the last, which no token may
    const key = `char_siu_${uniqueSuffix()}`;
    const statuses = async (token: string, suffix: string) => ({
      createFeature: await statusWith(baseURL!, token, 'POST', `/application/${seeded.application.id}/features`,
        { key: key + suffix, name: 'char-siu', valueType: 'BOOLEAN' }),
      createGroup: await statusWith(baseURL!, token, 'POST', `/portfolio/${seeded.portfolio.id}/group`,
        { name: `Fwend ${key}${suffix}` }),
      createApplication: await statusWith(baseURL!, token, 'POST', `/portfolio/${seeded.portfolio.id}/application`,
        { name: `Khon Kaen ${key}${suffix}`, description: 'isaan' }),
      createToken: await statusWith(baseURL!, token, 'POST', '/person/self/access-tokens',
        { name: `juad ${suffix}`, scopes: ['read'] }),
    });
    expect(await statuses(some, '_a'))
      .toEqual({ createFeature: 200, createGroup: 200, createApplication: 403, createToken: 403 });
    expect(await statuses(full, '_b'))
      .toEqual({ createFeature: 200, createGroup: 200, createApplication: 200, createToken: 403 });

    // so the organisation's list of tokens doesn't grow with every run
    expect((await mr.send('DELETE', `/person/${person.id}/access-tokens`)).status()).toBe(204);
  });

test('a token with a long name and every scope can still be revoked without scrolling', async ({ page, baseURL }) => {
  const person = await portfolioAdmin();
  const name = `Sirilak Sethratanapong keep silent always wonder ${uniqueSuffix()} `.padEnd(100, 'kwong pastry ').trim();
  const self = await MrApi.connectAs(baseURL!, person);
  const created = await self.send('POST', '/person/self/access-tokens', { name, scopes: scopes.filter(s => s !== 'full') });
  expect(created.status()).toBe(201);
  // once used, the list has when and from where too
  expect(await statusWith(baseURL!, (await created.json()).token, 'GET', '/person/self')).toBe(200);
  await self.dispose();

  await signIn(page, person);
  await openAccessTokens(page);
  const box = (await page.getByTestId(`access-token-revoke-${name}`).boundingBox())!;
  expect(box.x + box.width, 'the revoke button is inside the window').toBeLessThanOrEqual(page.viewportSize()!.width);
  await page.getByTestId(`access-token-revoke-${name}`).click();
  await page.getByTestId('access-token-revoke-confirm').click();
  await expect(page.getByText('You have no access tokens.').first()).toBeVisible();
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
  // people are listed by email, 20 to a page, so other people's tokens can put this one on a later page
  const revokeAll = page.getByTestId(`access-tokens-revoke-all-${person.email}`);
  await findOnPages(page, revokeAll);
  await revokeAll.click();
  await page.getByTestId('access-token-revoke-confirm').click();

  // the page behind the dialog is hidden from accessibility, so its button being gone isn't enough on its own
  await expect.poll(() => statusWith(baseURL!, token, 'GET', '/person/self')).toBe(401);
  await expect(page.getByTestId('access-token-revoke-confirm')).toHaveCount(0);
  await expect(page.getByTestId(`access-tokens-revoke-all-${person.email}`)).toHaveCount(0);
});
