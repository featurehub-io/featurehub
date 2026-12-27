import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

scenario({
  id: 'features/03-value-types',
  title: 'Strings, numbers and remote configuration',
  narration: {
    why: 'Features are not only on or off. They can also hold text, a number, or a whole piece of configuration as JSON.',
    string: 'This one is a string. Open its value in development, type the text your application should use, and save.',
    number: 'A number works the same way. It can be whole, or a decimal.',
    json: 'For remote configuration, choose edit value to open the editor.',
    edit: 'Here we set how many search results to show, the currency, and whether to include nearby airports. '
      + 'FeatureHub checks that it is valid JSON before you can set it.',
    save: 'Set the value, and save it.',
    done: 'Your application can now read all three, and you can change them at any time without a new release.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Reise-App', 'Die mobile App für Reisende, für iOS und Android');
    await world.feature(application, { key: 'BANNER_TEXT', name: 'Begrüßungstext', valueType: 'STRING' });
    await world.feature(application, { key: 'MAX_BAGGAGE_KG', name: 'Maximales Gepäckgewicht', valueType: 'NUMBER' });
    await world.feature(application, { key: 'SEARCH_SETTINGS', name: 'Sucheinstellungen', valueType: 'JSON' });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('string', async () => {
      await ui.openValue('BANNER_TEXT', 'development');
      await ui.type(ui.field('Enter string value'), 'Willkommen an Bord!');
      await ui.saveValue();
    });
    await say('number', async () => {
      await ui.openValue('MAX_BAGGAGE_KG', 'development');
      await ui.type(ui.field('Enter number value'), '23.5');
      await ui.saveValue();
    });
    await say('json', async () => {
      await ui.openValue('SEARCH_SETTINGS', 'development');
      await ui.click(ui.button('default serve Edit value'));
    });
    const dialog = ui.dialog('Set feature value');
    await say('edit', () => ui.type(dialog.getByRole('textbox'), '{"resultsPerPage": 20, "currency": "EUR", "nearbyAirports": true}'));
    await say('save', async () => {
      await ui.click(dialog.getByRole('button', { name: 'Set value' }));
      await ui.saveValue();
    });
    await say('done', () => expect(ui.value('SEARCH_SETTINGS', 'development')).toHaveAccessibleName(/resultsPerPage/));
    await shot('feature-value-types', { pageOnly: true, bottom: 620 });
  },
});
