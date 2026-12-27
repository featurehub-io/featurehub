import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const { name: portfolio } = portfolios.bookings;
const name = 'Hotel Partner API';
const old = 'Newsletter 2024';

scenario({
  id: 'getting-started/04-applications',
  title: 'Create and manage applications',
  narration: {
    why: 'An application holds the features of one thing you build, such as a website, a mobile app, or a service.',
    tiles: 'Each tile shows how many environments and features the application has.',
    create: 'To add one, choose create new application, and enter its name.',
    describe: 'Then describe it in a few words, for everyone who will see it in the list.',
    added: 'It is ready, with a production environment.',
    menu: 'The menu on a tile takes you to its features, or lets you edit it.',
    remove: 'You can also delete an application that is no longer used.',
    careful: 'This deletes its environments and features too, so make sure that no code still needs them.',
    done: 'Only the applications you need are left.',
  },
  prepare: async (world, ui) => {
    const web = await world.application('Buchungsportal', 'Die Website für Reisende', { portfolio });
    await world.feature(web, { key: 'SEAT_SELECTION', name: 'Sitzplatzwahl', values: { development: true, test: true } });
    await world.feature(web, { key: 'PRICE_ALERTS', name: 'Preisalarm', values: { development: true } });
    await world.feature(web, { key: 'MAX_TRAVELLERS', name: 'Maximale Reisende', valueType: 'NUMBER', values: { development: 9 } });
    const app = await world.application('Application mobile', 'Réservez et suivez vos voyages', { portfolio });
    await world.feature(app, { key: 'OFFLINE_TICKETS', name: 'Billets hors ligne', values: { development: true } });
    await world.feature(app, { key: 'BIOMETRIC_LOGIN', name: 'Connexion biométrique' });
    await world.application(old, 'E-Mail-Kampagnen', { portfolio, environments: ['production'] });
    await ui.signIn(people.administrator);
    await ui.openPortfolio(portfolio);
    await ui.click(ui.menu('Applications'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    const tile = (application: string) => ui.page.getByRole('group', { name: new RegExp(`^Environments ${application} `) });
    await say('why');
    await say('tiles');
    await say('create', async () => {
      await ui.click(ui.button('Create new application'));
      await ui.type(ui.field('Application name'), name);
    });
    await say('describe', async () => {
      await ui.type(ui.field('Application description'), 'Rooms and prices for our hotel partners');
      await ui.click(ui.button('Create'));
      await expect(ui.dialog()).toHaveCount(0);
    });
    await say('added', () => expect(tile(name)).toBeVisible());
    await say('menu', async () => {
      await ui.click(tile(name).getByRole('button', { name: 'Show more' }));
      await expect(ui.page.getByRole('menuitem', { name: 'Edit' })).toBeVisible();
    });
    await ui.closeMenu();
    await say('remove', async () => {
      await ui.click(tile(old).getByRole('button', { name: 'Show more' }));
      await ui.click(ui.page.getByRole('menuitem', { name: 'Delete' }));
    });
    await say('careful');
    await ui.click(ui.dialog().getByRole('button', { name: 'Delete', exact: true }));
    await say('done', () => expect(tile(old)).toHaveCount(0));
    await shot('fh_apps_page', { pageOnly: true, bottom: 300 });
  },
});
