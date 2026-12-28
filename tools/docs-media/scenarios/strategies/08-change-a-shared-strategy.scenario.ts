import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { country, people, portfolios } from '../../src/world';

const { name: portfolio, description } = portfolios.thailand;
const shared = 'Iberia';
const wider = 'Southeast Asia';

scenario({
  id: 'strategies/08-change-a-shared-strategy',
  title: 'Change a strategy that features share',
  narration: {
    why: 'Two of our features are on for customers in Spain. Both use the same application strategy, which is called Iberia. Now, Portugal joins in.',
    open: 'So we don\'t touch the features. On the application strategies page, edit the strategy.',
    add: 'Add Portugal to its countries. Spain stays there, as somebody only has to be in one of them. Then update the strategy.',
    done: 'Two feature values use it, and both are now on for customers in Portugal, too.',
    portfolio: 'A portfolio strategy changes in the same way, but for every application in the portfolio.',
    malaysia: 'This one is for Southeast Asia, and has Thailand and Vietnam in it. We add Malaysia, and update it.',
    care: 'So before you change a shared strategy, look at how many feature values use it.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio(portfolio, description);
    await world.portfolioStrategy({ id }, { name: wider, rules: [country('thailand', 'vietnam')] });
    const application = await world.application('แอปจองที่พัก', 'ค้นหาและจองที่พัก', { portfolio });
    await world.applicationStrategy(application, { name: shared, rules: [country('spain')] });
    const values = { development: true, test: true, production: false };
    await world.feature(application, { key: 'LATE_CHECKOUT', name: 'เช็คเอาต์ช้า', values });
    await world.feature(application, { key: 'ROOM_UPGRADES', name: 'อัปเกรดห้องพัก', values });
    for (const key of ['LATE_CHECKOUT', 'ROOM_UPGRADES']) await world.useApplicationStrategy(application, key, 'production', shared, true);
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name, portfolio);
    await ui.showStrategies(2);
  },
  play: async ({ ui, say, shot }) => {
    const row = (name: string) => ui.page.getByRole('row', { name: new RegExp(`^${name} `) });
    const update = async (name: string) => {
      await ui.click(ui.button('Update'));
      await expect(row(name)).toBeVisible();
      await ui.settled();
    };
    await say('why');
    await say('open', async () => {
      await ui.click(ui.menu('Application Strategies'));
      await ui.click(ui.button(`Edit ${shared}`));
      await expect(ui.field('Split strategy name')).toBeVisible();
    });
    await say('add', async () => {
      await ui.pick(ui.button('Select Country'), 'Portugal');
      await shot('app-strategy-edit', { pageOnly: true });
      await update(shared);
    });
    await expect(row(shared)).toContainText('feature values: 2');
    await say('done');
    await say('portfolio', async () => {
      await ui.click(ui.menu('Portfolio Strategies'));
      await ui.click(ui.button(`Edit ${wider}`));
      await expect(ui.field('Split strategy name')).toBeVisible();
    });
    await say('malaysia', async () => {
      await ui.pick(ui.button('Select Country'), 'Malaysia');
      await update(wider);
    });
    await say('care');
  },
});
