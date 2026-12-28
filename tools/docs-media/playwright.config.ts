import { defineConfig } from '@playwright/test';
import { address, directoryAddress, directoryPort, mode, server, signOnPort } from './src/settings';

/** Has the browser find [names] on this computer, at a port each. */
const resolving = (names: Record<string, string | number>) => ({
  args: [`--host-resolver-rules=${Object.entries(names).map(([url, port]) => `MAP ${new URL(url).host} 127.0.0.1:${port}`).join(',')}`],
});

/**
 * Not a test suite: each "test" is a scenario that shows how to do something. bin/run.sh runs them, against an empty
 * party server, once for each of the modes in src/settings.ts.
 */
export default defineConfig({
  testDir: './scenarios',
  testMatch: '**/*.scenario.ts',
  timeout: mode === 'video' ? 15 * 60_000 : 3 * 60_000,
  expect: { timeout: 15_000 },
  // in order, one at a time: they share one FeatureHub, and a recording needs the machine to itself
  fullyParallel: false,
  workers: 1,
  retries: 0,
  reporter: [['list']],
  // in this order: the first needs a FeatureHub that nobody has set up
  projects: [
    { name: 'empty', testMatch: '**/*first-run.scenario.ts' },
    { name: 'set up', testIgnore: ['**/*first-run.scenario.ts', '**/single-sign-on/*'] },
    // these have a FeatureHub each: see src/sign-on.ts
    {
      name: 'single sign-on', testMatch: '**/single-sign-on/*.scenario.ts',
      use: { launchOptions: resolving({ [address]: signOnPort, [directoryAddress]: directoryPort }) },
    },
  ],
  use: {
    baseURL: address,
    launchOptions: resolving({ [address]: new URL(server).port }),
    testIdAttribute: 'flt-semantics-identifier',
    viewport: { width: 1440, height: 810 },
    // screenshots are twice as sharp as the page; a video is 1920x1080
    deviceScaleFactor: mode === 'video' ? 4 / 3 : 2,
    locale: 'en-GB',
    timezoneId: 'UTC',
    // a control that isn't there is reported soon, not when the whole scenario has run out of time
    actionTimeout: 20_000,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
});
