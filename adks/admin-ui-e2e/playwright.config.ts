import { defineConfig } from '@playwright/test';
import { proxy } from './tests/support/proxy';

/**
 * FEATUREHUB_ADMIN_URL is where the Admin UI is served from (party-server serves it alongside the MR API).
 * The Admin UI is Flutter, drawn onto a canvas: tests open it with ?accessibility=on so it mirrors its controls into
 * the DOM, and find them by role and name, or by the FHTestId ids it gives them (getByTestId).
 */
export default defineConfig({
  testDir: './tests',
  timeout: 60_000,
  expect: { timeout: 10_000 },
  // one test at a time: they share one superuser and one FeatureHub, and the Admin UI is heavy for a browser
  fullyParallel: false,
  workers: 1,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: process.env.FEATUREHUB_ADMIN_URL ?? 'http://localhost:8085',
    testIdAttribute: 'flt-semantics-identifier',
    viewport: { width: 1400, height: 900 },
    proxy,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
});
