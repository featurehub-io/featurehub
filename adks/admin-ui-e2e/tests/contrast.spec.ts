import { expect, test } from '@playwright/test';
import { contrastOf } from './support/admin';

/**
 * The contrast measure the dark mode tests rely on, against plain pages drawn here: it needs no FeatureHub. A control
 * with one clear piece of text and one faint one must come out faint, whichever is which.
 */

const font = 'font: 16px sans-serif; line-height: 22px';

async function measure(page: import('@playwright/test').Page, html: string) {
  await page.setContent(`<body style="margin: 0; background: #1e1e2a">
    <div id="control" style="display: inline-block; padding: 12px; width: 420px; ${font}">${html}</div></body>`);
  return contrastOf(page, page.locator('#control'));
}

test('clear text on a dark background is readable', async ({ page }) => {
  expect(await measure(page, '<div style="color: #e6e6f0">kwong pastry</div>')).toBeGreaterThan(10);
});

test('a faint description under a clear title is faint', async ({ page }) => {
  expect(await measure(page, `
    <div style="color: #ffffff">features</div>
    <div style="color: #3a3a48">Creating, changing and deleting features</div>`)).toBeLessThan(2);
});

test('faint text inside a clear border, beside a clear checkbox, is faint', async ({ page }) => {
  expect(await measure(page, `
    <div style="display: flex; align-items: center; gap: 24px; border: 1px solid #ffffff; padding: 8px">
      <div style="width: 16px; height: 16px; border: 2px solid #ffffff; flex: none"></div>
      <div style="color: #3a3a48">chago laptop</div>
    </div>`)).toBeLessThan(2);
});

test('a clear line above a faint one, as a label over a value, is faint', async ({ page }) => {
  expect(await measure(page, `
    <div style="color: #ffffff; font-size: 12px">Token name</div>
    <div style="color: #3a3a48">chago laptop</div>
    <div style="color: #ffffff; font-size: 12px">What it is for</div>`)).toBeLessThan(2);
});

test('a rounded border\'s corners are not taken for faint text', async ({ page }) => {
  expect(await measure(page, `
    <div style="display: inline-block; border: 1px solid #6a6a80; border-radius: 10px; padding: 6px 14px; color: #ffffff">
      Features</div>`)).toBeGreaterThan(10);
});

test('a faint word beside a clear one on the same line is faint', async ({ page }) => {
  expect(await measure(page, `
    <div style="color: #ffffff"><span style="color: #3a3a48">chago</span> laptop</div>`)).toBeLessThan(2);
  expect(await measure(page, `
    <div style="color: #ffffff">kwong <span style="color: #3a3a48">pastry</span></div>`)).toBeLessThan(2);
});

test('a box with no text in it is an error, not faint text', async ({ page }) => {
  await expect(measure(page, '<div style="height: 22px"></div>')).rejects.toThrow('no text');
  await expect(measure(page, '<div style="height: 40px; border: 1px solid #ffffff"></div>')).rejects.toThrow('no text');
});
