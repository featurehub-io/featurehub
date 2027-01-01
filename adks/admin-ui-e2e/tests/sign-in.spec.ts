import { expect, test } from '@playwright/test';
import { MrApi, uniqueSuffix } from './support/mr';
import { chooseTheme, fromProfileMenu, said, signedIn, signIn, signOut, themeChoice, typeInto } from './support/admin';
import { skipWithToken } from './support/token';

skipWithToken();

/**
 * Signing in with a wrong password, and signing out. The sign-in form is a group named "Sign in to FeatureHub", and an
 * error is added to that name. Registering needs a link that is sent by email, so it is not tested.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

function signInForm(page: import('@playwright/test').Page) {
  return page.getByRole('group', { name: /^Sign in to FeatureHub/ });
}

test('a wrong password is refused, and the right one then signs in', async ({ page }) => {
  const person = await mr.createPerson(`Orm forgetful ${uniqueSuffix()}`, []);

  await page.goto('/?accessibility=on');
  await typeInto(page, page.getByRole('textbox', { name: 'Email address' }), person.email);
  await typeInto(page, page.getByRole('textbox', { name: 'Password' }), `${person.password}-wrong`);
  await page.getByRole('button', { name: 'Sign in' }).click();

  await expect(signInForm(page)).toHaveAccessibleName('Sign in to FeatureHub Incorrect email address or password');
  await expect(signedIn(page)).toHaveCount(0);

  await typeInto(page, page.getByRole('textbox', { name: 'Password' }), person.password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(signedIn(page)).toBeVisible();
});

test('signing out goes back to sign in, and stays signed out after a reload', async ({ page }) => {
  const person = await mr.createPerson(`Orm leaving ${uniqueSuffix()}`, []);
  await signIn(page, person);

  await signOut(page);
  await expect(signInForm(page)).toBeVisible();
  await expect(signedIn(page)).toHaveCount(0);

  await page.reload();
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
  await expect(signedIn(page)).toHaveCount(0);
});

test('the language, dark mode and row spacing stay when someone else signs in, and nothing else of the last person does', async ({ page }) => {
  const ling = await mr.createPerson(`Lingling Kwong ${uniqueSuffix()}`, []);
  const orm = await mr.createPerson(`Orm Kornaphat ${uniqueSuffix()}`, []);
  const stored = (key: string) => page.evaluate((k) => localStorage.getItem(`flutter.${k}`), key);

  await signIn(page, ling);
  await chooseTheme(page, 'dark');
  await expect.poll(() => stored('isDark')).toBe('true');
  await fromProfileMenu(page, '中文');
  await expect.poll(() => stored('locale')).toBe('"zh"');
  // as another tab of the same browser would: this one hasn't read it
  await page.evaluate(() => {
    localStorage.setItem('flutter.features_page_kwong-pastry', '2');
    localStorage.setItem('flutter.features_comfortable', 'true');
  });
  await fromProfileMenu(page, '退出登录');

  await typeInto(page, page.getByRole('textbox', { name: '电子邮件地址' }), orm.email);
  await typeInto(page, page.getByRole('textbox', { name: '密码' }), orm.password);
  await page.getByRole('button', { name: '登录' }).click();
  await expect(signedIn(page)).toBeVisible();
  await expect.poll(() => stored('lastUsername')).toBe(JSON.stringify(orm.email));
  expect(await stored('features_page_kwong-pastry')).toBeNull();
  expect(await stored('features_comfortable')).toBe('true');

  await page.goto('/?accessibility=on');
  await signedIn(page).click();
  await expect(page.getByRole('menuitem', { name: '退出登录' })).toBeVisible();
  await expect(themeChoice(page, 'dark'), 'dark is still the one chosen').toHaveAttribute('aria-current', 'true');
});

test('someone who has forgotten their password is told who can reset it, and can go back', async ({ page }) => {
  await page.goto('/?accessibility=on');
  await page.getByRole('button', { name: 'Forgot password?' }).click();
  await expect(said(page, 'an administrator can reset it from Users')).toBeVisible();
  await expect(page).toHaveURL(/\/forgot-password/);

  await page.getByRole('button', { name: 'Back to sign in' }).click();
  await expect(signInForm(page)).toBeVisible();

  // and straight from its address
  await page.goto('/forgot-password?accessibility=on');
  await expect(said(page, 'an administrator can reset it from Users')).toBeVisible();
});

test('with only single sign-on, a forgotten password is not mentioned', async ({ page }) => {
  // the server says how people may sign in: this one has two providers and no passwords
  await page.route('**/mr-api/initialize', async (route) => {
    const response = await route.fetch();
    await route.fulfill({
      response,
      json: { ...await response.json(), providers: ['oauth2-github', 'oauth2-google'], redirectUrl: undefined },
    });
  });

  for (const address of ['/', '/forgot-password']) {
    await page.goto(`${address}?accessibility=on`);
    await expect(page.getByRole('button', { name: 'Sign in with Google' })).toBeVisible();
    await expect(page.getByRole('textbox', { name: 'Password' })).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Forgot password?' })).toHaveCount(0);
    await expect(said(page, 'an administrator can reset it')).toHaveCount(0);
    await expect(page).toHaveURL(/\/login/);
  }

  // the address without a page isn't one to go back to
  await page.goBack();
  await expect(page.getByRole('button', { name: 'Sign in with Google' })).toBeVisible();
  await expect(page).not.toHaveURL(/forgot-password/);
});
