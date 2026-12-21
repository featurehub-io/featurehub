import { expect, Locator, Page, test } from '@playwright/test';
import { superuser } from './mr';
import { signedIn, usingToken } from './token';

/**
 * Types [text] into a Flutter text field. The element Playwright finds mirrors the field: Flutter moves its own input
 * element onto a field when it gets focus, and only reads what is typed there. So click in, then type real key
 * presses into whatever has the focus.
 */
export async function typeInto(page: Page, field: Locator, text: string) {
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
    // no password sign-in: start with the session of the person FEATUREHUB_TOKEN belongs to (see token.ts)
    await page.context().addCookies([{ name: signedIn.cookie, value: signedIn.token!, url: test.info().project.use.baseURL! }]);
    await page.goto('/?accessibility=on');
    await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible({ timeout: 30_000 });
    return;
  }
  await page.goto('/?accessibility=on');
  await typeInto(page, page.getByRole('textbox', { name: 'Email address' }), as.email);
  await typeInto(page, page.getByRole('textbox', { name: 'Password' }), as.password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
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
 * is scrolled with the mouse wheel until the option is there. Unlike [chooseIn] it does not check the opener afterwards:
 * use it for a picker whose button is named by its hint, which changes once something is picked.
 */
export async function pickFromMenu(page: Page, opener: Locator, option: string) {
  await opener.first().click(); // a Flutter dropdown is a button inside a button of the same name

  const item = page.getByRole('menuitem', { name: option, exact: true })
    .or(page.getByRole('button', { name: option, exact: true })).last();
  const menu = page.getByRole('menu').or(page.getByRole('menuitem').first()).first();
  await menu.waitFor();
  const box = (await menu.boundingBox())!;
  for (let scrolls = 0; scrolls < 50 && !(await item.isVisible()); scrolls++) {
    await page.mouse.move(box.x + box.width / 2, box.y + Math.min(box.height / 2, 100));
    await page.mouse.wheel(0, 300);
    await page.waitForTimeout(100);
  }
  await item.click();
}

/** Makes [portfolio] the current one, through the portfolio selector at the top of the menu. */
export async function selectPortfolio(page: Page, portfolio: string) {
  await choose(page, 'portfolio-selector', portfolio);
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

/**
 * Every option the menu on the left can have, by its accessible name, apart from the portfolio selector. The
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
  portfolios: 'Portfolios',
  users: 'Users',
  adminServiceAccounts: 'Admin Service Accounts',
} as const;

export type MenuOption = keyof typeof menuOptions;

/** The menu on the left: the group that holds the portfolio selector. */
export function menu(page: Page) {
  return page.getByRole('group').filter({ has: page.getByTestId('portfolio-selector') }).first();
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
  await choose(page, 'application-selector', application);
  await idle(page);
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
  await page.keyboard.press('Escape');
  const dismiss = page.getByRole('group', { name: 'Dismiss menu' })
    .or(page.getByRole('button', { name: 'Dismiss menu' }));
  if (await dismiss.count() > 0) {
    await page.mouse.click(700, 880);
  }
  await expect(page.getByRole('menuitem')).toHaveCount(0);
}
