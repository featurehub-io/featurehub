import { expect, Locator, Page, test } from '@playwright/test';
import { MrApi, Seeded, superuser, uniqueSuffix } from './support/mr';
import {
  chooseTheme, closeMenu, contrastOf, fromProfileMenu, idle, menuOption, openFeatures, selectPortfolio, signedIn,
  signIn, typeInto,
} from './support/admin';
import { skipWithToken } from './support/token';

/**
 * What makes the Admin UI usable by everyone: its text can be read in light and dark, it follows the system's dark mode,
 * the keyboard gets everywhere and shows where it is, and screen reader support can be turned on by someone who can see
 * the page and stays on.
 */

let mr: MrApi;
let seeded: Seeded;
const feature = `keep_silent_${uniqueSuffix()}`;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
  await mr.createFeature(seeded.application.id, feature);
});

test.afterAll(async () => {
  await mr?.dispose();
});

/** Checks each of [texts] can be read (WCAG AA, 4.5:1), and waits for it to be drawn. */
async function expectReadable(page: Page, texts: Record<string, Locator>, after = 0) {
  for (const [what, text] of Object.entries(texts)) {
    await expect(async () => {
      expect(await contrastOf(page, text.first(), after), `${what} can be read`).toBeGreaterThanOrEqual(4.5);
    }).toPass({ timeout: 10_000 });
  }
}

/** The colour in the bottom right corner of the window, where there is only the page's background, as its brightness. */
async function backgroundBrightness(page: Page): Promise<number> {
  const { width, height } = page.viewportSize()!;
  const png = (await page.screenshot({ clip: { x: width - 12, y: height - 12, width: 4, height: 4 } })).toString('base64');
  return page.evaluate(async (base64) => {
    const bytes = Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
    const image = await createImageBitmap(new Blob([bytes], { type: 'image/png' }));
    const context = new OffscreenCanvas(image.width, image.height).getContext('2d')!;
    context.drawImage(image, 0, 0);
    const [r, g, b] = context.getImageData(1, 1, 1, 1).data;
    return (r + g + b) / 3;
  }, png);
}

/** Presses [key], then waits two frames, as Flutter moves the browser's focus a frame later. */
async function press(page: Page, key: string) {
  await page.keyboard.press(key);
  await page.evaluate(() => new Promise(done => requestAnimationFrame(() => requestAnimationFrame(done))));
}

/** Presses Tab until [wanted] has the focus. */
async function tabTo(page: Page, wanted: Locator, most = 60) {
  const there = () => wanted.first().evaluate((e) => e === document.activeElement || e.contains(document.activeElement));
  for (let presses = 0; presses < most && !(await there()); presses++) {
    await press(page, 'Tab');
  }
  expect(await there(), 'Tab reaches it').toBe(true);
}

for (const colorScheme of ['light', 'dark'] as const) {
  test.describe(`where the system is ${colorScheme}`, () => {
    test.use({ colorScheme });

    test('the sign-in, features and settings pages can be read', async ({ page }) => {
      await page.goto('/?accessibility=on');
      await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
      await expectReadable(page, {
        'the sign in button': page.getByRole('button', { name: 'Sign in' }),
        'forgot password': page.getByRole('button', { name: 'Forgot password?' }),
        'the screen reader button': page.getByRole('button', { name: 'Turn off screen reader support' }),
      });

      await signIn(page);
      await selectPortfolio(page, seeded.portfolio.name);
      await openFeatures(page, seeded.application.name);
      // their icons end 42 pixels in
      await expectReadable(page, {
        'the option of the menu that is open': menuOption(page, 'features'),
        'another option of the menu': menuOption(page, 'environments'),
      }, 44);
      await expectReadable(page, {
        'the filters button': page.getByRole('button', { name: /^Filters/ }),
        'the sort button': page.getByRole('button', { name: /^Sort by key/ }),
        'the row spacing that is chosen': page.getByText('Compact'),
        'the other row spacing': page.getByText('Comfortable'),
        'the application': page.getByTestId('current-application-selector'),
      });
      await signedIn(page).click();
      // the first item is who is signed in: their name is after the avatar
      await expectReadable(page, { 'who is signed in': page.getByRole('menuitem').first() }, 64);
      await closeMenu(page);

      await menuOption(page, 'environments').click();
      await idle(page);
      await expectReadable(page, {
        // not an environment's whole card, as the thin lines of its icons measure less than their colour is
        'the tab that is open': page.getByRole('tab', { name: 'Environments' }),
        'another tab': page.getByRole('tab', { name: 'Group Permissions' }),
        'the create environment button': page.getByTestId('environment-create'),
      });

      await menuOption(page, 'environmentPolicies').click();
      await idle(page);
      await expectReadable(page, { 'the create policy button': page.getByTestId('environment-policy-create') });
    });
  });
}

