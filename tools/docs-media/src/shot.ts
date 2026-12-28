import * as fs from 'fs';
import * as path from 'path';
import { expect, Locator } from '@playwright/test';
import pixelmatch from 'pixelmatch';
import { PNG } from 'pngjs';
import { imagesFolder, mode } from './settings';
import { Ui } from './ui';

export interface Crop {
  /** The picture is the smallest rectangle around all of these, or the whole window if there are none. */
  around?: Locator[];
  /** How much of what is around them to include. */
  margin?: number;
  /** Only the page itself, without the bar at the top and the menu on the left. */
  pageOnly?: boolean;
  /** Cut off everything below this many pixels from the top of the window. */
  bottom?: number;
}

/**
 * Takes the picture docs/modules/ROOT/images/[name]-light.png, or -dark.png. A file that already looks the same is left
 * as it is, so that making them all again only changes, in git, what has changed on the screen.
 */
export async function takeShot(ui: Ui, name: string, crop: Crop = {}) {
  const { page } = ui;
  const window = page.viewportSize()!;
  await page.mouse.move(window.width - 2, window.height - 2); // so nothing is drawn as pointed at
  // the message that something was saved covers the bottom of the window for a few seconds
  await expect(page.getByText(/ (created|updated|deleted|restored)!$| was successfully updated$/)).toHaveCount(0);
  await ui.settled();

  let clip = { x: 0, y: 0, width: window.width, height: crop.bottom ?? window.height };
  if (crop.around) {
    const boxes = await Promise.all(crop.around.map((l) => l.first().boundingBox()));
    boxes.forEach((box, i) => expect(box, `${name}: ${crop.around![i]} is on the page`).not.toBeNull());
    const margin = crop.margin ?? 16;
    const left = Math.max(0, Math.min(...boxes.map((b) => b!.x)) - margin);
    const top = Math.max(0, Math.min(...boxes.map((b) => b!.y)) - margin);
    const right = Math.min(window.width, Math.max(...boxes.map((b) => b!.x + b!.width)) + margin);
    const bottom = Math.min(crop.bottom ?? window.height, Math.max(...boxes.map((b) => b!.y + b!.height)) + margin);
    clip = { x: left, y: top, width: right - left, height: bottom - top };
  }
  if (crop.pageOnly) {
    // while something is open in front of the page, the menu can't be found, but it is always this big
    const menu = ui.id('side-menu');
    const { x, y, width } = await menu.count() ? (await menu.boundingBox())! : { x: 0, y: 56, width: 260 };
    const left = Math.max(clip.x, x + width);
    const top = Math.max(clip.y, y);
    clip = { x: left, y: top, width: clip.x + clip.width - left, height: clip.y + clip.height - top };
  }

  const file = path.join(imagesFolder, `${name}-${mode}.png`);
  const png = await page.screenshot({ clip });
  if (fs.existsSync(file) && looksTheSame(fs.readFileSync(file), png)) return;
  fs.writeFileSync(file, png);
}

function looksTheSame(before: Buffer, after: Buffer): boolean {
  const [a, b] = [PNG.sync.read(before), PNG.sync.read(after)];
  if (a.width !== b.width || a.height !== b.height) return false;
  // only as much as a blinking text cursor: a short word that changed is less than a thousand
  return pixelmatch(a.data, b.data, undefined, a.width, a.height, { threshold: 0.1 }) <= 400;
}
