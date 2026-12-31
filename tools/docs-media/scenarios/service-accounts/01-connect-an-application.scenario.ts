import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const application = 'Vuelos y hoteles';
const portfolio = 'Viajes en línea'; // the service accounts page lists all of its applications
const account = 'website-production';

scenario({
  id: 'service-accounts/01-connect-an-application',
  title: 'Connect your application to FeatureHub',
  narration: {
    why: 'To ask FeatureHub for its features, your application needs an API key. Keys belong to a service account.',
    create: 'Create a service account for our website. Use one for production, and another for everything else.',
    access: 'It has no access yet. Choose our application, to add some.',
    read: 'To view the values is all a website needs, and only in production.',
    update: 'Save it, and its keys are made for you.',
    keys: 'They are on the API keys page. There are two for each environment.',
    server: 'With a server evaluated key, FeatureHub decides what one user gets. Use it in browsers and mobile apps.',
    client: 'With a client evaluated key, your application decides for all its users. Use it on your servers.',
    copy: 'Copy the one you need, and give it to the SDK in your application.',
  },
  prepare: async (world, ui) => {
    await world.portfolio(portfolio, 'Sitio web de viajes');
    const created = await world.application(application, 'Búsqueda y reserva de vuelos y hoteles', { portfolio });
    await world.feature(created, { key: 'FLEXIBLE_DATES', name: 'Fechas flexibles', values: { development: true } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application, portfolio);
    await ui.click(ui.menu('Service Accounts'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('create', async () => {
      await ui.click(ui.button('Create new service account'));
      await ui.type(ui.field('Service account name'), account);
      await ui.type(ui.field('Service account description'), 'The website, in production');
      await ui.click(ui.button('Create'));
      await expect(ui.button(`Edit ${account}`)).toBeVisible();
    });
    await shot('fh-service-accounts', { pageOnly: true, bottom: 520 });
    const permission = ui.id('sa-level-production-view');
    await say('access', async () => {
      const tile = ui.id(`sa-application-${account}-${application}`);
      await ui.scrollTo(tile);
      await ui.click(tile);
      await expect(permission).toBeVisible();
      await expect(ui.id('sa-permissions-service-account')).toContainText(account);
    });
    await say('read', async () => {
      await ui.click(permission);
      await expect(permission).toBeChecked();
    });
    await shot('fh-sa-permissions', { pageOnly: true, bottom: 700 });
    await say('update', async () => {
      await ui.click(ui.id('sa-permissions-update'));
      await expect(ui.page.getByText(`Service account '${account}' updated!`).first()).toBeVisible();
    });
    const keys = ui.page.getByRole('group', { name: new RegExp(`^${account} `) }).getByRole('button', { name: '/' });
    await say('keys', async () => {
      await ui.click(ui.menu('API Keys'));
      await expect(keys.first()).toBeVisible();
    });
    await shot('fh-api-keys', { pageOnly: true, bottom: 420 });
    await say('server');
    await say('client');
    await say('copy', () => ui.click(keys.last()));
  },
});
