import { expect, test } from '@playwright/test';
import { MrApi, uniqueSuffix } from './support/mr';
import { choose, idle, menuOption, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * Adding people to a group: several can be chosen one after the other before they are added. Seeded through the MR
 * API; the members are added in the Admin UI.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

for (const how of ['clicking', 'pressing Enter'] as const) {
  test(`two people are added to a group in one go, ${how} to choose them`, async ({ page }) => {
    const seeded = await mr.seedApplicationWithServiceAccount();
    const group = await mr.createGroup(seeded.portfolio.id, `Kwong pastry bakers ${uniqueSuffix()}`);
    const people = [
      await mr.createPerson(`Lingling Kwong ${uniqueSuffix()}`, []),
      await mr.createPerson(`Orm Kornaphat ${uniqueSuffix()}`, []),
    ];

    await signIn(page);
    await selectPortfolio(page, seeded.portfolio.name);
    await menuOption(page, 'groups').click();
    await choose(page, 'group-selector', group.name);
    await idle(page);
    await page.getByRole('button', { name: 'Add members' }).click();
    const search = page.getByRole('textbox', { name: 'Enter members to add to group...' });
    // only once: after choosing someone, the next name is typed straight on
    await typeInto(page, search, '');

    for (const person of people) {
      await expect(search).toBeFocused();
      await page.keyboard.type(person.email);
      const suggestion = page.getByRole('button', { name: `${person.name} ${person.email}` });
      await expect(suggestion).toBeVisible();
      if (how === 'clicking') await suggestion.click();
      else await page.keyboard.press('Enter');
      await expect(page.getByRole('checkbox', { name: `${person.name} (${person.email})` })).toBeVisible();
      await expect(suggestion).toHaveCount(0);
    }

    await page.getByRole('button', { name: 'Add to group' }).click();
    await expect.poll(async () => (await mr.groupMemberEmails(group.id)).sort())
      .toEqual(people.map((p) => p.email).sort());
  });
}
