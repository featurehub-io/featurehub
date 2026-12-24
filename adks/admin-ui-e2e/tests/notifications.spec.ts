import { expect, Page, test } from '@playwright/test';
import { MrApi, Person, Seeded, uniqueSuffix } from './support/mr';
import { idle, signIn } from './support/admin';

/**
 * Notifications about access tokens that are about to expire: the person whose token it is sees the bell's count,
 * reads the message, goes to the token from it and sees the same warning there, and dismisses it. Someone with nothing
 * to be told sees an empty list.
 *
 * The server writes these notifications on a schedule, so run it with `mr.notifications.interval-minutes=1`: the first
 * run is then within about five minutes of starting, and `beforeAll` waits for it.
 */

let mr: MrApi;
let seeded: Seeded;
let person: Person;
let asPerson: MrApi;
const suffix = uniqueSuffix();
const personToken = `Kohn Kaen deploys ${suffix}`;

/** A time [days] from now, as the API takes it. */
function inDays(days: number) {
  return new Date(Date.now() + days * 24 * 3600 * 1000).toISOString();
}

interface Notice { id: string; read: boolean; params?: Record<string, string> }

async function noticesAbout(api: MrApi, tokenName: string): Promise<Notice[]> {
  const response = await api.send('GET', '/notifications');
  expect(response.ok()).toBeTruthy();
  return ((await response.json()) as Notice[]).filter((n) => n.params?.tokenName === tokenName);
}

test.beforeAll(async ({ baseURL }) => {
  test.setTimeout(9 * 60_000);
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
  const admins = await mr.portfolioAdminGroup(seeded.portfolio.id);
  person = await mr.createPerson(`Lingling Kwong ${suffix}`, [admins.id]);
  asPerson = await MrApi.connectAs(baseURL!, person);

  // a token of their own that expires a little over seven days from now: a warning is only written for a token whose
  // whole life was longer than the threshold it has reached, so it gets the seven-day one within a few minutes
  const own = await asPerson.send('POST', '/person/self/access-tokens',
    { name: personToken, scopes: ['read'], expiresAt: inDays(7 + 2 / (24 * 60)) });
  expect(own.status(), await own.text()).toBe(201);

  // wait for the server's scheduled run to write the notifications
  await expect.poll(async () => (await noticesAbout(asPerson, personToken)).length,
    { timeout: 8 * 60_000, intervals: [5_000] }).toBe(1);
});

test.afterAll(async () => {
  await asPerson?.dispose();
  await mr?.dispose();
});

function bell(page: Page) {
  return page.getByTestId('notifications-bell');
}

test('a person is told their access token is about to expire, goes to it, and dismisses the warning',
  async ({ page }) => {
    const [notice] = await noticesAbout(asPerson, personToken);
    await signIn(page, person);
    await expect(bell(page)).toHaveAccessibleName(/1 unread/);

    // the list says which token, and opening it marks it read
    await bell(page).click();
    const tile = page.getByTestId(`notification-${notice.id}`);
    await expect(tile).toContainText(`Your access token "${personToken}"`);
    await expect(tile).toContainText('Create a new one and replace it before then.');
    await expect.poll(async () => (await noticesAbout(asPerson, personToken))[0].read).toBe(true);

    // View goes to their access tokens, which warns about it too
    await page.getByTestId(`notification-view-${notice.id}`).click();
    await idle(page);
    await expect(page.getByTestId('notification-banner')).toContainText(personToken);
    await expect(bell(page)).toHaveAccessibleName('Notifications');

    // dismissed, it is gone from the list and the page
    await bell(page).click();
    await page.getByTestId(`notification-dismiss-${notice.id}`).click();
    await expect(page.getByTestId('notifications-empty')).toBeVisible();
    await page.getByRole('button', { name: 'Close' }).click();
    await page.reload();
    await idle(page);
    await expect(page.getByTestId('notification-banner')).toHaveCount(0);
    expect(await noticesAbout(asPerson, personToken)).toEqual([]);
  });

test('someone with nothing to be told sees an empty list', async ({ page }) => {
  const admins = await mr.portfolioAdminGroup(seeded.portfolio.id);
  const nobody = await mr.createPerson(`Fiona ${uniqueSuffix()}`, [admins.id]);
  await signIn(page, nobody);
  await expect(bell(page)).toHaveAccessibleName('Notifications');
  await bell(page).click();
  await expect(page.getByTestId('notifications-empty')).toBeVisible();
});