test('the Admin UI follows the system\'s dark mode until someone chooses, and again once they choose that', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'dark' });
  await page.goto('/?accessibility=on');
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
  await expect.poll(() => backgroundBrightness(page), 'it starts dark').toBeLessThan(60);
  await page.emulateMedia({ colorScheme: 'light' });
  await expect.poll(() => backgroundBrightness(page), 'it follows the system').toBeGreaterThan(200);

  await signIn(page);
  await chooseTheme(page, 'dark');
  await expect.poll(() => backgroundBrightness(page), 'it is dark once chosen').toBeLessThan(60);
  await page.reload();
  await expect(signedIn(page)).toBeVisible();
  await expect.poll(() => backgroundBrightness(page), 'what was chosen stays').toBeLessThan(60);

  await chooseTheme(page, 'system');
  await expect.poll(() => backgroundBrightness(page), 'it is as the system is again').toBeGreaterThan(200);
  await page.emulateMedia({ colorScheme: 'dark' });
  await expect.poll(() => backgroundBrightness(page), 'it follows the system again').toBeLessThan(60);
});

test('someone can sign in and open a page from the menu with the keyboard alone', async ({ page }) => {
  skipWithToken('signs in with a password, and FEATUREHUB_TOKEN is set');
  await page.goto('/?accessibility=on');
  // the email address has the focus from the start; Flutter puts its own field there once the page is ready
  await expect(page.locator('input:focus')).toBeVisible();
  await page.keyboard.type(superuser.email);
  await press(page, 'Tab');
  await page.keyboard.type(superuser.password);
  await tabTo(page, page.getByRole('button', { name: 'Sign in' }));
  await press(page, 'Enter');
  await expect(signedIn(page)).toBeVisible();
  await selectPortfolio(page, seeded.portfolio.name);
  await idle(page);

  const environments = menuOption(page, 'environments');
  const box = (await environments.boundingBox())!;
  const drawn = () => page.screenshot({ clip: { x: box.x - 4, y: box.y - 4, width: box.width + 8, height: box.height + 8 } });
  const before = await drawn();
  await tabTo(page, environments);
  expect((await drawn()).equals(before), 'where the focus is shows').toBe(false);
  await press(page, 'Enter');
  await expect(page).toHaveURL(/environments/);
  // and carry on from there, rather than from the top of the page
  await idle(page);
  expect(await environments.evaluate((e) => e === document.activeElement || e.contains(document.activeElement))).toBe(true);
});

test('screen reader support is turned on from the sign-in page, stays on, and is turned off from the profile menu',
  async ({ page }) => {
    skipWithToken('signs in with a password, and FEATUREHUB_TOKEN is set');
    // off, as on anyone's first visit: only the canvas is there, so the button is reached with the keyboard
    await page.goto('/');
    const signInButton = page.getByRole('button', { name: 'Sign in' });
    await expect(page.locator('input:focus')).toBeVisible();
    await expect(signInButton).toHaveCount(0);
    // password, sign in, forgot password, and then it
    for (let presses = 0; presses < 4; presses++) {
      await press(page, 'Tab');
    }
    await press(page, 'Enter');
    await expect(signInButton).toBeVisible();

    await page.goto('/');
    await expect(signInButton, 'it stays on').toBeVisible();
    await typeInto(page, page.getByRole('textbox', { name: 'Email address' }), superuser.email);
    await typeInto(page, page.getByRole('textbox', { name: 'Password' }), superuser.password);
    await signInButton.click();
    await fromProfileMenu(page, 'Turn off screen reader support');
    await expect(signedIn(page)).toHaveCount(0);

    await page.reload();
    await idle(page);
    await expect(signedIn(page), 'it stays off').toHaveCount(0);
  });
