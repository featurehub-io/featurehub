import { expect } from '@playwright/test';
import { Receiver } from '../../src/receiver';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const channel = 'C04RELEASES';
let receiver: Receiver;

scenario({
  id: 'slack/02-environment-channel',
  title: 'Send an environment\'s changes to a Slack channel',
  narration: {
    why: 'Slack is connected. Now our team wants to hear about every change in production, in a channel of its own.',
    open: 'Open the application\'s integrations, choose production, and then Slack.',
    enable: 'Enable it, and type the ID of the team\'s channel. If you leave that empty, messages go to the default channel.',
    save: 'Save it.',
    change: 'Now, when somebody changes a feature in production,',
    sent: 'Slack gets a message with who changed it, when, and what the value was before. Here you can see that it was delivered.',
    done: 'If a message doesn\'t arrive, this is the place to find out why. For a private channel, invite the FeatureHub app to it first.',
  },
  prepare: async (world, ui) => {
    receiver = await Receiver.start();
    await receiver.beSlack();
    await world.settings({
      'site.url': 'https://featurehub.example.com', 'slack.enabled': true,
      'slack.bearerToken': 'xoxb-the-token-slack-gives-you', 'slack.defaultChannel': 'C0150T7AF25',
    });
    const application = await world.application('空港ラウンジ', 'ラウンジの検索と予約');
    await world.feature(application, { key: 'GUEST_PASSES', name: '同伴者パス', values: { development: true, test: true, production: false } });
    await world.feature(application, { key: 'LOUNGE_RATINGS', name: 'ラウンジの評価', values: { development: true, test: true, production: true } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    try {
      await say('why');
      await say('open', () => ui.openIntegrations('production', 'Slack'));
      await say('enable', async () => {
        await ui.click(ui.page.getByRole('checkbox').first());
        await ui.type(ui.field(/^Slack channel ID/), channel);
      });
      await say('save', () => ui.click(ui.button('Save')));
      await ui.settled();
      await say('change', async () => {
        await ui.click(ui.menu('Features'));
        await ui.settled();
        await ui.openValue('GUEST_PASSES', 'production');
        await ui.pick(ui.id('feature-value-editor').getByRole('button', { name: 'Off', exact: true }), 'On');
        await ui.saveValue();
        await expect.poll(() => receiver.received.length).toBeGreaterThan(0);
      });
      const { body } = receiver.received[0];
      expect(body.channel).toBe(channel);
      expect(body.blocks[0].text.text).toContain('GUEST_PASSES');
      await say('sent', async () => {
        await ui.openIntegrations('production', 'Slack');
        await expect(ui.page.getByText(/Successfully delivered/).first()).toBeVisible();
      });
      await shot('slack-env-settings', { pageOnly: true });
      await say('done');
    } finally {
      await receiver.stop();
    }
  },
});
