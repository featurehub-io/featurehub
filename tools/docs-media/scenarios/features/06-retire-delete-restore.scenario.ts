import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const key = 'NEW_YEAR_SALE';
const name = '新年促销';

scenario({
  id: 'features/06-retire-delete-restore',
  title: 'Retire, delete and restore a feature',
  narration: {
    why: 'When a feature flag has done its job, it is good to clean it up. FeatureHub lets you do that in safe steps.',
    retire: 'First, retire it in one environment. Open the value, tick retired, and save.',
    meaning: 'To your application there, the feature no longer exists, so you can check that nothing still depends on it. '
      + 'If something does, simply untick it.',
    remove: 'When it is retired everywhere and all is well, delete the feature from its menu.',
    confirm: 'Deleting removes it from every environment.',
    archived: 'But it is not lost. Open filters, and turn on show archived.',
    restore: 'Archived features are shown in grey. Choose restore, and confirm.',
    done: 'The feature is back, just as it was.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('微信小程序', '在微信中搜索和预订旅行');
    await world.feature(application, { key, name, description: '新年期间的特别优惠', values: { development: true, test: true, production: true } });
    await world.feature(application, { key: 'WECHAT_PAY', name: '微信支付', values: { development: true, test: true, production: true } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('retire', async () => {
      await ui.openValue(key, 'development');
      await ui.click(ui.id('feature-value-retired'));
    });
    await shot('fh_retire_feature', { pageOnly: true, bottom: 560 });
    await ui.saveValue();
    await say('meaning', () => expect(ui.value(key, 'development')).toHaveAccessibleName(/Retired/));
    await say('remove', () => ui.featureMenu(name, 'Delete'));
    await say('confirm', async () => {
      await ui.click(ui.dialog('Delete feature').getByRole('button', { name: 'Delete', exact: true }));
      await expect(ui.feature(name)).toHaveCount(0);
      await ui.settled();
    });
    await say('archived', async () => {
      await ui.click(ui.button(/^Filters( \d+)?$/));
      await ui.click(ui.page.getByRole('checkbox', { name: 'Show archived' }));
      await ui.closePanel(ui.page.getByRole('checkbox', { name: 'Show archived' }));
      await expect(ui.feature(name)).toBeVisible();
    });
    await shot('fh_restore_feature', { pageOnly: true, bottom: 500 });
    await say('restore', async () => {
      await ui.click(ui.feature(name).getByRole('button', { name: 'Restore' }));
      await ui.click(ui.dialog('Restore feature').getByRole('button', { name: 'Restore' }));
    });
    await say('done', () => expect(ui.feature(name).getByRole('button', { name: 'Show more' })).toBeVisible());
  },
});
