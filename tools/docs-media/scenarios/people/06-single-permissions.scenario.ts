import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

const application = 'Application mobile';
const group = 'Testers';
const key = 'SEAT_SELECTION';

scenario({
  id: 'people/06-single-permissions',
  title: 'Choose single permissions for a group',
  narration: {
    why: 'Levels such as change and manage are shortcuts, each for a set of permissions. You can also choose every permission on its own.',
    open: 'Our testers need a mix of their own. Open the group, and then the test environment.',
    read: 'Read shows the features, with their values and strategies. It comes with every other permission.',
    set: 'Set value lets them change a value and its strategies, but not retire the feature.',
    retire: 'That is what retire is for. It hides a feature from your applications in this environment, or brings it back, but it can\'t change the value. We leave it off.',
    lock: 'Now production. With lock, they can protect a value, so that it can\'t be changed or retired until somebody unlocks it.',
    unlock: 'Unlock takes that protection away. To then change the value, they would need set value, too. Our testers get neither, so what they lock stays locked until somebody else decides.',
    extended: 'The last one, read extended feature data, is for service accounts. It lets an SDK receive extra properties with each feature. For a group of people, it makes no difference.',
    save: 'These mixes are not one of the levels, so they are called custom. Save them.',
    signIn: 'Let\'s see what that means for Misaki, who is one of the testers. She signs in with her own account. Remember, in test she has read and set value. In production, she has read and lock.',
    test: 'In test, she turns the feature on. She could add a strategy, too, but not retire the feature.',
    production: 'In production, she can see the value, but not change it. She has found a problem, so she locks it, and saves.',
    done: 'Now she can\'t unlock it, either. Somebody with the unlock permission has to do that.',
  },
  prepare: async (world, ui) => {
    const portfolio = await world.portfolio(firstPortfolio);
    const app = await world.application(application, 'Réservations et cartes d\'embarquement sur mobile');
    await world.feature(app, {
      key, name: 'Choix du siège', description: 'Choisir son siège pendant la réservation', values: { development: true, test: false, production: false },
    });
    const testers = await world.group(portfolio, group);
    await world.groupPermissions(portfolio, testers, app, [], { development: ['READ'] });
    await world.person(people.tester, [testers]);
    await ui.signIn(people.administrator);
    await ui.openFeatures(application);
    await ui.click(ui.menu('Group permissions'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    const permission = (environment: string, name: string) => ui.id(`group-permission-${environment}-${name}`);
    const allow = async (environment: string, name: string) => {
      await ui.scrollTo(permission(environment, name));
      await ui.click(permission(environment, name));
      await expect(permission(environment, name)).toBeChecked();
    };
    /** Moves the mouse to a permission that is talked about, but left as it is. */
    const point = async (environment: string, name: string) => {
      await expect(permission(environment, name)).not.toBeChecked();
      const { x, y, width, height } = (await permission(environment, name).boundingBox())!;
      await ui.page.mouse.move(x + width / 2, y + height / 2);
    };
    await say('why');
    await say('open', async () => {
      await ui.click(ui.id(`group-access-open-${group}`));
      await ui.click(ui.id('group-permissions-more-test'));
      await expect(permission('test', 'READ')).toBeVisible();
    });
    await say('read', () => allow('test', 'READ'));
    await say('set', () => allow('test', 'SET_VALUE'));
    await say('retire', () => point('test', 'RETIRE'));
    await say('lock', async () => {
      await ui.click(ui.id('group-permissions-more-production'));
      await allow('production', 'LOCK');
      await expect(permission('production', 'READ')).toBeChecked();
    });
    await say('unlock', () => point('production', 'UNLOCK'));
    await say('extended', () => point('production', 'EXTENDED_DATA'));
    await say('save', async () => {
      await ui.click(ui.id('group-permissions-update'));
      await expect(ui.page.getByText(`Group '${group}' updated`).first()).toBeVisible();
      // saving closes them
      for (const environment of ['test', 'production']) await ui.click(ui.id(`group-permissions-more-${environment}`));
      await expect(permission('production', 'LOCK')).toBeChecked();
    });
    await shot('fh-single-permissions', {
      around: [ui.id('group-level-test-none'), ui.id('group-permissions-more-test'), permission('test', 'READ'), permission('production', 'READ')], margin: 26,
    });
    await say('signIn', async () => {
      await ui.signOut();
      await ui.signIn(people.tester);
      await ui.openFeatures(application);
    });
    await say('test', async () => {
      await ui.openValue(key, 'test');
      await ui.choose(ui.id('feature-value-boolean'), 'On');
      await ui.saveValue();
    });
    await say('production', async () => {
      await ui.openValue(key, 'production');
      await ui.click(ui.button('Click to lock'));
      await ui.saveValue();
    });
    await say('done', async () => {
      await ui.openValue(key, 'production');
      await expect(ui.page.getByText(/is locked/).first()).toBeVisible();
      await expect(ui.button('Click to unlock')).toHaveCount(0);
    });
    await shot('fh-locked-for-testers', { pageOnly: true, bottom: 560 });
  },
});
