import { expect, test } from '@playwright/test';
import { MrApi, Seeded } from './support/mr';
import { choose, selectApplication, selectPortfolio, setupStep, signIn } from './support/admin';

let mr: MrApi;
let seeded: Seeded;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterAll(async () => {
  await mr?.dispose();
});

test('setup progress shows service account access as done once it is given', async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);

  // the service account permissions page of the seeded application
  await page.getByRole('button', { name: 'Service account permissions' }).click();
  await selectApplication(page, seeded.application.name);

  await page.getByTestId('setup-progress-open').click();
  const step6 = setupStep(page, 'service-account-permission');
  await expect(step6).toHaveAccessibleName(/indexed$/);

  // give the service account read access to the environment and save
  await page.getByTestId(`sa-access-open-${seeded.serviceAccount.name}`).click();
  const view = page.getByTestId(`sa-level-${seeded.environment.name}-view`);
  await expect(view).not.toBeChecked();
  await view.click();
  await expect(view).toBeChecked();
  await page.getByTestId('sa-permissions-update').click();
  await expect(page.getByText(`Service account '${seeded.serviceAccount.name}' updated`).first()).toBeVisible();

  // without leaving the page or reloading it
  await expect(step6).toHaveAccessibleName(/complete$/);
});
