import { expect, Page } from '@playwright/test';
import { superuser } from './mr';

/** Opens the Admin UI with accessibility on (so its controls are in the DOM) and signs in as the superuser. */
export async function signIn(page: Page) {
  await page.goto('/?accessibility=on');
  await page.getByRole('textbox', { name: 'Email address' }).fill(superuser.email);
  await page.getByRole('textbox', { name: 'Password' }).fill(superuser.password);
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
