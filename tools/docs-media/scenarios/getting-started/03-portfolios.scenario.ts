import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const { thailand, ...others } = portfolios;

scenario({
  id: 'getting-started/03-portfolios',
  title: 'Group your applications into portfolios',
  narration: {
    why: 'Portfolios keep the applications of each part of your business together, with their own groups and permissions.',
    page: 'Administrators of the whole organization manage them here, on the portfolios page.',
    create: 'To add one, choose create new portfolio, and enter its name.',
    describe: 'Then describe what it is for, so that everyone knows what belongs in it.',
    added: 'The new portfolio is in the list.',
    edit: 'Use the pencil to change its name or its description at any time.',
    change: 'Its people see the new description straight away.',
    switch: 'To work in another portfolio, choose it at the top of any page. Start typing to find it.',
    done: 'Everything in the menu now belongs to that portfolio.',
  },
  prepare: async (world, ui) => {
    for (const { name, description } of Object.values(others)) await world.portfolio(name, description);
    await ui.signIn(people.administrator);
    await ui.openPortfolio(portfolios.finance.name);
    await ui.click(ui.menu('Portfolios'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('page');
    await say('create', async () => {
      await ui.click(ui.button('Create new portfolio'));
      await ui.type(ui.field('Portfolio name'), thailand.name);
    });
    await say('describe', async () => {
      await ui.type(ui.field('Portfolio description'), 'บริการสำหรับลูกค้า');
      await ui.click(ui.button('Create'));
      await expect(ui.dialog()).toHaveCount(0);
    });
    const edit = ui.button(`Edit ${thailand.name}`);
    await say('added', () => expect(edit).toBeVisible());
    await say('edit', async () => {
      await ui.click(edit);
      await ui.type(ui.field('Portfolio description'), thailand.description);
      await ui.click(ui.button('Update'));
      await expect(ui.dialog()).toHaveCount(0);
    });
    await say('change', () => expect(ui.page.getByRole('group', { name: `${thailand.name} ${thailand.description}` })).toBeVisible());
    await shot('fh_portfolios', { pageOnly: true, bottom: 660 });
    await say('switch', () => ui.openPortfolio(thailand.name));
    await say('done');
  },
});
