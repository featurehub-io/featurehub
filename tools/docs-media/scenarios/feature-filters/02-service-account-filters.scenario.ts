import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const { name: portfolio, description } = portfolios.loyalty;
const account = 'loyalty-iphone-app';

scenario({
  id: 'feature-filters/02-service-account-filters',
  title: 'Send each application only the features it needs',
  narration: {
    why: 'Your mobile app doesn\'t need the features of your back office. With filters, it is never sent them.',
    account: 'A service account gives an application access to FeatureHub. This one is for our iPhone app. Edit it.',
    choose: 'Choose the filters it should have. For this app, that is only iPhone.',
    matching: 'FeatureHub shows which applications have features with this filter.',
    save: 'Save it. From now on, only features with this filter are sent to the app.',
    none: 'A service account without filters still gets every feature.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio(portfolio, description);
    const app = await world.featureFilter({ id }, 'iPhone', 'Fonctions de l’application iPhone');
    const office = await world.featureFilter({ id }, 'back office', 'Outils pour nos équipes');
    const application = await world.application('Club Voyageurs', 'Espace membres et outils de gestion', { portfolio });
    const values = { development: true };
    await world.feature(application, { key: 'APPLE_WALLET', name: 'Carte dans Apple Wallet', values, filters: [app] });
    await world.feature(application, { key: 'STATUS_NOTIFICATIONS', name: 'Notifications de statut', values, filters: [app] });
    await world.feature(application, { key: 'MANUAL_ADJUSTMENTS', name: 'Ajustements manuels', values, filters: [office] });
    await world.serviceAccount({ id }, account, 'L’application iPhone');
    await world.serviceAccount({ id }, 'loyalty-back-office', 'Outils de gestion', [office]);
    await ui.signIn(people.administrator);
    await ui.openPortfolio(portfolio);
    await ui.click(ui.menu('Service Accounts'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('account', () => ui.click(ui.button(`Edit ${account}`)));
    await say('choose', () => ui.click(ui.page.getByRole('checkbox', { name: 'iPhone' }).or(ui.button('iPhone')).first()));
    await say('matching', () => ui.settled());
    await shot('ff-service-account-editing', {
      around: [ui.page.getByText('Edit service account', { exact: true }).last(), ui.page.getByRole('textbox').last(), ui.button('Update')],
      margin: 26,
    });
    await say('save', async () => {
      await ui.click(ui.button('Update'));
      await expect(ui.button('Update')).toHaveCount(0);
    });
    await say('none');
  },
});
