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
    reset: 'On the service accounts page, choose to reset the keys of this service account.',
    warning: 'Read this first. It lists every application and environment whose keys are replaced.',
    confirm: 'Whatever still uses an old key stops getting features. So have your new release ready, then reset them. This one was a server evaluated key.',
    keys: 'The message takes you to the new keys, on the API keys page. Give them to your application.',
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
    await say('reset', () => ui.click(ui.id(`sa-reset-${account}`)));
    await say('warning');
    await shot('reset-api-key', { pageOnly: true, bottom: 560 });
    await say('confirm', async () => {
      await ui.click(ui.id('sa-confirm-reset-server'));
      await expect(ui.id('sa-see-keys')).toBeVisible();
    });
    await say('keys', async () => {
      await ui.click(ui.id('sa-see-keys'));
      await expect(ui.page.getByRole('group', { name: new RegExp(`^${account}\\s+READ`) })).toBeVisible();
    });
    await say('done');
  },
});
