import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const application = '宿泊予約サイト';
const group = 'Developers';

scenario({
  id: 'people/03-group-permissions',
  title: 'Decide what a group may do',
  narration: {
    why: 'Our developers work on the booking site. They should build freely, but not change production by accident.',
    open: 'Open the group permissions of the application. The table shows what each group can do in each environment. Choose the group.',
    values: 'First, what they may do with values, in each environment. In development and test, they change them.',
    production: 'In production, they only view them. For a finer choice, you can also set every permission on its own.',
    features: 'Then, what they may do with the features themselves. Developers create, edit and delete them.',
    strategies: 'And whether they may manage the strategies this application shares.',
    save: 'Save it, and it applies to every member straight away.',
    done: 'Now nobody turns on a feature for your customers without the permission to do it.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio('Customer Experience');
    await world.application(application, 'お客様向けの宿泊予約サイト');
    await world.group({ id }, group);
    await ui.signIn(people.administrator);
    await ui.openFeatures(application);
  },
  play: async ({ ui, say, shot }) => {
    const press = async (id: string) => {
      await ui.scrollTo(ui.id(id));
      await ui.click(ui.id(id));
      await expect(ui.id(id)).toBeChecked();
    };
    await say('why');
    await say('open', async () => {
      await ui.click(ui.menu('Group permissions'));
      await ui.click(ui.id(`group-access-open-${group}`));
    });
    await say('values', async () => {
      for (const environment of ['development', 'test']) await press(`group-level-${environment}-change`);
    });
    await say('production', () => press('group-level-production-view'));
    await say('features', () => press('group-permissions-feature-role-all'));
    await say('strategies', () => press('group-permissions-strategy-role-create'));
    await say('save', async () => {
      await ui.click(ui.id('group-permissions-update'));
      await expect(ui.page.getByText(`Group '${group}' updated`).first()).toBeVisible();
    });
    // once it is saved, as the bar with the save button covers part of the page
    await shot('app-strategy-perms', {
      around: [ui.page.getByText('Across the whole application'), ui.id('group-permissions-feature-role-none'), ui.id('group-permissions-strategy-role-all')], margin: 26,
    });
    await shot('fh-group-permissions', { pageOnly: true });
    await say('done');
  },
});
