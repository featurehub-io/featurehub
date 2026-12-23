import { expect, test } from '@playwright/test';
import { MrApi, uniqueSuffix } from './support/mr';
import { signIn, typeInto } from './support/admin';
import { skipWithToken } from './support/token';

skipWithToken();

/**
 * Signing in with a wrong password, and signing out. The sign-in form is a group named "Sign in to FeatureHub", and an
 * error is added to that name. Registering and resetting a password need a link sent by email, so they are not tested.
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
  await expect(page.getByRole('button', { name: 'Sign out' })).toHaveCount(0);

  await typeInto(page, page.getByRole('textbox', { name: 'Password' }), person.password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
});

test('signing out goes back to sign in, and stays signed out after a reload', async ({ page }) => {
  const person = await mr.createPerson(`Orm leaving ${uniqueSuffix()}`, []);
  await signIn(page, person);

  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(signInForm(page)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Sign out' })).toHaveCount(0);

  await page.reload();
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Sign out' })).toHaveCount(0);
});
