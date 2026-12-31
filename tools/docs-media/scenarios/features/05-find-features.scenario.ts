import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { NewFeature, people } from '../../src/world';

const features: NewFeature[] = [
  { key: 'EXPRESS_CHECKOUT', name: 'Express checkout', values: { development: true, test: true, production: true } },
  { key: 'INTERACTIVE_SEAT_MAP', name: 'Interaktiver Sitzplan', values: { development: true, test: true } },
  { key: 'LOYALTY_POINTS', name: 'Puntos de fidelidad', values: { development: true } },
  { key: 'THAI_LANGUAGE', name: 'เว็บไซต์ภาษาไทย', values: { development: true, test: true } },
  { key: 'TRAVEL_INSURANCE', name: '旅行保険の提案', values: { development: true } },
  { key: 'WECHAT_PAY', name: '微信支付', values: { development: true, test: true } },
  { key: 'WELCOME_MESSAGE', name: 'Message d’accueil', valueType: 'STRING', values: { development: 'Bienvenue à bord', test: 'Bienvenue à bord' } },
  { key: 'SEARCH_RESULTS_PER_PAGE', name: 'Search results per page', valueType: 'NUMBER', values: { development: 20, test: 20, production: 10 } },
];

scenario({
  id: 'features/05-find-features',
  title: 'Find your way around many features',
  narration: {
    why: 'The features console shows every feature of an application, and its value in each environment, side by side.',
    search: 'To find one, type part of its name or key.',
    clear: 'What you are searching for is shown above the table. Remove it to see everything again.',
    filter: 'The filters menu narrows the list by type. Here are only the numbers.',
    environments: 'If you have many environments, choose the ones you want to see.',
    all: 'And bring them all back when you need them.',
    comfortable: 'Prefer more space? Switch from compact to comfortable.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Booking Engine', 'Prices, availability and payment for every trip');
    for (const feature of features) await world.feature(application, feature);
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await shot('fh_features_dashboard');
    await say('search', async () => {
      await ui.type(ui.field('Search by name or key'), 'loyalty');
      await expect(ui.page.getByText('Showing 1–1 of 1 feature')).toBeVisible();
    });
    await say('clear', () => ui.click(ui.button('Remove Search: loyalty')));
    await say('filter', async () => {
      await ui.click(ui.button(/^Filters( \d+)?$/));
      await ui.click(ui.page.getByRole('checkbox', { name: 'NUMBER' }));
      await ui.closePanel(ui.page.getByRole('checkbox', { name: 'NUMBER' }));
      await expect(ui.page.getByText('Showing 1–1 of 1 feature')).toBeVisible();
    });
    await ui.click(ui.button('Remove Type: NUMBER'));
    await say('environments', async () => {
      await ui.click(ui.button('Environments 3 of 3'));
      await ui.click(ui.page.getByRole('checkbox', { name: 'test' }));
      await expect(ui.button('Environments 2 of 3')).toBeVisible();
    });
    await say('all', async () => {
      await ui.click(ui.button('Show all'));
      await ui.closePanel(ui.page.getByRole('checkbox', { name: 'test' }));
    });
    await say('comfortable', () => ui.click(ui.page.getByText('Comfortable').last()));
  },
});
