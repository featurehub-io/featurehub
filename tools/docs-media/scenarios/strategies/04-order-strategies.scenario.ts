import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { country, custom, people } from '../../src/world';

const key = 'WELCOME_OFFER';

scenario({
  id: 'strategies/04-order-strategies',
  title: 'Decide which strategy comes first',
  narration: {
    why: 'A feature can have several strategies. This one decides which offer people see on the home page.',
    three: 'Here there are three: one for Japan, one for our partners, and one for a fifth of everybody else.',
    order: 'They are checked from top to bottom, and the first that matches decides. Nobody matches? They get the default.',
    problem: 'But a partner in Japan now gets the offer for Japan. We want partners to get theirs, wherever they are.',
    drag: 'So drag the strategy for partners to the top.',
    save: 'Save it, and partners are checked first.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('トップページ', '季節のおすすめとキャンペーン');
    await world.feature(application, {
      key, name: 'ウェルカムオファー', valueType: 'STRING',
      values: { development: 'Discover the world', test: 'Discover the world', production: 'Discover the world' },
      strategies: { production: [
        { name: 'Japan', value: '春の京都 10% OFF', rules: [country('japan')] },
        { name: 'Partners', value: 'Partner rates', rules: [custom('account', 'partner')] },
        { name: 'New design', value: 'Where to next?', percentage: 20 },
      ] },
    });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
    await ui.openValue(key, 'production');
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('three');
    await say('order');
    await shot('fh_reorder_strategies', { pageOnly: true });
    await say('problem');
    await say('drag', async () => {
      await ui.drag(ui.strategy('Partners'), ui.strategy('Japan'), 40);
      await expect.poll(async () => (await ui.strategy('Partners').boundingBox())!.y < (await ui.strategy('Japan').boundingBox())!.y)
        .toBe(true);
    });
    await say('save', () => ui.saveValue());
  },
});
