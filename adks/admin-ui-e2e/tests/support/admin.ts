import { BrowserContext, expect, Locator, Page, test } from '@playwright/test';
import { superuser } from './mr';
import { tokenSession, usingToken } from './token';

/**
 * Lets the pages of [context] use the clipboard, for a test that clicks a copy button and then reads what it copied
 * with navigator.clipboard.readText(). Call it before the page is opened.
 *
 * A browser offers navigator.clipboard only on a secure page (https, or localhost), and the Admin UI copies only
 * through it. Where the tests reach the Admin UI over plain http on another host (http://mr-server:8085 in the e2e
 * build's docker network) there is none, so such a page is given a stand-in that keeps what is written to it, as the
 * real one does for an install served over https. On a secure page, the browser's own clipboard is used.
 */
export async function useClipboard(context: BrowserContext) {
  await context.grantPermissions(['clipboard-read', 'clipboard-write']);
  await context.addInitScript(() => {
    if (window.isSecureContext || navigator.clipboard) return;
    let copied = '';
    Object.defineProperty(navigator, 'clipboard', {
      value: {
        writeText: async (text: string) => { copied = text; },
        readText: async () => copied,
      },
    });
  });
}

/**
 * Types [text] into a Flutter text field. The element Playwright finds mirrors the field: Flutter moves its own input
 * element onto a field when it gets focus, and only reads what is typed there. So click in, then type real key
 * presses into whatever has the focus.
 *
 * A field that is scrolled out of sight is scrolled to with the wheel first. A click would have the browser scroll to
 * it, which Flutter ignores within half a second of the mouse being used: the click then lands on what is really drawn
 * there, and on a page whose text can be selected that takes the focus from the field.
 */
export async function typeInto(page: Page, field: Locator, text: string) {
  await scrollTo(page, field);
  await field.click();
  await page.waitForTimeout(100);
  await page.keyboard.press('ControlOrMeta+A');
  await page.keyboard.type(text);
}

/**
 * Opens the Admin UI with accessibility on (so its controls are in the DOM) and signs in: as the superuser unless
 * [as] is given.
 */
