import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { custom, people } from '../../src/world';

const strategy = 'Beta testers';
const key = 'PRICE_ALERTS';

scenario({
  id: 'strategies/05-application-strategies',
  title: 'Share a strategy between features',
  narration: {
    why: 'The same people often try all of our new features. An application strategy describes them once, for every feature.',
    page: 'They are on the application strategies page. Create a new one.',
    name: 'We call it beta testers.',
    rule: 'They are the people whose programme is beta. That is a custom rule. Its key is programme, it is a string, and it has to equal beta. '
      + 'Your application tells FeatureHub who is in the programme.',
    save: 'Add it, and it is ready to use.',
    feature: 'Now to a feature. Open its value, and show the available application strategies.',
    assign: 'Select beta testers, and add the strategy.',
    serve: 'The value is this feature\'s own. Turn it on for them, and save.',
    used: 'Back on the page, you can see how many feature values use it.',
    done: 'Change the strategy here, and it changes for all of them at once.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Preisvergleich', 'Flüge und Hotels im Preisvergleich');
    await world.feature(application, { key, name: 'Preisalarm', values: { development: true, test: true, production: false } });
    await world.feature(application, { key: 'FLEXIBLE_DATES', name: 'Flexible Reisedaten', values: { development: true, test: false, production: false } });
    await world.applicationStrategy(application, { name: 'Employees', rules: [custom('account', 'employee')] });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    const row = ui.page.getByRole('row', { name: new RegExp(`^${strategy} `) });
    await say('why');
    await say('page', async () => {
      await ui.click(ui.menu('Application Strategies'));
      await ui.click(ui.button('Create new strategy'));
    });
    await say('name', () => ui.type(ui.field('Split strategy name'), strategy));
    await say('rule', async () => {
      await ui.click(ui.button('+ CUSTOM'));
      await ui.type(ui.field('Custom key'), 'programme');
      await ui.pick(ui.button('Select value type'), 'string');
      await ui.pick(ui.button('Select condition'), 'equals');
      await ui.type(ui.field('Custom value(s)'), 'beta');
      await ui.click(ui.button('Add').first());
      await expect(ui.page.getByRole('checkbox', { name: 'beta' })).toBeVisible();
    });
    await shot('app-strategy-create', { pageOnly: true });
    await say('save', async () => {
      await ui.click(ui.button('Add').last());
      await expect(row).toBeVisible();
    });
    await say('feature', async () => {
      await ui.click(ui.menu('Features'));
      await ui.settled();
      await ui.openValue(key, 'production');
      await ui.click(ui.button('Show available app strategies'));
    });
    await say('assign', async () => {
      await ui.pick(ui.button('Select strategy to add'), strategy);
      await ui.click(ui.button('Add Strategy'));
    });
    await say('serve', async () => {
      await ui.serve(strategy, 'On');
      await shot('apps-strategy-assign', { pageOnly: true });
      await ui.saveValue();
    });
    await say('used', async () => {
      await ui.click(ui.menu('Application Strategies'));
      await expect(row).toContainText('feature values: 1');
    });
    await say('done');
    await shot('app-strategy-landing', { pageOnly: true, bottom: 480 });
  },
});
