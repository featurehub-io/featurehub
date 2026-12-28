import { expect, test } from '@playwright/test';
import { MrApi, Seeded } from './support/mr';
import { idle, menuOption, selectPortfolio, signIn, typeInto } from './support/admin';

/** Looking at a webhook that was sent, and then changing how they are sent. */

let mr: MrApi;
let seeded: Seeded;
const key = 'kwong_pastry_oven';

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
  await mr.createFeature(seeded.application.id, key);
});

test.afterAll(async () => {
  await mr?.dispose();
});

async function environment(): Promise<any> {
  return (await mr.send('GET', `/environment/${seeded.environment.id}?includeDetails=true`)).json();
}

test('the page can still be typed in after a webhook\'s details are closed', async ({ page }) => {
  // nothing listens there: a message that couldn't be delivered is in the history too
  const { version, webhookEnvironmentInfo = {} } = await environment();
  const saved = await mr.send('PUT', `/application/${seeded.application.id}/environment`, {
    id: seeded.environment.id, version, webhookEnvironmentInfo: {
      ...webhookEnvironmentInfo, 'webhook.features.enabled': 'true', 'webhook.features.endpoint': 'http://localhost:9/tofu',
    },
  });
  expect(saved.ok(), `saving the webhook: ${saved.status()} ${await saved.text()}`).toBeTruthy();
  await mr.unlockFeatureValue(seeded.environment.id, key);
  await expect.poll(async () => (await (await mr.send('GET', `/webhooks/${seeded.environment.id}`)).json()).results?.length ?? 0,
    { timeout: 30_000 }).toBeGreaterThan(0);

  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'integrations').click();
  await idle(page);

  await page.getByRole('button', { name: 'View webhook details' }).first().click();
  await expect(page.getByRole('button', { name: 'Close', exact: true })).toBeVisible();
  await idle(page);
  await page.getByRole('button', { name: 'Close', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Close', exact: true })).toHaveCount(0);
  await idle(page);

  await page.getByText('Configuration').first().click();
  await typeInto(page, page.getByRole('textbox', { name: 'Webhook URL' }), 'https://kwong.example/hook');
  await page.getByRole('button', { name: 'Save', exact: true }).click();
  await idle(page);
  await expect.poll(async () => (await environment()).webhookEnvironmentInfo['webhook.features.endpoint'])
    .toBe('https://kwong.example/hook');
});
