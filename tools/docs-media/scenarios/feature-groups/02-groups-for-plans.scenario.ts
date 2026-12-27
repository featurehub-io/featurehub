import { scenario } from '../../src/scenario';
import { custom, people } from '../../src/world';

const key = 'SAVED_TRIPS';

scenario({
  id: 'feature-groups/02-groups-for-plans',
  title: 'Give each plan its own values',
  narration: {
    why: 'We have three plans: free, business and enterprise. Each of the paid ones has a feature group.',
    groups: 'Both groups have a strategy, so they are shown as active.',
    console: 'In the features console, you see what the groups do for each feature.',
    limit: 'Everybody can save 5 trips. Business customers get 50, and enterprise customers a thousand.',
    open: 'Open the value to see it in detail.',
    readOnly: 'The values of a group are changed in the group. This arrow takes you there.',
    change: 'Business customers asked for more. We change 50 to 100, and apply all changes.',
    done: 'That is all. Every business customer now has room for 100 trips.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Planificador de viajes', 'Itinerarios para particulares y empresas');
    await world.feature(application, { key, name: 'Viajes guardados', valueType: 'NUMBER', values: { development: 1000, test: 5, production: 5 } });
    await world.feature(application, { key: 'SHARED_ITINERARIES', name: 'Itinerarios compartidos', values: { development: true, test: true, production: false } });
    await world.featureGroup(application, 'production', 'Business', 'Para equipos pequeños',
      { [key]: 50, SHARED_ITINERARIES: true }, { name: 'Business customers', rules: [custom('plan', 'business')] });
    await world.featureGroup(application, 'production', 'Enterprise', 'Para grandes empresas',
      { [key]: 1000, SHARED_ITINERARIES: true }, { name: 'Enterprise customers', rules: [custom('plan', 'enterprise')] });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
    await ui.click(ui.menu('Feature Groups'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('groups');
    await shot('fg-main-screen', { pageOnly: true, bottom: 480 });
    await say('console', async () => {
      await ui.click(ui.menu('Features'));
      await ui.settled();
      await ui.showStrategies(2);
    });
    await say('limit');
    await shot('fg-dashboard-view', { pageOnly: true, bottom: 620 });
    await say('open', () => ui.openValue(key, 'production'));
    await shot('fg-view-from-dashboard', { pageOnly: true });
    await say('readOnly', async () => {
      const arrow = ui.button('Edit Strategy Settings').first();
      await ui.scrollTo(arrow);
      await ui.click(arrow);
    });
    await say('change', async () => {
      await ui.type(ui.page.getByRole('textbox').first(), '100');
      await ui.click(ui.button('Apply all changes'));
      await ui.settled();
    });
    await say('done');
  },
});
