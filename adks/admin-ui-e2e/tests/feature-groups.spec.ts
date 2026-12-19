import { expect, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { choose, idle, menuOption, pickFromMenu, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * Feature groups, as the superuser (on SaaS, the person FEATUREHUB_SAAS_TOKEN belongs to): one is renamed, given
 * features with values and a strategy that serves them, and deleted. Creating one is in portfolio-pages.spec.ts.
 * A group belongs to one environment: those made here are in the seeded "production".
 */

let mr: MrApi;
let seeded: Seeded;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterAll(async () => {
  await mr?.dispose();
});

async function openFeatureGroups(page: Page) {
  await signIn(page);
  await idle(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'featureGroups').click();
  await choose(page, 'application-selector', seeded.application.name);
  await idle(page);
}

/** A group's card, which is named by everything on it, starting with its name and description. */
function card(page: Page, name: string) {
  const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return page.getByRole('group', { name: new RegExp(`^${escaped} `) });
}

/** Picks [item] (Manage Group, Edit or Delete) from the "Show more" menu of the group called [name]. */
async function groupMenu(page: Page, name: string, item: 'Manage Group' | 'Edit' | 'Delete') {
  const showMore = card(page, name).getByRole('button', { name: 'Show more' });
  // The menu is only there for someone who can change values in the environment. The page works that out once, when
  // the application is picked, from the environment it has then: if that is not yet the one shown (or is left from
  // another application), the menu is missing until the page is reloaded. A known Admin UI race, which this shows.
  await expect(showMore, 'the group has no "Show more" menu: the Feature Groups page checked permissions for the wrong '
    + 'environment (FeatureGroupsBloc.getPermissions uses currentEnvId before the environment is chosen)').toBeVisible();
  await showMore.click();
  await page.getByRole('menuitem', { name: item }).click();
}

test('a feature group is renamed and given a new description', async ({ page }) => {
  const group = await mr.createFeatureGroup(seeded.application.id, seeded.environment.id, `Breakfast ${uniqueSuffix()}`);
  const newName = `Brunch ${uniqueSuffix()}`;
  await openFeatureGroups(page);

  await groupMenu(page, group.name, 'Edit');
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Edit Feature Group' });
  await typeInto(page, dialog.getByRole('textbox', { name: 'Feature group name' }), newName);
  await typeInto(page, dialog.getByRole('textbox', { name: 'Feature group description' }), 'jok and patongo late');
  await dialog.getByRole('button', { name: 'Update', exact: true }).click();

  await expect(card(page, newName)).toHaveAccessibleName(new RegExp(`^${newName} jok and patongo late`));
  await expect.poll(async () => {
    const saved = await mr.featureGroup(seeded.application.id, group.id);
    return { name: saved.name, description: saved.description };
  }).toEqual({ name: newName, description: 'jok and patongo late' });
});

test('a feature group is given two features, their values, and a strategy for Thailand', async ({ page }) => {
  const group = await mr.createFeatureGroup(seeded.application.id, seeded.environment.id, `Lunch ${uniqueSuffix()}`);
  const flag = `khao_man_gai_${uniqueSuffix()}`;
  const text = `lunch_special_${uniqueSuffix()}`;
  await mr.createFeature(seeded.application.id, flag);
  await mr.unlockFeatureValue(seeded.environment.id, flag); // a flag starts locked, and a locked value can't be set
  await mr.createFeature(seeded.application.id, text, 'STRING');
  const strategy = `Isaan lunch ${uniqueSuffix()}`;

  await openFeatureGroups(page);
  await groupMenu(page, group.name, 'Manage Group');
  await idle(page);

  // the picker is named by its hint until a feature is picked, then by the feature it last picked
  let picker = page.getByRole('button', { name: 'Select feature to add' });
  for (const key of [flag, text]) {
    await pickFromMenu(page, picker, key);
    await page.getByRole('button', { name: 'Add Feature' }).click();
    await expect(page.getByRole('button', { name: `Remove ${key}` })).toBeVisible();
    picker = page.getByRole('button', { name: key, exact: true });
  }

  // the flag's value is a dropdown in its row, the string's a text field
  const flagRow = page.getByRole('group').filter({ has: page.getByRole('button', { name: `Remove ${flag}` }) }).last();
  await pickFromMenu(page, flagRow.getByRole('button', { name: 'Off' }), 'On');
  await typeInto(page, page.getByRole('textbox', { name: 'Enter string value' }), 'som tam');

  await page.getByRole('button', { name: 'Add rollout strategy' }).click();
  const dialog = page.getByRole('alertdialog').filter({ hasText: 'Edit split targeting rules' });
  await typeInto(page, dialog.getByRole('textbox', { name: 'Split strategy name' }), strategy);
  await dialog.getByRole('button', { name: '+ COUNTRY' }).click();
  await pickFromMenu(page, dialog.getByRole('button', { name: 'Select condition' }), 'equals');
  await pickFromMenu(page, dialog.getByRole('button', { name: 'Select Country' }), 'Thailand');
  await expect(page.getByRole('checkbox', { name: 'Thailand' })).toBeVisible();
  await dialog.getByRole('button', { name: 'Add', exact: true }).click();
  await expect(page.getByRole('button', { name: strategy })).toBeVisible();

  await page.getByRole('button', { name: 'Apply all changes' }).click();
  await expect(page.getByText(`Settings for group '${group.name}' have been updated`).first()).toBeVisible();

  await expect.poll(async () => {
    const saved = await mr.featureGroup(seeded.application.id, group.id);
    return {
      features: Object.fromEntries(saved.features.map(f => [f.key, f.value])),
      strategies: (saved.strategies ?? []).map(s => ({
        name: s.name,
        rules: (s.attributes ?? []).map(a => `${a.fieldName} ${a.conditional} ${a.values.join(',').toLowerCase()}`),
      })),
    };
  }).toEqual({
    features: { [flag]: true, [text]: 'som tam' },
    strategies: [{ name: strategy, rules: ['country EQUALS thailand'] }],
  });

  // the card counts its features and shows its strategy is set
  await menuOption(page, 'featureGroups').click();
  await idle(page);
  await expect(card(page, group.name)).toHaveAccessibleName(/Features\s*2/);
  await expect(card(page, group.name)).toHaveAccessibleName(/active/);
});

test('a feature group is deleted', async ({ page }) => {
  const group = await mr.createFeatureGroup(seeded.application.id, seeded.environment.id, `Dinner ${uniqueSuffix()}`);
  await openFeatureGroups(page);

  await groupMenu(page, group.name, 'Delete');
  await page.getByRole('button', { name: 'Delete', exact: true }).click();

  await expect(page.getByText(`Feature group '${group.name}' deleted!`).first()).toBeVisible();
  await expect(card(page, group.name)).toHaveCount(0);
  await expect.poll(() => mr.featureGroupNames(seeded.application.id)).not.toContain(group.name);
});
