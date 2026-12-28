import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

scenario({
  id: 'slack/01-connect-slack',
  title: 'Connect FeatureHub to Slack',
  narration: {
    why: 'FeatureHub can tell your team in Slack when a feature changes. First, an administrator of the organization connects the two.',
    open: 'Open the system configuration, and then Slack.',
    app: 'The button at the top takes you to Slack, where you create an app for FeatureHub in your workspace. The documentation takes you through it.',
    token: 'Slack gives you a token for the app. Copy it into this field.',
    channel: 'Then type the ID of the channel that messages go to, unless an environment has one of its own.',
    save: 'Save it. FeatureHub encrypts the token, so nobody can read it here.',
    enable: 'Now that there is a token, you can enable Slack. Then save again.',
    done: 'Nothing is sent yet. For that, you choose the environments your team wants to hear about.',
  },
  prepare: async (world, ui) => {
    await world.settings({ 'site.url': 'https://featurehub.example.com', 'slack.enabled': false, 'slack.bearerToken': null, 'slack.defaultChannel': null });
    await ui.signIn(people.administrator);
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('open', async () => {
      await ui.click(ui.menu('System Config'));
      await ui.openSection(ui.section('Enable FeatureHub to send Slack messages'));
    });
    await say('app', () => expect(ui.page.getByText('Connect FeatureHub to Slack').first()).toBeVisible());
    await say('token', () => ui.type(ui.field('Slack Bot User OAuth Token'), 'xoxb-the-token-slack-gives-you'));
    await say('channel', () => ui.type(ui.field('Default Slack channel ID'), 'C0150T7AF25'));
    await shot('slack-system-config', { pageOnly: true });
    const saved = ui.page.getByText(/was successfully updated/);
    const enable = ui.page.getByRole('checkbox').first();
    await say('save', async () => {
      await ui.click(ui.button('Save'));
      await expect(enable).toBeVisible();
    });
    await expect(saved).toHaveCount(0);
    await say('enable', async () => {
      await ui.click(enable);
      await ui.click(ui.button('Save'));
      await expect(saved.first()).toBeVisible();
    });
    await say('done');
  },
});
