import { expect, Page, test } from '@playwright/test';
import { MrApi, uniqueSuffix } from './support/mr';
import { fromProfileMenu, signedIn, typeInto } from './support/admin';

/**
 * The language of the pages before anyone has signed in: the browser's, when the Admin UI has it, else English. One
 * chosen in the browser wins. Flutter puts the language it draws the page in on the page's root element.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

const stored = (page: Page) => page.evaluate(() => localStorage.getItem('flutter.locale'));

/**
 * Notes the page's language each time the browser is about to paint and it has changed, once Flutter has drawn
 * something: a page's controls are put in the DOM with its first frame.
 */
async function notePaintedLanguages(page: Page) {
  await page.addInitScript(() => {
    const painted: string[] = [];
    Object.assign(window, { painted });
    const note = () => {
      const lang = document.documentElement?.lang;
      if (lang && document.querySelector('flt-semantics') && painted.at(-1) !== lang) painted.push(lang);
      requestAnimationFrame(note);
    };
    requestAnimationFrame(note);
  });
}

const paintedLanguages = (page: Page) => page.evaluate(() => (window as unknown as { painted: string[] }).painted);

test.describe('a browser in Chinese', () => {
  test.use({ locale: 'zh-CN' });

  test('gets the sign-in page in Chinese, and English once that is chosen', async ({ page }) => {
    const ling = await mr.createPerson(`Lingling Kwong ${uniqueSuffix()}`, []);

    await notePaintedLanguages(page);
    await page.goto('/?accessibility=on');
    await expect(page.getByRole('button', { name: '登录' })).toBeVisible();
    await expect(page.locator('html')).toHaveAttribute('lang', 'zh');
    expect(await paintedLanguages(page)).toEqual(['zh']);
    expect(await stored(page), "the browser's language isn't stored as a choice").toBeNull();

    await typeInto(page, page.getByRole('textbox', { name: '电子邮件地址' }), ling.email);
    await typeInto(page, page.getByRole('textbox', { name: '密码' }), ling.password);
    await page.getByRole('button', { name: '登录' }).click();
    await expect(signedIn(page)).toBeVisible();
    expect(await stored(page)).toBeNull();

    await fromProfileMenu(page, 'English');
    await expect.poll(() => stored(page)).toBe('"en"');
    await fromProfileMenu(page, 'Sign out');
    await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
    await page.goto('/?accessibility=on');
    await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
    expect(await paintedLanguages(page), 'it never shows in Chinese first').toEqual(['en']);
  });
});

test.describe('a browser in a language the Admin UI does not have', () => {
  test.use({ locale: 'th-TH' });

  test('gets the sign-in page in English', async ({ page }) => {
    await page.goto('/?accessibility=on');
    await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
    await expect(page.locator('html')).toHaveAttribute('lang', 'en');
    expect(await stored(page)).toBeNull();
  });
});
