import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

scenario({
  id: 'system-config/01-site-address',
  title: 'Tell FeatureHub its own address',
  narration: {
    why: 'FeatureHub puts links to itself in the messages it sends to Slack, and other systems need its address, too. So it has to know what that is.',
    open: 'As an administrator of the organization, open the system configuration, and then the site configuration.',
    url: 'Type the address your colleagues use, starting with https.',
    save: 'Save it.',
    done: 'That\'s all. The other settings of the whole system are on this page as well, such as Slack and AI assistants.',
  },
  prepare: async (world, ui) => {
    await world.settings({ 'site.url': 'http://localhost:8085' });
    await ui.signIn(people.administrator);
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    const section = ui.section('Configure your FeatureHub system');
    await say('why');
    await say('open', async () => {
      await ui.click(ui.menu('System Config'));
      await ui.openSection(section);
    });
    await say('url', () => ui.type(ui.field('The URL of your organisation\'s FeatureHub app'), 'https://featurehub.example.com'));
    await shot('fh-website-url-config', { pageOnly: true, bottom: 480 });
    await say('save', async () => {
      await ui.click(ui.button('Save'));
      await expect(ui.page.getByText(/was successfully updated/).first()).toBeVisible();
    });
    await say('done', () => ui.openSection(section));
  },
});
