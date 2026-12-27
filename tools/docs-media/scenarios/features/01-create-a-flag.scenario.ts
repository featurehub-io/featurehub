import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const application = 'Traveller Website';

scenario({
  id: 'features/01-create-a-flag',
  title: 'Create your first feature flag',
  narration: {
    why: 'A feature flag lets you release code without turning it on for everyone. Let\'s create one in FeatureHub.',
    open: 'Open Features from the menu. Every feature belongs to an application, which you choose at the top.',
    create: 'Click create new feature.',
    name: 'Give the feature a name that the whole team will recognise.',
    key: 'The key is what your code asks for, so it must be unique in the application, and it can\'t contain spaces.',
    description: 'A short description helps others understand what the flag is for.',
    type: 'Then choose the type. A standard flag is either on or off.',
    save: 'Create it, and the feature appears in the table.',
    environments: 'It already has a value in every environment, and all of them are off. '
      + 'Production is also locked, so nobody can turn it on there by accident.',
  },
  prepare: async (world, ui) => {
    await world.application(application, 'The website where travellers search, book and manage their trips');
    await ui.signIn(people.administrator);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('open', () => ui.openFeatures(application));
    await say('create', () => ui.click(ui.button(/^Create new feature$/i)));
    const dialog = ui.dialog('Create New Feature');
    await say('name', () => ui.type(ui.field('Feature name'), 'Express checkout'));
    await say('key', () => ui.type(ui.field('Feature key'), 'EXPRESS_CHECKOUT'));
    await say('description', () => ui.type(ui.field(/^Description/), 'Pay for a trip in one step, with saved traveller details'));
    await say('type', () => ui.pick(dialog.getByRole('button', { name: 'Select feature type' }), 'Standard flag (boolean)'));
    await shot('fh_create_feature', {
      around: [ui.page.getByText('Create New Feature').last(), ui.field('Feature name'), dialog.getByRole('button', { name: 'Create', exact: true })],
      margin: 26,
    });
    await say('save', async () => {
      await ui.click(dialog.getByRole('button', { name: 'Create', exact: true }));
      await expect(ui.feature('Express checkout')).toBeVisible();
    });
    await say('environments', async () => {
      await ui.settled();
      await expect(ui.value('EXPRESS_CHECKOUT', 'production')).toHaveAccessibleName(/Locked.*OFF/);
    });
  },
});
