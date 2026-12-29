import { expect, test } from '@playwright/test';
import { MrApi, uniqueSuffix } from './support/mr';
import { escapeRegExp, idle, menuOption, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * Adding people to a group: several can be added one after the other, without going back to the field between them.
 * Seeded through the MR API; the members are added in the Admin UI.
 */

let mr: MrApi;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
});

test.afterAll(async () => {
  await mr?.dispose();
});

for (const how of ['clicking', 'pressing Enter'] as const) {
  test(`two people are added to a group one after the other, ${how} to add them`, async ({ page }) => {
    const seeded = await mr.seedApplicationWithServiceAccount();
    const group = await mr.createGroup(seeded.portfolio.id, `Kwong pastry bakers ${uniqueSuffix()}`);
    const people = [
      await mr.createPerson(`Lingling Kwong ${uniqueSuffix()}`, []),
      await mr.createPerson(`Orm Kornaphat ${uniqueSuffix()}`, []),
    ];

    await signIn(page);
    await selectPortfolio(page, seeded.portfolio.name);
    await menuOption(page, 'groups').click();
    await page.getByTestId(`group-select-${group.name}`).click();
    await idle(page);
    const search = page.getByRole('textbox', { name: 'Find or add someone by name or email' });
    // only once: after adding someone, the next name is typed straight on
    await typeInto(page, search, '');

    for (const person of people) {
      await expect(search).toBeFocused();
      await page.keyboard.type(person.email);
      const add = page.getByTestId(`group-member-add-${person.email}`);
      await expect(add).toBeVisible();
      if (how === 'clicking') await add.click();
      else await page.keyboard.press('Enter');
      await expect(page.getByTestId(`group-member-remove-${person.email}`)).toBeVisible();
      await expect(add).toHaveCount(0);
    }

    await expect.poll(async () => (await mr.groupMemberEmails(group.id)).sort())
      .toEqual(people.map((p) => p.email).sort());

    // the list keeps up, and says the same when it is read again
    const inList = page.getByTestId(`group-select-${group.name}`);
    const twoMembers = new RegExp(`${escapeRegExp(group.name)}\\s+2 members`);
    await expect(inList).toHaveAccessibleName(twoMembers);
    await page.reload();
    await expect(inList).toHaveAccessibleName(twoMembers);
  });
}
