import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

scenario({
  id: 'access-tokens/02-everyones-tokens',
  title: 'See and revoke everybody\'s access tokens',
  narration: {
    why: 'As an administrator of the organization, you can see who has access tokens, but never the tokens themselves.',
    open: 'They are under access tokens, in the organization\'s part of the menu.',
    list: 'For each person, you see what each token may do, when it expires, and when it was last used.',
    expiring: 'You can show only those that expire soon, to remind their owners.',
    revoke: 'If a token got out, revoke it. Whatever uses it stops working straight away.',
    done: 'You can also revoke all of a person\'s tokens at once.',
  },
  prepare: async (world, ui) => {
    const group = await world.group(await world.portfolio(firstPortfolio), 'Developers');
    await world.person(people.developer, [group]);
    await world.person(people.tester, [group]);
    await world.accessToken(people.tester, 'nightly tests', ['read', 'feature-values'], 20);
    await world.accessToken(people.tester, 'notebook', ['read'], 200);
    await world.accessToken(people.developer, 'command line', ['read', 'feature-values', 'features'], 90);
    await ui.signIn(people.administrator);
    await ui.settled();
  },
  play: async ({ ui, say }) => {
    const soon = ui.page.getByRole('checkbox', { name: 'Only those expiring within 30 days' });
    await say('why');
    await say('open', () => ui.click(ui.menu('Access tokens')));
    await say('list', () => expect(ui.id('access-token-revoke-notebook')).toBeVisible());
    await say('expiring', async () => {
      await ui.click(soon);
      await expect(ui.id('access-token-revoke-notebook')).toHaveCount(0);
    });
    await say('revoke', async () => {
      await ui.click(ui.id('access-token-revoke-nightly tests'));
      await ui.click(ui.id('access-token-revoke-confirm'));
      await expect(ui.id('access-token-revoke-nightly tests')).toHaveCount(0);
    });
    await say('done', () => ui.click(soon));
  },
});
