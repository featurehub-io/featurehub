import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const key = 'TRAVEL_INSURANCE';
const name = '旅行保険の提案';

scenario({
  id: 'features/04-describe-and-trace',
  title: 'Describe a feature, and see who changed it',
  narration: {
    why: 'Months from now, someone will ask what a flag is for. FeatureHub can hold the answer.',
    details: 'From the feature\'s menu, choose edit details.',
    link: 'The reference link is a good place for the ticket or design it came from.',
    update: 'Update it, and an arrow beside the name opens that link.',
    metadata: 'The same menu has metadata. This is free text for your own tools, such as the owning team, or when the flag should be removed.',
    set: 'Your build pipeline can read it through the API.',
    history: 'To see what has happened to a value, open it, and choose show history. '
      + 'You can see who changed it, when, and what it was before.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('予約サイト', '日本のお客様向けの予約サイト');
    await world.feature(application, {
      key, name, description: '予約の最後に旅行保険をおすすめします', values: { development: true },
    });
    await world.setValue(application, key, 'BOOLEAN', 'development', false);
    await world.setValue(application, key, 'BOOLEAN', 'development', true);
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('details', async () => {
      await ui.featureMenu(name, 'Edit details');
      await ui.field(/^Reference link/).waitFor();
    });
    await say('link', async () => {
      await ui.type(ui.field(/^Reference link/), 'https://tickets.example.com/browse/TRIP-1842');
    });
    await say('update', async () => {
      await ui.click(ui.dialog('Edit feature').getByRole('button', { name: 'Update', exact: true }));
      await expect(ui.dialog()).toHaveCount(0);
      await ui.settled();
    });
    const metadata = ui.dialog('Edit metadata for');
    await say('metadata', async () => {
      await ui.featureMenu(name, 'Edit metadata');
      await ui.type(metadata.getByRole('textbox'), '{"team": "ancillaries", "removeAfter": "2027-09-30"}');
    });
    const set = metadata.getByRole('button', { name: 'Set value' });
    await shot('fh-metadata-edit', { around: [ui.page.getByText('Edit metadata for').last(), metadata.getByRole('textbox'), set], margin: 26 });
    await say('set', async () => {
      await ui.click(set);
      await expect(ui.dialog()).toHaveCount(0);
      await ui.settled();
    });
    await say('history', async () => {
      await ui.openValue(key, 'development');
      const show = ui.button('Show history');
      await ui.scrollTo(show);
      await ui.click(show);
      // its rows arrive after the heading, and only then is there something to scroll to
      await expect(ui.page.getByText('Showing last 20')).toBeVisible();
      await ui.settled();
      await ui.scrollTo(ui.page.getByRole('row').last());
    });
    await shot('feature-history', {
      around: [ui.button('Hide history'), ui.page.getByRole('row').first(), ui.page.getByRole('row').last()],
    });
  },
});
