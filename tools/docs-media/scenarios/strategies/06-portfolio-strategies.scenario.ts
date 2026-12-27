import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { country, people, portfolios } from '../../src/world';

const { name: portfolio, description } = portfolios.loyalty;
const strategy = 'Scandinavia';
const key = 'WINTER_OFFERS';

scenario({
  id: 'strategies/06-portfolio-strategies',
  title: 'Share a strategy between applications',
  narration: {
    why: 'When several applications need the same strategy, keep it in their portfolio.',
    page: 'On the portfolio strategies page, create a new strategy.',
    name: 'This one is for Scandinavia, where our winter offers start earlier than anywhere else.',
    countries: 'We pick Denmark, Norway and Sweden from the list, one after the other. A person only has to be in one of them. '
      + 'An application tells FeatureHub the country, and the strategy does the rest.',
    save: 'Add it. Now every application in the portfolio can use it.',
    website: 'Here is our loyalty website. Open winter offers, and add the strategy.',
    serve: 'Choose the value, and save.',
    percentage: 'You can also set a percentage right here. It is only for this feature, and leaves the shared strategy alone.',
    done: 'The other applications use the same strategy, each with values of their own.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio(portfolio, description);
    await world.portfolioStrategy({ id }, { name: 'Pays francophones', rules: [country('france', 'belgium', 'switzerland', 'canada')] });
    const application = await world.application('Espace fidélité', 'Points, niveaux et avantages', { portfolio });
    await world.application('Offres par e-mail', 'Lettres d’information et promotions', { portfolio });
    await world.feature(application, { key, name: 'Offres d’hiver', values: { development: true, test: true, production: false } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name, portfolio);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('page', async () => {
      await ui.click(ui.menu('Portfolio Strategies'));
      await ui.click(ui.button('Create new strategy'));
    });
    await say('name', async () => {
      await ui.type(ui.field('Split strategy name'), strategy);
      await ui.click(ui.button('+ COUNTRY'));
      await ui.pick(ui.button('Select condition'), 'equals');
    });
    await say('countries', async () => {
      for (const name of ['Denmark', 'Norway', 'Sweden']) await ui.pick(ui.button('Select Country'), name);
    });
    await say('save', async () => {
      await ui.click(ui.button('Add').last());
      await expect(ui.page.getByRole('row', { name: new RegExp(`^${strategy} `) })).toBeVisible();
    });
    await shot('portfolio-strategy-landing', { pageOnly: true, bottom: 420 });
    await say('website', async () => {
      await ui.click(ui.menu('Features'));
      await ui.settled();
      await ui.openValue(key, 'production');
      await ui.click(ui.button('Show available portfolio strategies'));
      await ui.pick(ui.button('Select strategy to add'), strategy);
      await ui.click(ui.button('Add Strategy'));
    });
    await say('serve', () => ui.serve(strategy, 'On'));
    await say('percentage', () => ui.type(ui.strategy(strategy).getByRole('textbox'), '25'));
    await shot('portfolio-strategy-assign', { pageOnly: true });
    await ui.saveValue();
    await say('done');
  },
});
