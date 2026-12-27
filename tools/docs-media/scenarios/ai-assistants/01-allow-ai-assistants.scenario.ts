import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

const group = 'Product owners';

scenario({
  id: 'ai-assistants/01-allow-ai-assistants',
  title: 'Decide who may connect an AI assistant',
  narration: {
    why: 'AI assistants can look up and change features for the people you allow. At first, nobody may connect one.',
    open: 'As an administrator of the organization, open the system configuration, and then AI assistants.',
    who: 'Allow everybody, or, as we do, only the members of some groups.',
    group: 'Add the group. Its assistants may only read, unless you let them make changes, too.',
    skills: 'Below, you choose which kinds of change assistants may make at all. An environment\'s policy can also keep them out, as it does in production.',
    save: 'Save it.',
    done: 'An assistant always acts as the person who connected it, and never gets more access than they have.',
  },
  prepare: async (world, ui) => {
    await world.settings({ 'mcp.access': 'NONE' });
    await world.group(await world.portfolio(firstPortfolio), group);
    await ui.signIn(people.administrator);
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('open', async () => {
      await ui.click(ui.menu('System Config'));
      await ui.page.getByRole('group', { name: 'Who may connect AI assistants, which ones, and what they may do' })
        .click({ position: { x: 30, y: 32 } });
    });
    await say('who', () => ui.click(ui.id('mcp-access-GROUPS')));
    await say('group', async () => {
      await ui.pick(ui.id('mcp-group-add'), `${firstPortfolio}: ${group}`);
      const scope = ui.page.locator('[flt-semantics-identifier^="mcp-group-scope-"]').last();
      await ui.choose(scope, 'Read and change');
    });
    await shot('mcp-settings', { pageOnly: true });
    await say('skills', () => ui.scrollTo(ui.id('mcp-skills-create-features')));
    await say('save', async () => {
      await ui.scrollTo(ui.id('mcp-settings-save'));
      await ui.click(ui.id('mcp-settings-save'));
      await expect(ui.page.getByText('No unsaved changes')).toBeVisible();
    });
    await say('done');
  },
});
