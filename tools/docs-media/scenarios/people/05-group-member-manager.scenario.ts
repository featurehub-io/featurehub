import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const { name: portfolio, description } = portfolios.bookings;
const group = 'Teamleitung';

scenario({
  id: 'people/05-group-member-manager',
  title: 'Let somebody manage only who is in a group',
  narration: {
    why: 'Priya decides who works in which team, but she doesn\'t work with features. FeatureHub has a role for that.',
    create: 'In the portfolio, create a group for people like her.',
    role: 'Its portfolio role is group member manager.',
    add: 'Create it, and add Priya.',
    limits: 'Now Priya signs in, with her own account. People in this group can\'t be in any other group of the portfolio that may do something. So they manage access, but never use it.',
    groups: 'On the groups page, she can add people to the groups of this portfolio, and take them out.',
    done: 'You can do the same with an admin service account, so that a program of yours manages the members.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio(portfolio, description);
    await world.person(people.teamLead);
    await world.person(people.developer, [await world.group({ id }, 'Entwicklung')]);
    await ui.signIn(people.administrator);
    await ui.openPortfolio(portfolio);
    await ui.click(ui.menu('Groups'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('create', async () => {
      await ui.click(ui.button('Create new group'));
      await ui.type(ui.field('Group name'), group);
    });
    const dialog = [ui.dialog().getByText('Create new group', { exact: true }), ui.field('Group name'), ui.button('Create')];
    await say('role', async () => {
      await ui.click(ui.button('No portfolio role'));
      await shot('portfolio-strategy-perms', { around: [ui.page.getByRole('menuitem').first(), ui.page.getByRole('menuitem').last()], margin: 135 });
      await ui.click(ui.page.getByRole('menuitem', { name: 'Group Member Manager' }));
    });
    await shot('group-member-manager', { around: dialog, margin: 26 });
    await say('add', async () => {
      await ui.click(ui.button('Create'));
      await expect(ui.button(`Edit ${group}`)).toBeVisible();
      await ui.click(ui.button('Add members'));
      await ui.search(ui.dialog().getByRole('textbox'), people.teamLead.name);
      await ui.click(ui.button('Add to group'));
      await expect(ui.page.getByRole('row', { name: new RegExp(people.teamLead.email) })).toBeVisible();
    });
    await say('limits', async () => {
      await ui.signOut();
      await ui.signIn(people.teamLead);
    });
    await say('groups', async () => {
      await ui.click(ui.menu('Groups'));
      await ui.choose(ui.button(/^(Entwicklung|Teamleitung|Buchungsplattform Administrators)$/).first(), 'Entwicklung');
      await ui.settled();
    });
    await say('done');
  },
});
