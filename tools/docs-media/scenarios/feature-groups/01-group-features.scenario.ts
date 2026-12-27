import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const group = 'Premium plan';
const strategy = 'Premium customers';

scenario({
  id: 'feature-groups/01-group-features',
  title: 'Turn several features on together',
  narration: {
    why: 'Our premium plan has two features that belong together. A feature group gives them one strategy.',
    create: 'On the feature groups page, in production, create a feature group.',
    name: 'Give it a name, and a description that tells your colleagues who it is for.',
    manage: 'Open the group to add its features.',
    add: 'Select each feature, and add it to the group. A feature can be in other groups too.',
    values: 'Then choose the value the group gives each of them. We turn both on.',
    strategy: 'Now say who gets them. Add a rollout strategy, with a custom rule. Its key is plan, it is a string, and it has to equal premium. '
      + 'Your application tells FeatureHub which plan a customer is on.',
    apply: 'Add the strategy, and apply all changes.',
    done: 'Everybody on the premium plan now has both. When the plan gets a new feature, just add it to the group.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('出張管理', '法人のお客様の出張予約と経費精算');
    const values = { development: true, test: true, production: false };
    await world.feature(application, { key: 'EXPENSE_REPORTS', name: '経費レポート', values });
    await world.feature(application, { key: 'TEAM_CALENDAR', name: 'チームカレンダー', values });
    await world.feature(application, { key: 'TRAVEL_POLICY', name: '出張規程', values });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('create', async () => {
      await ui.click(ui.menu('Feature Groups'));
      await expect(ui.button('Policy: production production')).toBeVisible();
      await ui.click(ui.button('Create feature group'));
    });
    await say('name', async () => {
      await ui.type(ui.field('Feature group name'), group);
      await ui.type(ui.field('Feature group description'), 'For customers who pay for premium');
    });
    const create = ui.button('Create');
    await shot('fg-create', {
      around: [ui.page.getByText('Create new Feature Group').last(), ui.field('Feature group name'), create], margin: 26,
    });
    await say('manage', async () => {
      await ui.click(create);
      await ui.click(ui.button('Show more'));
      await ui.click(ui.page.getByRole('menuitem', { name: 'Manage Group' }));
    });
    await say('add', async () => {
      for (const feature of ['経費レポート', 'チームカレンダー']) {
        await ui.pick(ui.button(/^(Select feature to add|経費レポート)$/), feature);
        await ui.click(ui.button('Add Feature'));
        await expect(ui.button(`Remove ${feature}`)).toBeVisible();
      }
    });
    await say('values', async () => {
      for (let i = 0; i < 2; i++) await ui.pick(ui.button(/^Off$/i), 'On');
    });
    await shot('fg-add-feature', { pageOnly: true, bottom: 560 });
    await say('strategy', async () => {
      await ui.click(ui.button('Add rollout strategy'));
      await ui.type(ui.field('Split strategy name'), strategy);
      await ui.click(ui.button('+ CUSTOM'));
      await ui.type(ui.field('Custom key'), 'plan');
      await ui.pick(ui.button('Select value type'), 'string');
      await ui.pick(ui.button('Select condition'), 'equals');
      await ui.type(ui.field('Custom value(s)'), 'premium');
      await ui.click(ui.button('Add').first());
      await expect(ui.page.getByRole('checkbox', { name: 'premium' })).toBeVisible();
    });
    await shot('fg-add-rollout-strat', { around: ui.strategyDialog('Edit split targeting rules', ui.button('Add').last()), margin: 26 });
    await say('apply', async () => {
      await ui.click(ui.button('Add').last());
      await ui.click(ui.button('Apply all changes'));
      await ui.settled();
    });
    await say('done');
  },
});
