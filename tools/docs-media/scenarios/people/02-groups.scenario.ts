import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, Person, portfolios } from '../../src/world';

const { name: portfolio, description } = portfolios.operations;
const group = 'Atención al cliente';

scenario({
  id: 'people/02-groups',
  title: 'Put people into groups',
  narration: {
    why: 'What somebody may do comes from the groups they are in. Each portfolio has its own groups.',
    administrators: 'Every portfolio starts with a group of administrators. They may do everything in this portfolio.',
    create: 'For everybody else, create a group for each kind of work. This one is for customer support.',
    members: 'Now add its members. Start typing a name, pick the person, and add them to the group.',
    add: 'Mateo is in. Then the same for Somchai.',
    done: 'Next, you give the group its permissions. Whoever joins it later gets the same ones.',
  },
  prepare: async (world, ui) => {
    await world.portfolio(portfolio, description);
    await world.person(people.product);
    await world.person(people.support);
    await ui.signIn(people.administrator);
    await ui.openPortfolio(portfolio);
  },
  play: async ({ ui, say, shot }) => {
    // one at a time: with accessibility on, the field ignores what is typed after the first pick
    const add = async ({ name, email }: Person) => {
      await ui.click(ui.button('Add members'));
      await ui.search(ui.dialog().getByRole('textbox'), name);
      await ui.click(ui.button('Add to group'));
      await expect(ui.page.getByRole('row', { name: new RegExp(email) })).toBeVisible();
    };
    await say('why', () => ui.click(ui.menu('Groups')));
    await say('administrators');
    await say('create', async () => {
      await ui.click(ui.button('Create new group'));
      await ui.type(ui.field('Group name'), group);
      await ui.click(ui.button('Create'));
      await expect(ui.button(`Edit ${group}`)).toBeVisible();
    });
    await say('members', async () => {
      await add(people.product);
    });
    await say('add', () => add(people.support));
    await shot('fh-group-members', { pageOnly: true, bottom: 420 });
    await say('done');
  },
});