export async function signIn(page: Page, as: { email: string; password: string } = superuser) {
  if (usingToken()) {
    // no password sign-in: start with the session of the person FEATUREHUB_TOKEN belongs to (see token.ts). That is
    // the only person it can be, so a test that signs in as anyone else is skipped rather than run as the wrong one.
    test.skip(as !== superuser, `signs in as ${as.email}, and FEATUREHUB_TOKEN is set`);
    await page.context().addCookies([{ name: tokenSession.cookie, value: tokenSession.token!, url: test.info().project.use.baseURL! }]);
    await page.goto('/?accessibility=on');
    await expect(signedIn(page)).toBeVisible({ timeout: 30_000 });
    return;
  }
  await page.goto('/?accessibility=on');
  await typeInto(page, page.getByRole('textbox', { name: 'Email address' }), as.email);
  await typeInto(page, page.getByRole('textbox', { name: 'Password' }), as.password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(signedIn(page)).toBeVisible();
}

/** Something the page says, wherever Flutter puts it: a message it reads out is the label of its element, not text in it. */
export function said(page: Page, words: string) {
  return page.getByText(words).or(page.locator(`[aria-label*="${words}"]`)).first();
}

/** The signed-in person's menu in the top bar: it is there only while someone is signed in. */
export function signedIn(page: Page) {
  return page.getByTestId('profile-menu');
}

/** Picks [item] from the signed-in person's menu: Sign out, Access tokens and so on. For the theme, see [chooseTheme]. */
export async function fromProfileMenu(page: Page, item: string) {
  await signedIn(page).click();
  await page.getByRole('menuitem', { name: item }).click();
}

/** One of the themes in the signed-in person's menu, which has to be open: aria-current says if it is the one chosen. */
export function themeChoice(page: Page, theme: 'light' | 'dark' | 'system') {
  return page.getByTestId(`profile-menu-theme-${theme}`);
}

/** Chooses the theme in the signed-in person's menu, which closes it. */
export async function chooseTheme(page: Page, theme: 'light' | 'dark' | 'system') {
  await signedIn(page).click();
  await themeChoice(page, theme).click();
  await expect(themeChoice(page, theme)).toHaveCount(0);
}

/** Signs out through the person's menu. */
export async function signOut(page: Page) {
  await fromProfileMenu(page, 'Sign out');
}

/**
 * Picks [option] from a dropdown: the dropdown's tagged element is its button, its options open as a menu. Flutter
 * only mirrors the rows it has drawn, so a long menu is scrolled with the mouse wheel until the option is there.
 */
export async function choose(page: Page, dropdownTestId: string, option: string) {
  await chooseIn(page, page.getByTestId(dropdownTestId), option);
}

/** As [choose], for a dropdown that has no test id. */
export async function chooseIn(page: Page, dropdown: Locator, option: string) {
  if (!(await dropdown.textContent() ?? '').includes(option)) {
    await pickFromMenu(page, dropdown, option);
  }
  await expect(dropdown).toContainText(option);
}

/**
 * Clicks [opener] and picks [option] from the menu it opens. Flutter only mirrors the rows it has drawn, so a long menu
 * is scrolled with the mouse wheel until the option is there, nearly its own height at a time: a list with hundreds of
 * rows is reached well within a test's time, and no row is skipped. Unlike [chooseIn] it does not check the opener
 * afterwards: use it for a picker whose button is named by its hint, which changes once something is picked.
 */
export async function pickFromMenu(page: Page, opener: Locator, option: string) {
  await opener.first().click(); // a Flutter dropdown is a button inside a button of the same name

  const item = page.getByRole('menuitem', { name: option, exact: true })
    .or(page.getByRole('button', { name: option, exact: true })).last();
  const menu = page.getByRole('menu').or(page.getByRole('menuitem').first()).first();
  await menu.waitFor();
  const box = (await menu.boundingBox())!;
  const step = Math.max(300, box.height - 100);
  for (let scrolls = 0; scrolls < 100 && !(await item.isVisible()); scrolls++) {
    await page.mouse.move(box.x + box.width / 2, box.y + Math.min(box.height / 2, 100));
    await page.mouse.wheel(0, step);
    await page.waitForTimeout(100);
  }
  await item.click();
}

/**
 * Makes [portfolio] the current one, through the portfolio button in the top bar: its list is searched for the name,
 * and each row is named by its portfolio alone.
 */
export async function selectPortfolio(page: Page, portfolio: string) {
  await switchTo(page, 'portfolio-selector', 'portfolio-switcher-search', portfolio);
}

/** Makes [application], in the current portfolio, the current one, through the application button in the top bar. */
export async function selectApplication(page: Page, application: string) {
  await switchTo(page, 'current-application-selector', 'application-switcher-search', application);
}

/** Picks [name] from the list a top bar button opens, unless it is the current one already. */
async function switchTo(page: Page, buttonId: string, searchId: string, name: string) {
  const button = page.getByTestId(buttonId);
  await button.waitFor();
  // the button is named by its caption and then what is current, so its name has to end with all of it: "Shop 1" must
  // not pass for "Shop 12"
  const current = new RegExp(`(^|\\s)${escapeRegExp(name)}$`);
  if (!current.test(((await button.getAttribute('aria-label')) ?? (await button.textContent()) ?? '').trim())) {
    await button.click();
    await typeInto(page, page.getByTestId(searchId), name);
    await page.getByRole('button', { name, exact: true }).click();
  }
  await expect(button).toHaveAccessibleName(current);
}

/** [text] with the characters a regular expression gives a meaning to escaped. */
export function escapeRegExp(text: string) {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

/** A setup progress step, whose accessible name ends with its state: complete, indexed (to do) or disabled. */
export function setupStep(page: Page, step: string) {
  return page.getByTestId(`setup-step-${step}`);
}

/**
 * Waits until the Admin UI has an answer to every request it has sent: it shows the count on the page's root element,
 * `data-fh-busy` being "false" when there are none. Call it after something that loads data, before looking.
 */
export async function idle(page: Page) {
  await expect(page.locator('html')).toHaveAttribute('data-fh-busy', 'false');
}

/** Saves the feature value being edited, which stays on its page. */
export async function saveValue(page: Page) {
  await page.getByTestId('feature-value-save').click();
  // nothing is left to save once what is saved has been read again
  await expect(page.getByTestId('feature-value-save')).toHaveCount(0);
  await idle(page);
  await expect(page.getByTestId('feature-value-editor')).toBeVisible();
}

/** Saves the feature value being edited, and goes back to the features. */
export async function saveValueAndClose(page: Page) {
  await saveValue(page);
  await page.getByRole('button', { name: 'Close', exact: true }).click();
  await expect(page.getByTestId('feature-value-editor')).toHaveCount(0);
  await idle(page);
}

/**
 * Every option the menu on the left can have, by its accessible name. The
 * organisation settings (Portfolios, Users, ...) are only for superusers, who these tests do not check.
 */
export const menuOptions = {
  applications: 'Applications',
  features: 'Features',
  featureGroups: 'Feature Groups',
  applicationStrategies: 'Application Strategies',
  apiKeys: 'API Keys',
  environments: 'Environments',
  groupPermissions: 'Group permissions',
  serviceAccountPermissions: 'Service account permissions',
  integrations: 'Integrations',
  groups: 'Groups',
  serviceAccounts: 'Service Accounts',
  portfolioStrategies: 'Portfolio Strategies',
  featureFilters: 'Feature Filters',
  environmentPolicies: 'Environment policies',
  portfolios: 'Portfolios',
  users: 'Users',
  adminServiceAccounts: 'Admin Service Accounts',
} as const;

export type MenuOption = keyof typeof menuOptions;

/** The menu on the left. */
export function menu(page: Page) {
  return page.getByTestId('side-menu');
}

/** An option in the menu on the left. Its name can be followed by a label, such as "NEW". */
export function menuOption(page: Page, option: MenuOption) {
  return menu(page).getByRole('button', { name: new RegExp(`^${menuOptions[option]}( NEW)?$`) });
}

/** Checks the menu on the left has exactly [expected] of the options in [menuOptions]. */
export async function expectMenu(page: Page, expected: MenuOption[]) {
  await expect(menuOption(page, 'features')).toBeVisible();
  for (const option of Object.keys(menuOptions) as MenuOption[]) {
    if (expected.includes(option)) {
      await expect(menuOption(page, option), `menu has ${menuOptions[option]}`).toBeVisible();
    } else {
      await expect(menuOption(page, option), `menu has no ${menuOptions[option]}`).toHaveCount(0);
    }
  }
}

/** Opens the features page of [application]. */
export async function openFeatures(page: Page, application: string) {
  await menuOption(page, 'features').click();
  await selectApplication(page, application);
  await idle(page);
}

/** Opens the Filters menu above the features table. Escape closes it. */
export async function openFilters(page: Page) {
  await page.getByRole('button', { name: /^Filters( \d+)?$/ }).click();
  await page.getByRole('checkbox', { name: 'Show archived' }).waitFor();
}

/**
 * Opens the "Show more" menu of the feature called [name] on the features page: its items are menuitems. The row is
 * named by the feature's name, not its key ("{name} {name} {type}", the second from its tooltip). A feature made by
 * MrApi.createFeature is called by its key.
 */
export async function openFeatureMenu(page: Page, name: string) {
  const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  await page.getByRole('group', { name: new RegExp(`^${escaped} `) }).getByRole('button', { name: 'Show more' }).click();
  await page.getByRole('menuitem').first().waitFor();
}

/**
 * Closes an open "Show more" menu: Flutter puts a "Dismiss menu" area behind it, a group up to Flutter 3.38 and a
 * button from 3.50. Escape alone doesn't always close it, as the menu may not have the keyboard focus.
 */
export async function closeMenu(page: Page) {
  const dismiss = page.getByRole('group', { name: 'Dismiss menu' })
    .or(page.getByRole('button', { name: 'Dismiss menu' }));
  // an Escape pressed the moment the menu opens, before it has the focus, does nothing: press it again
  await expect(async () => {
    await page.keyboard.press('Escape');
    if (await dismiss.count() > 0) {
      await page.mouse.click(700, 880);
    }
    await expect(page.getByRole('menuitem')).toHaveCount(0, { timeout: 1000 });
  }).toPass({ timeout: 10_000 });
}

/**
 * How well the text of [text] stands out from what is behind it, as a WCAG contrast ratio: 1 is invisible, 4.5 is the
 * least for ordinary text, 21 is black on white. Measured from the pixels, as the Admin UI is drawn onto a canvas: the
 * commonest colour is the background.
 *
 * A control holds more than one piece of text (a field's label, value and help, a tile's title and description) and
 * decorations (borders, a checkbox), so each piece is measured on its own and the weakest is returned: a faint piece
 * can't pass on the strength of another. A piece is a word: a line of text (rows with something on them) split at its
 * spaces. Borders and rules (long straight runs, and the corners joined onto them), what shows at the box's corners
 * around a rounded button, lines under 5 pixels high and slivers at the box's left or right edge aren't text, and are
 * left out.
 *
 * [after] leaves out that many pixels at the start, for an icon there: its thin lines measure less than their colour is,
 * and an icon needs only 3:1.
 *
 * It is an error if that leaves no text, rather than a measurement of nothing. Where the text may not be drawn yet, wait
 * with expect(...).toPass: expect.poll gives up when its function throws.
 */
export async function contrastOf(page: Page, text: Locator, after = 0): Promise<number> {
  const clip = await text.boundingBox();
  expect(clip, 'the text has a place on the page').not.toBeNull();
  clip!.x += after;
  clip!.width -= after;
  const png = (await page.screenshot({ clip: clip! })).toString('base64');
  const weakest = await page.evaluate(async (base64) => {
    const bytes = Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
    const image = await createImageBitmap(new Blob([bytes], { type: 'image/png' }));
    const { width, height } = image;
    const context = new OffscreenCanvas(width, height).getContext('2d')!;
    context.drawImage(image, 0, 0);
    const pixels = context.getImageData(0, 0, width, height).data;
    const luminance = (rgb: number[]) => rgb
      .map((c) => c / 255)
      .map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
      .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i], 0);
    const counts = new Map<number, number>();
    const lum = new Float64Array(width * height);
    for (let i = 0; i < width * height; i++) {
      const rgb = [pixels[i * 4], pixels[i * 4 + 1], pixels[i * 4 + 2]];
      const colour = (rgb[0] << 16) | (rgb[1] << 8) | rgb[2];
      counts.set(colour, (counts.get(colour) ?? 0) + 1);
      lum[i] = luminance(rgb);
    }
    const commonest = [...counts].sort((a, b) => b[1] - a[1])[0][0];
    const behind = luminance([16, 8, 0].map((shift) => (commonest >> shift) & 255));
    const ratio = (l: number) => (Math.max(l, behind) + 0.05) / (Math.min(l, behind) + 0.05);
    // anything that differs from the background at all, so the faint edges of smoothed text still count as part of it, and
    // text that can hardly be seen is measured rather than left out
    const marked = (x: number, y: number) => ratio(lum[y * width + x]) >= 1.02;

    // a border or a rule is a long straight run, longer across than a word's strokes and taller than a line of text
    const border = new Uint8Array(width * height);
    const straight = (count: number, at: (i: number) => number, least: number) => {
      let from = 0;
      for (let i = 0; i <= count; i++) {
        if (i < count && marked(...([at(i) % width, Math.floor(at(i) / width)] as [number, number]))) continue;
        if (i - from >= least) for (let j = from; j < i; j++) border[at(j)] = 1;
        from = i + 1;
      }
    };
    for (let y = 0; y < height; y++) straight(width, (x) => y * width + x, 40);
    for (let x = 0; x < width; x++) straight(height, (y) => y * width + x, 28);
    // and so is whatever is joined onto one: the curve of a rounded corner
    const joined: number[] = [];
    border.forEach((is, at) => { if (is) joined.push(at); });
    while (joined.length > 0) {
      const at = joined.pop()!;
      for (let y = Math.max(0, Math.floor(at / width) - 1); y <= Math.min(height - 1, Math.floor(at / width) + 1); y++) {
        for (let x = Math.max(0, (at % width) - 1); x <= Math.min(width - 1, (at % width) + 1); x++) {
          if (border[y * width + x] || !marked(x, y)) continue;
          border[y * width + x] = 1;
          joined.push(y * width + x);
        }
      }
    }
    // a rounded button that fills the box leaves what it is drawn on showing at the box's corners: that isn't text
    // either, so leave out what is joined onto a corner and stands out no more than it does
    for (const corner of [0, width - 1, (height - 1) * width, height * width - 1]) {
      const most = ratio(lum[corner]) + 0.01;
      const outside = [corner];
      while (outside.length > 0) {
        const at = outside.pop()!;
        const x = at % width; const y = Math.floor(at / width);
        if (border[at] || !marked(x, y) || ratio(lum[at]) > most) continue;
        border[at] = 1;
        if (x > 0) outside.push(at - 1);
        if (x < width - 1) outside.push(at + 1);
        if (y > 0) outside.push(at - width);
        if (y < height - 1) outside.push(at + width);
      }
    }
    const used = (x: number, y: number) => !border[y * width + x] && marked(x, y);

    const runs = (length: number, has: (i: number) => boolean, gap: number) => {
      const found: [number, number][] = [];
      let from = -1; let last = -1;
      for (let i = 0; i < length; i++) {
        if (!has(i)) continue;
        if (from >= 0 && i - last > gap) { found.push([from, last]); from = -1; }
        if (from < 0) from = i;
        last = i;
      }
      if (from >= 0) found.push([from, last]);
      return found;
    };

    let weakest = Infinity;
    for (const [top, bottom] of runs(height, (y) => [...Array(width).keys()].some((x) => used(x, y)), 1)) {
      if (bottom - top + 1 < 5) continue;
      const inLine = (x: number) => { for (let y = top; y <= bottom; y++) if (used(x, y)) return true; return false; };
      for (const [left, right] of runs(width, inLine, 12)) {
        // a sliver at the box's edge is the curve of a rounded corner or the end of a border, not text
        if (right - left < 8 && (left <= 2 || right >= width - 3)) continue;
        // a space is about a quarter of the text's size, and the gaps between letters are well under that
        const space = Math.max(2, Math.round((bottom - top + 1) * 0.2));
        for (const [start, end] of runs(right - left + 1, (x) => inLine(left + x), space)) {
          let best = 1;
          for (let y = top; y <= bottom; y++) {
            for (let x = left + start; x <= left + end; x++) {
              if (used(x, y)) best = Math.max(best, ratio(lum[y * width + x]));
            }
          }
          weakest = Math.min(weakest, best);
        }
      }
    }
    return weakest === Infinity ? null : weakest;
  }, png);
  if (weakest === null) throw new Error(`no text to measure in ${text}`);
  return weakest;
}

