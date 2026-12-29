import { expect, test } from '@playwright/test';
import { MrApi, uniqueSuffix } from './support/mr';
import { idle, menuOption, said, signIn, typeInto, useClipboard } from './support/admin';

/** Adding several people at once, to the same group, where one of them is a user already. */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

test('a pasted list of people is added to a group, and their links are copied', async ({ page, context }) => {
  await useClipboard(context);
  const { portfolio } = await mr.seedApplicationWithServiceAccount();
  const group = await mr.createGroup(portfolio.id, `Bakers ${uniqueSuffix()}`);
  const already = await mr.createPerson(`Fwend ${uniqueSuffix()}`, []);
  const [ling, orm] = ['ling', 'orm'].map((who) => `${who}.${uniqueSuffix().toLowerCase()}@kwongpastry.example`);

  await signIn(page);
  await menuOption(page, 'users').click();
  await idle(page);
  await page.getByTestId('people-create').click();
  await idle(page);

  const emails = page.getByRole('textbox', { name: 'Email addresses' });
  // the first with Enter, the others as a list
  await typeInto(page, emails, ling);
  await page.keyboard.press('Enter');
  await expect(said(page, ling)).toBeVisible();
  await page.evaluate((text) => navigator.clipboard.writeText(text), `Orm <${orm}>\n${already.email}`);
  await page.keyboard.press('ControlOrMeta+V');
  await expect(said(page, orm)).toBeVisible();

  const find = page.getByTestId('group-picker-find');
  // only there when there are many groups
  if (await find.isVisible()) await typeInto(page, find, group.name);
  await page.getByTestId(`group-picker-${portfolio.name}-${group.name}`).click();
  await page.getByTestId('add-people-submit').click();

  await expect(said(page, '2 people added')).toBeVisible();
  await expect(said(page, 'They are already a user.')).toBeVisible();
  expect((await mr.groupMemberEmails(group.id)).sort()).toEqual([ling, orm].sort());

  await page.getByTestId(`add-people-copy-${orm}`).click();
  await expect.poll(() => page.evaluate(() => navigator.clipboard.readText())).toContain('token=');
  await page.getByTestId('add-people-finish').click();
  await expect(page.getByTestId('people-search')).toBeVisible();
});
