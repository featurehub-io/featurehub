import { test } from '@playwright/test';
import { mode, server } from './settings';
import { Crop, takeShot } from './shot';
import { SignOn } from './sign-on';
import { Ui } from './ui';
import { World } from './world';
import type { Clip } from './speech';

export interface Stage<Line extends string> {
  ui: Ui;
  world: World;
  /**
   * Says a line of the narration while [action] is done. The next line starts when both have finished, so what is
   * said always has the time it needs.
   */
  say(line: Line, action?: () => Promise<unknown>): Promise<void>;
  /** Takes a screenshot for the documentation. In a video it does nothing. */
  shot(name: string, crop?: Crop): Promise<void>;
}

export interface Scenario<Line extends string> {
  /** The video's folder and file name: its area, and a number that puts it in order from simple to complex. */
  id: string;
  title: string;
  /** What is said, in the order it is said, by the name [Stage.say] is given. */
  narration: Record<Line, string>;
  /** It shows a FeatureHub that nobody has set up: playwright.config.ts has to play it before all others. */
  fromEmpty?: boolean;
  /**
   * It is about signing in with a company's own accounts: it has a Keycloak, and an empty FeatureHub with these settings,
   * to itself. It has to be in scenarios/single-sign-on, whose browser is sent to them.
   */
  signOn?: Record<string, string>;
  /** Makes what the scenario needs, before the recording starts. Only one with [signOn] has the last of these. */
  prepare?: (world: World, ui: Ui, signOn: SignOn) => Promise<void>;
  play(stage: Stage<Line>): Promise<void>;
}

export function scenario<Line extends string>(it: Scenario<Line>) {
  test(`${it.id}: ${it.title}`, async ({ page }) => {
    const spoken = mode === 'video' ? (await import('./speech')).speak(it.narration) : new Map<string, Clip[]>();
    // the Admin UI keeps its theme here
    await page.addInitScript((dark) => localStorage.setItem('flutter.isDark', String(dark)), mode === 'dark');
    // a browser has no clipboard for a page that isn't https, which the copy buttons need
    await page.addInitScript(() => {
      let copied = '';
      const clipboard = { writeText: async (text: string) => { copied = text; }, readText: async () => copied };
      if (!navigator.clipboard) Object.defineProperty(navigator, 'clipboard', { value: clipboard });
    });
    const signOn = it.signOn && await SignOn.start(it.signOn);
    // Keycloak's own pages are light or dark as the computer is
    if (signOn && mode === 'dark') await page.emulateMedia({ colorScheme: 'dark' });
    const world = new World(signOn?.server ?? server);
    const ui = new Ui(page);
    const unsaid = new Set<string>(Object.keys(it.narration));
    const recorder = mode === 'video' ? new (await import('./recorder')).Recorder(page) : undefined;

    try {
      if (it.fromEmpty && await world.isSetUp()) throw new Error('this needs an empty FeatureHub: use bin/run.sh');
      await it.prepare?.(world, ui, signOn!);
      if (recorder) {
        await ui.settled();
        await page.screencast.showActions({
          cursor: 'pointer', duration: 700,
          style: { title: 'display: none', point: 'width: 28px; height: 28px; border-radius: 50%; background: rgba(33, 126, 231, .35)' },
        });
        await recorder.start();
        await page.screencast.showChapter(it.title, { duration: 2200 });
        await page.waitForTimeout(400);
      }
      await it.play({
        ui, world,
        say: async (line, action) => {
          if (!unsaid.delete(line)) throw new Error(`"${line}" is said twice, or is not in the narration`);
          const until = recorder?.say(spoken.get(line)!) ?? 0;
          await action?.();
          if (recorder) await page.waitForTimeout(Math.max(0, until - recorder.now()) * 1000 + 500);
        },
        shot: async (name, crop) => {
          if (mode !== 'video') await takeShot(ui, name, crop);
        },
      });
      if (unsaid.size > 0) throw new Error(`never said: ${[...unsaid].join(', ')}`);
      if (recorder) {
        await page.waitForTimeout(1000);
        console.log(`    ${await recorder.save(it.id)}`);
      }
    } finally {
      recorder?.dispose();
      await world.dispose();
      await signOn?.stop();
    }
  });
}
