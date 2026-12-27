import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const application = '予約サイト';
const group = 'Developers';

scenario({
  id: 'people/03-group-permissions',
  title: 'Decide what a group may do',
  narration: {
    why: 'Our developers work on the booking site. They should build freely, but not change production by accident.',
    open: 'Open the group permissions of the application, and choose the group.',
    features: 'First, what they may do with features themselves. Developers create, edit and delete them.',
    strategies: 'Next, whether they may manage the strategies this application shares.',
    values: 'Then, what they may do with values, in each environment. In development and test, they read and change them.',
    production: 'In production, they only read.',
    save: 'Update the group, and it applies to every member straight away.',
    done: 'Now nobody turns on a feature for your customers without the permission to do it.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio('Customer Experience');
    await world.application(application, 'お客様向けの予約サイト');
    await world.group({ id }, group);
    await ui.signIn(people.administrator);
    await ui.openFeatures(application);
  },
  play: async ({ ui, say, shot }) => {
    const permission = (environment: string, role: string) => ui.id(`group-permission-${environment}-${role}`);
    await say('why');
    await say('open', async () => {
      await ui.click(ui.menu('Group permissions'));
      await ui.choose(ui.id('group-permissions-group'), group);
    });
    await say('features', () => ui.pick(ui.id('group-permissions-feature-role'), 'Create / Edit / Delete features'));
    await say('strategies', async () => {
      await ui.click(ui.id('group-permissions-strategy-role'));
      await shot('app-strategy-perms', { pageOnly: true, bottom: 520 });
      await ui.closeMenu();
    });
    await say('values', async () => {
      for (const environment of ['development', 'test']) {
        for (const role of ['READ', 'CHANGE_VALUE']) await ui.click(permission(environment, role));
      }
    });
    await say('production', () => ui.click(permission('production', 'READ')));
    await expect(permission('production', 'READ')).toBeChecked();
    await shot('fh-group-permissions', { pageOnly: true });
    await say('save', async () => {
      await ui.click(ui.id('group-permissions-update'));
      await expect(ui.page.getByText(`Group '${group}' updated`).first()).toBeVisible();
    });
    await say('done');
  },
});
