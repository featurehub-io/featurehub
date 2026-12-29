import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded } from './support/mr';
import { choose, idle, menuOption, selectPortfolio, signIn, typeInto } from './support/admin';

/** The HTTP headers a webhook is sent with, typed into their table: added, renamed and removed, as MR stores them. */

let mr: MrApi;
let seeded: Seeded;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterAll(async () => {
  await mr?.dispose();
});

async function storedHeaders(): Promise<Record<string, string>> {
  const response = await mr.send('GET', `/environment/${seeded.environment.id}?includeDetails=true`);
  const info: Record<string, string> = (await response.json()).webhookEnvironmentInfo ?? {};
  const prefix = 'webhook.features.headers.';
  return Object.fromEntries(Object.entries(info).filter(([key]) => key.startsWith(prefix))
    .map(([key, value]) => [key.substring(prefix.length), value]));
}

async function save(page: Page) {
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await idle(page);
}

test('a webhook\'s headers are added, renamed and removed', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'integrations').click();
  await idle(page);
  await page.getByText('Configuration').first().click();

  await typeInto(page, page.getByRole('textbox', { name: 'Webhook URL' }), 'https://kwong.example/hook');
  await page.getByRole('button', { name: 'Add HTTP Header' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'HTTP Header' }), 'X-Tofu');
  await typeInto(page, page.getByRole('textbox', { name: 'Value' }), 'silken');
  await save(page);
  await expect.poll(storedHeaders).toEqual({ 'X-Tofu': 'silken' });

  await typeInto(page, page.getByRole('textbox', { name: 'HTTP Header' }), 'X-Laksa');
  await save(page);
  await expect.poll(storedHeaders).toEqual({ 'X-Laksa': 'silken' });

  await page.getByRole('button', { name: 'Remove HTTP header' }).click();
  await save(page);
  await expect.poll(storedHeaders).toEqual({});
});