/**
 * Scrolls the page with the mouse wheel until all of [control] can be seen: in the window, and not scrolled under what
 * is above or below the part that scrolls, such as a row of tabs. The Admin UI only puts what is on screen, or close to
 * it, into the page, so a control further away isn't there to find or click: scroll until it appears. One that is only on
 * its way, on a page or dialog that is still opening, is given a moment to come first.
 */
export async function scrollTo(page: Page, control: Locator) {
  const window = page.viewportSize()!;
  await page.locator('flt-semantics').first().waitFor({ state: 'attached' }); // the Admin UI has started
  await control.first().waitFor({ state: 'attached', timeout: 2_000 }).catch(() => {});
  let step = 300;
  let last = 0;
  for (let scrolls = 0; scrolls < 40; scrolls++) {
    // boundingBox waits for a control that isn't in the page, which only scrolling may bring there
    const box = await control.count() > 0 ? await control.first().boundingBox() : null;
    const seen = box && await seenPart(control.first());
    if (box && seen && seen.height >= box.height - 1) return;
    const up = box && (seen ? seen.y > box.y + 1 : box.y < window.height / 2);
    const direction = up ? -1 : 1;
    // it went past, so go back by less
    if (last && direction !== last) step = Math.max(step / 2, 20);
    last = direction;
    await page.mouse.move(window.width / 2, window.height / 2);
    await page.mouse.wheel(0, direction * step);
    await page.waitForTimeout(150);
  }
  await expect.poll(() => allSeen(control.first()), { message: `all of ${control} can be seen` }).toBe(true);
}

