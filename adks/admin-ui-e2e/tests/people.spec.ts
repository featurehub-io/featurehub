import { expect, Page, test } from '@playwright/test';
import { MrApi, uniqueSuffix } from './support/mr';
import { idle, menuOption, said, signIn, typeInto, useClipboard } from './support/admin';

/** The list of people: who is waiting to register, and what can be done about someone in their details beside it. */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

/** Opens the list of people, and finds those with [text] in their name or email address. */
async function findPeople(page: Page, text: string) {
  await signIn(page);
  await menuOption(page, 'users').click();
  await idle(page);
  await typeInto(page, page.getByRole('textbox', { name: 'Search by name or email' }), text);
}

test('someone is taken out of a group, put back, and put in another', async ({ page }) => {
  const { portfolio } = await mr.seedApplicationWithServiceAccount();
  const [bakers, tasters] = [`Bakers ${uniqueSuffix()}`, `Tasters ${uniqueSuffix()}`];
  const bakery = await mr.createGroup(portfolio.id, bakers);
  const tasting = await mr.createGroup(portfolio.id, tasters);
  const ling = await mr.createPerson(`Lingling Kwong ${uniqueSuffix()}`, [bakery.id]);

  await findPeople(page, ling.email);
  await page.getByTestId(`person-${ling.email}`).click();
  await page.getByTestId(`person-remove-group-${bakers}`).click();
  await expect(said(page, "They aren't in any groups.")).toBeVisible();
  expect(await mr.groupMemberEmails(bakery.id)).toEqual([]);

  await page.getByTestId('undo').click();
  await expect(page.getByTestId(`person-remove-group-${bakers}`)).toBeVisible();
  expect(await mr.groupMemberEmails(bakery.id)).toEqual([ling.email]);

  await page.getByTestId('person-add-group').click();
  const find = page.getByTestId('group-picker-find');
  // only there when there are many groups
  if (await find.isVisible()) await typeInto(page, find, tasters);
  await page.getByTestId(`group-picker-${portfolio.name}-${tasters}`).click();
  await expect(page.getByTestId(`person-remove-group-${tasters}`)).toBeVisible();
  expect(await mr.groupMemberEmails(tasting.id)).toEqual([ling.email]);
});

test('someone who has not registered is found by that, and their link works', async ({ page, context, browser }) => {
  await useClipboard(context);
  const orm = await mr.invitePerson(`Orm Kornaphat ${uniqueSuffix()}`);

  await findPeople(page, orm.email);
  await expect(page.getByTestId(`person-${orm.email}`)).toBeVisible();
  await page.getByTestId('people-show-active').click();
  await expect(said(page, 'No one matches')).toBeVisible();
  await page.getByTestId('people-show-invited').click();
  await page.getByTestId(`person-${orm.email}`).click();
  await page.getByTestId('person-copy-link').click();
  await expect(said(page, 'Registration link copied')).toBeVisible();
  const link = new URL(await page.evaluate(() => navigator.clipboard.readText()));

  // whatever address the server gives itself
  const theirs = await browser.newPage();
  await theirs.goto(`${new URL(page.url()).origin}${link.pathname}${link.search}${link.hash}`);
  await expect(theirs).toHaveURL(/register/);
  await theirs.close();
});

test('someone is deactivated once asked about, and activated again', async ({ page }) => {
  const fwend = await mr.createPerson(`Fwend ${uniqueSuffix()}`, []);

  await findPeople(page, fwend.email);
  await page.getByTestId(`person-${fwend.email}`).click();
  await page.getByTestId('person-deactivate').click();
  await page.getByTestId('confirm-keep').click();
  await page.getByTestId('person-deactivate').click();
  await page.getByTestId('person-confirm-deactivate').click();
  await expect(said(page, `User '${fwend.name}' deactivated!`)).toBeVisible();

  await page.getByTestId('people-show-deactivated').click();
  await expect(page.getByTestId(`person-${fwend.email}`)).toBeVisible();
  await page.getByTestId('person-activate').click();
  await expect(said(page, `User '${fwend.name}' activated!`)).toBeVisible();
  await expect(said(page, 'No one matches')).toBeVisible();
});
