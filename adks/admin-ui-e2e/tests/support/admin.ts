import { expect, Locator, Page } from '@playwright/test';
import { superuser } from './mr';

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

/** Opens the Admin UI with accessibility on (so its controls are in the DOM) and signs in as the superuser. */
export async function signIn(page: Page) {
  await page.goto('/?accessibility=on');
  await typeInto(page, page.getByRole('textbox', { name: 'Email address' }), superuser.email);
  await typeInto(page, page.getByRole('textbox', { name: 'Password' }), superuser.password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
}

/**
 * Picks [option] from a dropdown: the dropdown's tagged element is its button, its options open as a menu. Flutter
 * only mirrors the rows it has drawn, so a long menu is scrolled with the mouse wheel until the option is there.
 */
export async function choose(page: Page, dropdownTestId: string, option: string) {
  const dropdown = page.getByTestId(dropdownTestId);
  if (!(await dropdown.textContent() ?? '').includes(option)) {
    await dropdown.click();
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
  await expect(dropdown).toContainText(option);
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
