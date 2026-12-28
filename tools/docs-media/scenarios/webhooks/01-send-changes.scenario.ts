import { expect } from '@playwright/test';
import { Receiver, hooks } from '../../src/receiver';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

let receiver: Receiver;

scenario({
  id: 'webhooks/01-send-changes',
  title: 'Tell another system when a feature changes',
  narration: {
    why: 'With a webhook, FeatureHub tells another system of yours whenever a feature changes. Ours starts the checks that follow a change in production.',
    open: 'Each environment of an application has a webhook of its own. Open the integrations, and choose production.',
    configure: 'Then open the webhook configuration.',
    url: 'Turn the webhook on, and type the address that FeatureHub should send the changes to.',
    header: 'Our system only accepts messages that have its key, so we add a header with the key in it.',
    encrypt: 'It is a secret, so have FeatureHub encrypt it.',
    save: 'Save it. From now on, nobody can read the key here.',
    change: 'Now, let us change a feature in production.',
    history: 'Back in the integrations, the history lists every message, and how the other system answered. 200 means that it was accepted.',
    details: 'The details show what was sent. It is the whole environment, and the keys of the features that changed.',
    done: 'The secret header is left out of them.',
  },
  prepare: async (world, ui) => {
    receiver = await Receiver.start();
    receiver.require('X-Api-Key', 'voyage-checks-2027');
    const application = await world.application('Reiseplaner', 'Reisen planen und mit anderen teilen');
    await world.feature(application, { key: 'SHARED_TRIPS', name: 'Reisen teilen', values: { development: true, test: true, production: false } });
    await world.feature(application, { key: 'OFFLINE_MAPS', name: 'Offline-Karten', values: { development: true, test: false, production: false } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    try {
      const header = 'X-Api-Key';
      await say('why');
      await say('open', () => ui.openIntegrations('production', 'Webhook: Feature updates'));
      await say('configure', () => ui.click(ui.button('Webhook Configuration')));
      await say('url', async () => {
        await ui.click(ui.page.getByRole('checkbox').first());
        await ui.type(ui.field('Webhook URL'), `${hooks}/featurehub`);
      });
      await say('header', async () => {
        await ui.click(ui.button('Add HTTP Header'));
        await ui.type(ui.field('HTTP Header'), header);
        await ui.type(ui.field('Value'), 'voyage-checks-2027');
      });
      await say('encrypt', () => ui.click(ui.page.getByRole('checkbox', { name: `Encrypt ${header}` })));
      await shot('webhook-config', { pageOnly: true });
      await say('save', async () => {
        await ui.click(ui.button('Save'));
        await expect(ui.page.getByText('updated with webhook details').first()).toBeVisible();
      });
      await say('change', async () => {
        await ui.click(ui.menu('Features'));
        await ui.settled();
        await ui.openValue('SHARED_TRIPS', 'production');
        await ui.pick(ui.id('feature-value-editor').getByRole('button', { name: 'Off', exact: true }), 'On');
        await ui.saveValue();
        await expect.poll(() => receiver.received.length).toBeGreaterThan(0);
      });
      expect(receiver.received.at(-1)!.body.featureKeys).toEqual(['SHARED_TRIPS']);
      const details = ui.button('View webhook details').first();
      await say('history', async () => {
        await ui.openIntegrations('production', 'Webhook: Feature updates');
        await expect(details).toBeVisible();
      });
      await shot('webhook-history', { pageOnly: true });
      await say('details', async () => {
        await ui.click(details);
        await expect(ui.dialog('Webhook details')).toBeVisible();
      });
      await shot('webhook-log');
      await say('done');
    } finally {
      await receiver.stop();
    }
  },
});
