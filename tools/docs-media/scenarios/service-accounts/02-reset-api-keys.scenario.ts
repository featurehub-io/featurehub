import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const { name: portfolio, description } = portfolios.japan;
const account = 'ios-app';

scenario({
  id: 'service-accounts/02-reset-api-keys',
  title: 'Replace an API key that got out',
  narration: {
    why: 'One of our keys was published by mistake, in a public repository. We replace it.',
    reset: 'On the service accounts page, choose the kind of key to reset. This one was a server evaluated key.',
    warning: 'Read this first. It replaces the keys of this service account in every environment, and every application.',
    confirm: 'Whatever still uses an old key stops getting features. So have your new release ready, then reset them.',
    keys: 'The new keys are on the API keys page. Give them to your application.',
    done: 'This is why each application should have a service account of its own.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio(portfolio, description);
    const application = await world.application('旅行アプリ', 'iPhone と Android の旅行アプリ', { portfolio });
    const ios = await world.serviceAccount({ id }, account, 'iPhone アプリ');
    await world.serviceAccountPermissions({ id }, ios, application, { test: ['READ'], production: ['READ'] });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name, portfolio);
    await ui.click(ui.menu('Service Accounts'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('reset', () => ui.click(ui.button('Reset server eval API keys')));
    await say('warning');
    await shot('reset-api-key', { bottom: 620 });
    await say('confirm', async () => {
      await ui.click(ui.button('Reset'));
      await expect(ui.button('Reset')).toHaveCount(0);
    });
    await say('keys', async () => {
      await ui.click(ui.menu('API Keys'));
      await expect(ui.page.getByRole('group', { name: new RegExp(`^${account} `) })).toBeVisible();
    });
    await say('done');
  },
});
