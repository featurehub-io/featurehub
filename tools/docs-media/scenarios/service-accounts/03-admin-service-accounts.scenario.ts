import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

const account = 'release-pipeline';
const group = 'Automation';

scenario({
  id: 'service-accounts/03-admin-service-accounts',
  title: 'Let your pipeline manage features',
  narration: {
    why: 'Service accounts read features. To create and change them from a pipeline, use an admin service account.',
    create: 'Create one, with a name that says what uses it.',
    group: 'Like a person, it may only do what its groups may do. Choose the group.',
    token: 'Create it, and copy its access token. This is the only time you can see it.',
    list: 'It is now in the list, where you can also reset its token.',
    tokens: 'When you edit it, you see its tokens, and when each one expires. It can have several.',
    done: 'Before a token expires, make a new one here, switch your pipeline over to it, and revoke the old one.',
  },
  prepare: async (world, ui) => {
    await world.group(await world.portfolio(firstPortfolio), group);
    await ui.signIn(people.administrator);
    await ui.openPortfolio(firstPortfolio);
    await ui.click(ui.menu('Admin Service Accounts'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('create', async () => {
      await ui.click(ui.button('Create Admin Service Account'));
      await ui.type(ui.field('Name'), account);
    });
    await say('group', async () => {
      await ui.pick(ui.button('Select portfolio'), firstPortfolio);
      await ui.pick(ui.button('Select group'), group);
    });
    await shot('fh-admin-sa-create', { pageOnly: true, bottom: 530 });
    await say('token', async () => {
      await ui.click(ui.button('Create'));
      await ui.click(ui.button('Copy access token to clipboard'));
    });
    await say('list', async () => {
      await ui.click(ui.button(/^close$/i));
      await expect(ui.button(`Edit ${account}`)).toBeVisible();
    });
    await shot('fh-admin-sa', { pageOnly: true, bottom: 360 });
    await say('tokens', async () => {
      await ui.click(ui.button(`Edit ${account}`));
      await expect(ui.button('Revoke all')).toBeVisible();
    });
    await say('done');
  },
});