/** Whether none of [control], which is in the page, is scrolled out of sight. */
async function allSeen(control: Locator): Promise<boolean> {
  const box = await control.boundingBox();
  const seen = box && await seenPart(control);
  return !!seen && seen.height >= box.height - 1;
}

/** The top and height of the part of [control] that isn't scrolled out of sight, null when none of it can be seen. */
function seenPart(control: Locator): Promise<{ y: number; height: number } | null> {
  return control.evaluate(element => new Promise(resolve => {
    new IntersectionObserver(([entry], observer) => {
      observer.disconnect();
      const { y, height } = entry.intersectionRect;
      resolve(entry.isIntersecting ? { y, height } : null);
    }).observe(element);
  }));
}

/**
 * Finds [control] on a list of pages: scrolls down each page, then goes on with "Next page" until it is there.
 */
export async function findOnPages(page: Page, control: Locator) {
  const next = page.getByRole('button', { name: 'Next page' });
  const window = page.viewportSize()!;
  for (let pages = 0; pages < 50; pages++) {
    for (let scrolls = 0; scrolls < 60; scrolls++) {
      if (await control.count() > 0) {
        await scrollTo(page, control);
        return;
      }
      if (await next.count() > 0) break; // the bottom of this page: the buttons that change page are under the list
      await page.mouse.move(window.width / 2, window.height / 2);
      await page.mouse.wheel(0, 300);
      await page.waitForTimeout(150);
    }
    // the buttons that change page are drawn before the rows of a list that is still loading, so the rows may arrive
    // now: wait for the control, or for there to be another page to look on
    const nextEnabled = page.getByRole('button', { name: 'Next page', disabled: false });
    await expect.poll(async () => await control.count() > 0 || await nextEnabled.count() > 0,
      { message: 'there is another page to look on' }).toBe(true);
    if (await control.count() > 0) {
      await scrollTo(page, control);
      return;
    }
    await scrollTo(page, next);
    await next.click();
    await idle(page);
    // the new page keeps where the last one was scrolled to: start from its top
    await page.mouse.move(window.width / 2, window.height / 2);
    for (let scrolls = 0; scrolls < 20; scrolls++) await page.mouse.wheel(0, -1000);
    await page.waitForTimeout(300);
  }
  throw new Error('not found on any page');
}
