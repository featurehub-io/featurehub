import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const key = 'THAI_LANGUAGE';
const strategy = 'Travellers in Thailand';

scenario({
  id: 'strategies/01-target-a-country',
  title: 'Turn a feature on for some people only',
  narration: {
    why: 'Our website now speaks Thai. We want travellers in Thailand to have it, and nobody else yet.',
    open: 'Open the value of the feature. It is off, and that is what everyone gets by default.',
    add: 'To give some people another value, add a rollout strategy.',
    name: 'Give it a name that says who it is for.',
    country: 'Then add a rule. We choose country, equals, Thailand. The list has every country, and you can pick more than one.',
    done: 'Add the strategy, and it is listed under strategy variations.',
    serve: 'Now choose what those people get. For travellers in Thailand, the feature is on.',
    save: 'Save it, and everyone else still has it off.',
    table: 'The features console shows that production has a strategy. Open it to see who gets what.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('เว็บไซต์ท่องเที่ยว', 'ค้นหาและจองทริปทั่วโลก');
    await world.feature(application, { key, name: 'เว็บไซต์ภาษาไทย', values: { development: false, test: false, production: false } });
    await world.feature(application, { key: 'PROMPTPAY', name: 'ชำระเงินด้วยพร้อมเพย์', values: { development: true, test: true, production: false } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('open', () => ui.openValue(key, 'production'));
    await say('add', () => ui.click(ui.button('Add rollout strategy')));
    await say('name', () => ui.type(ui.field('Split strategy name'), strategy));
    await say('country', async () => {
      await ui.click(ui.button('+ COUNTRY'));
      await ui.pick(ui.button('Select condition'), 'equals');
      await ui.pick(ui.button('Select Country'), 'Thailand');
      await expect(ui.page.getByRole('checkbox', { name: 'Thailand' })).toBeVisible();
    });
    await shot('fh_split_targeting', {
      around: ui.strategyDialog('Add rollout strategy targeting rules', ui.button('Add')), margin: 26,
    });
    await say('done', async () => {
      await ui.click(ui.button('Add'));
      await expect(ui.button(`Edit ${strategy}`)).toBeVisible();
    });
    await say('serve', () => ui.serve(strategy, 'On'));
    await shot('fh_split_targeting_2', { pageOnly: true });
    await say('save', () => ui.saveValue());
    await say('table', () => ui.showStrategies());
  },
});
