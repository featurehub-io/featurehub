import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

const token = 'release notes script';

scenario({
  id: 'access-tokens/01-create-a-token',
  title: 'Use FeatureHub from your own scripts',
  narration: {
    why: 'Katharina has a script that writes our release notes. A personal access token lets it read FeatureHub as her, without her password.',
    open: 'Access tokens are in the menu under her name.',
    create: 'She creates one, and names it after what it is for.',
    scopes: 'Its scopes are what it may do. This script only reads, so read only is enough. '
      + 'A token can never do more than its owner.',
    expires: 'And it expires. She chooses ninety days.',
    copy: 'This is the only time the token is shown, so she copies it now, and keeps it somewhere safe.',
    list: 'The list shows when each token was last used. When the script is no longer needed, she revokes its token here.',
  },
  prepare: async (world, ui) => {
    await world.person(people.developer, [await world.group(await world.portfolio(firstPortfolio), 'Developers')]);
    await ui.signIn(people.developer);
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('open', () => ui.profile('Access tokens'));
    await say('create', async () => {
      await ui.click(ui.id('access-token-new'));
      await ui.type(ui.id('access-token-name'), token, { x: 60, y: 24 });
    });
    await say('scopes');
    await say('expires', () => ui.pick(ui.id('access-token-lifetime'), 'In 90 days'));
    await shot('access-token-create', {
      around: [ui.dialog().getByText('Create access token', { exact: true }), ui.id('access-token-name'), ui.id('access-token-create')], margin: 26,
    });
    await say('copy', async () => {
      await ui.click(ui.id('access-token-create'));
      await ui.click(ui.button('Copy access token to clipboard'));
    });
    await say('list', async () => {
      await ui.click(ui.id('access-token-reveal-close'));
      await expect(ui.id(`access-token-revoke-${token}`)).toBeVisible();
    });
  },
});
