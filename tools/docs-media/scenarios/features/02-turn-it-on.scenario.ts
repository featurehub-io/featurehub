import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { Application, people } from '../../src/world';

const key = 'GROUP_BOOKINGS';

scenario({
  id: 'features/02-turn-it-on',
  title: 'Turn a feature on, one environment at a time',
  narration: {
    why: 'A feature has its own value in each environment, so you can turn it on where you are testing, and leave production alone.',
    open: 'Each column is an environment. Click the value in development to open it.',
    on: 'Change the default value to on, and save.',
    result: 'Development is on, while test and production are still off.',
    locked: 'Now open production. This value is locked, so it can\'t be changed until someone unlocks it.',
    unlock: 'When you are ready to release, unlock it, turn it on, and save.',
    lock: 'To protect it from accidental changes, open it again, lock it, and save.',
    done: 'The feature is now live in production, and the padlock shows that it is protected.',
  },
  prepare: async (world, ui) => {
    const application: Application = await world.application('Portal de Socios', 'Reservas y comisiones para agencias de viajes');
    await world.feature(application, {
      key, name: 'Reservas de grupo', description: 'Permite a las agencias reservar para grupos de más de diez viajeros',
    });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('open', () => ui.openValue(key, 'development'));
    await say('on', async () => {
      await ui.choose(ui.id('feature-value-boolean'), 'On');
      await ui.saveValue();
    });
    await say('result', () => expect(ui.value(key, 'development')).toHaveAccessibleName(/ON/));
    await say('locked', () => ui.openValue(key, 'production'));
    await shot('fh_lock_feature', { pageOnly: true, bottom: 560 });
    await say('unlock', async () => {
      await ui.click(ui.button('Click to unlock'));
      await ui.choose(ui.id('feature-value-boolean'), 'On');
      await ui.saveValue();
    });
    await say('lock', async () => {
      await ui.openValue(key, 'production');
      await ui.click(ui.button('Click to lock'));
      await ui.saveValue();
    });
    await say('done', () => expect(ui.value(key, 'production')).toHaveAccessibleName(/Locked.*ON/));
  },
});
