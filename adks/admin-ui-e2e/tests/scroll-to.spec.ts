import { expect, Page, test } from '@playwright/test';
import { scrollTo } from './support/admin';

/** scrollTo, which the other tests find what they click with, against plain pages drawn here: it needs no FeatureHub. */

/** A window with a button [top] pixels down it, which scrolls only if [scrolls]. */
async function show(page: Page, top: number, scrolls: boolean) {
  await page.setViewportSize({ width: 800, height: 600 });
  await page.setContent(`<body style="margin: 0; height: 2000px; overflow: ${scrolls ? 'auto' : 'hidden'}">
    <flt-semantics></flt-semantics>
    <button style="position: absolute; top: ${top}px; height: 40px">Kwong Pastry</button></body>`);
  return page.getByRole('button', { name: 'Kwong Pastry' });
}

test('a control further down is scrolled to until all of it can be seen', async ({ page }) => {
  const button = await show(page, 1500, true);
  await scrollTo(page, button);
  await expect(button).toBeInViewport({ ratio: 1 });
});

test('a control that only part of can be brought into the window is an error', async ({ page }) => {
  const button = await show(page, 580, false);
  await expect(scrollTo(page, button)).rejects.toThrow('can be seen');
});
