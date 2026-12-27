import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { country, custom, people } from '../../src/world';

scenario({
  id: 'strategies/07-copy-strategies',
  title: 'Copy strategies to another environment',
  narration: {
    why: 'Our strategies work well in test. Now we want the same ones in production, without typing them again.',
    page: 'Open copy strategies. We copy from test, to production.',
    find: 'Search for features by name, key or strategy. Leave it empty to see them all, and add the ones you want.',
    values: 'Next, the values. Who each strategy is for is copied exactly. New ones start with what everyone gets now, so nothing changes yet.',
    turnOn: 'We are ready to give group bookings to our partners, so we turn that on.',
    review: 'Review shows what would be copied, and whether people would see a change.',
    copy: 'All is as we want it, so copy.',
    done: 'Production has the strategies now. Raise the others when you are ready.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Gruppenreisen', 'Reisen für Vereine, Schulen und Firmen',
      { policies: { development: 'dev', test: 'test' } });
    const off = { development: false, test: false, production: false };
    await world.feature(application, { key: 'GROUP_BOOKINGS', name: 'Gruppenbuchung', values: off,
      strategies: { test: [{ name: 'Partners', value: true, rules: [custom('account', 'partner')] }] } });
    await world.feature(application, { key: 'SPLIT_PAYMENT', name: 'Geteilte Zahlung', values: off,
      strategies: { test: [{ name: 'First travellers', value: true, percentage: 20 }] } });
    await world.feature(application, { key: 'TRAVEL_GUIDE', name: 'Reiseleitung', values: off,
      strategies: { test: [{ name: 'Austria', value: true, percentage: 50, rules: [country('austria')] }] } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    const press = async (testId: string) => {
      await ui.scrollTo(ui.id(testId));
      await ui.click(ui.id(testId));
    };
    await say('why');
    await say('page', async () => {
      await ui.click(ui.menu('Copy strategies'));
      await expect(ui.id('copy-from')).toContainText('test');
      await press('copy-to-production');
    });
    await say('find', async () => {
      await ui.click(ui.id('copy-search'));
      for (const key of ['GROUP_BOOKINGS', 'SPLIT_PAYMENT', 'TRAVEL_GUIDE']) await ui.click(ui.id(`copy-feature-${key}`));
      await ui.page.keyboard.press('Escape');
      await expect(ui.id('copy-search-close')).toHaveCount(0);
    });
    await shot('fh_copy_strategies_choose', { pageOnly: true });
    await say('values', () => press('copy-next'));
    await say('turnOn', () => press('copy-on-GROUP_BOOKINGS-Partners-production'));
    await shot('fh_copy_strategies_values', { pageOnly: true });
    await say('review', async () => {
      await press('copy-next');
      await expect(ui.id('copy-review-production')).toContainText('People will see a change');
    });
    await shot('fh_copy_strategies_review', { pageOnly: true });
    await say('copy', async () => {
      await press('copy-next');
      await expect(ui.id('copy-outcome-production')).toContainText('Copied');
    });
    await say('done');
  },
});
