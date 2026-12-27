import { expect } from '@playwright/test';
import { Assistant } from '../../src/assistant';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

const writer = new Assistant('Release Notes Assistant');
const helper = new Assistant('Support Assistant');

scenario({
  id: 'ai-assistants/03-everyones-assistants',
  title: 'See and end everybody\'s AI assistants',
  narration: {
    why: 'As an administrator of the organization, you can see every AI assistant that is connected, and whose it is.',
    open: 'They are under AI assistant connections, in the organization\'s part of the menu.',
    list: 'For each one, you see what it may do, and when it was last used.',
    end: 'If one shouldn\'t be connected, disconnect it. It is refused from its next request.',
    again: 'The person can connect it again, for as long as your settings still allow them to.',
    done: 'To stop that, take them out of the groups that may connect.',
  },
  prepare: async (world, ui) => {
    await world.settings({ 'mcp.access': 'EVERYONE' });
    const group = await world.group(await world.portfolio(firstPortfolio), 'Developers');
    await world.person(people.developer, [group]);
    await world.person(people.support, [group]);
    await writer.connectAs(ui, people.developer);
    await helper.connectAs(ui, people.support);
    await writer.stop();
    await helper.stop();
    await ui.signIn(people.administrator);
    await ui.settled();
  },
  play: async ({ ui, say }) => {
    const disconnect = ui.button(`Disconnect ${helper.name}?`);
    await say('why');
    await say('open', async () => {
      await ui.click(ui.menu('AI assistant connections'));
      await expect(disconnect).toBeVisible();
    });
    await say('list');
    await say('end', async () => {
      await ui.click(disconnect);
      await ui.click(ui.id('mcp-disconnect-confirm'));
      await expect(disconnect).toHaveCount(0);
    });
    await say('again');
    await say('done');
  },
});
