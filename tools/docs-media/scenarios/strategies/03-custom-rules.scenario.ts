import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const key = 'LOUNGE_ACCESS';
const strategy = 'Gold members in Spain and Mexico';

scenario({
  id: 'strategies/03-custom-rules',
  title: 'Target people by what your application knows',
  narration: {
    why: 'Rules can use anything your application knows about a person. Here, their level in our loyalty programme.',
    open: 'We open the value of lounge access in test, and add a rollout strategy.',
    custom: 'Choose a custom rule. Its key is the name your application gives this attribute: tier.',
    type: 'It is a string, and it has to equal one of our values.',
    values: 'We add gold, and then platinum. Either one will do, so there is no need for two strategies.',
    country: 'Now a second rule, for the country: Spain, or Mexico. We pick them from the list, so there is nothing to spell.',
    both: 'Every rule has to match. So these are gold or platinum members, who are in Spain or Mexico.',
    serve: 'Add the strategy, turn the feature on for them, and save.',
    sdk: 'Your application only has to send the tier and country of the person who is using it.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('App de viajeros', 'Vuelos, puertas de embarque y servicios del aeropuerto');
    await world.feature(application, { key, name: 'Acceso a salas VIP', values: { development: true, test: false } });
    await world.feature(application, { key: 'BOARDING_PASS', name: 'Tarjeta de embarque', values: { development: true, test: true, production: true } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    // the rule's own Add button comes before the one that adds the strategy
    const addValue = () => ui.click(ui.button('Add').first());
    await say('why');
    await say('open', async () => {
      await ui.openValue(key, 'test');
      await ui.click(ui.button('Add rollout strategy'));
      await ui.type(ui.field('Split strategy name'), strategy);
    });
    await say('custom', async () => {
      await ui.click(ui.button('+ CUSTOM'));
      await ui.type(ui.field('Custom key'), 'tier');
    });
    await say('type', async () => {
      await ui.pick(ui.button('Select value type'), 'string');
      await ui.pick(ui.button('Select condition'), 'equals');
    });
    await say('values', async () => {
      for (const value of ['gold', 'platinum']) {
        await ui.type(ui.field('Custom value(s)'), value);
        await addValue();
        await expect(ui.page.getByRole('checkbox', { name: value })).toBeVisible();
      }
    });
    await say('country', async () => {
      await ui.click(ui.button('+ COUNTRY'));
      await ui.pick(ui.button('Select condition'), 'equals');
      await ui.pick(ui.button('Select Country'), 'Spain');
      await ui.pick(ui.button('Select Country'), 'Mexico');
    });
    await say('both');
    await shot('fh_split_targeting_custom', {
      around: ui.strategyDialog('Add rollout strategy targeting rules', ui.button('+ CUSTOM')), margin: 26,
    });
    await say('serve', async () => {
      await ui.click(ui.button('Add').last());
      await ui.serve(strategy, 'On');
      await ui.saveValue();
    });
    await say('sdk', () => ui.showStrategies());
  },
});
