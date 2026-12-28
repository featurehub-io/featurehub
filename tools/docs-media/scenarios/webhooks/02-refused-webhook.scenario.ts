import { expect } from '@playwright/test';
import { Receiver, hooks } from '../../src/receiver';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const header = 'X-Api-Key';
let receiver: Receiver;

scenario({
  id: 'webhooks/02-refused-webhook',
  title: 'Find out why a webhook was refused',
  narration: {
    why: 'Our partner system has stopped hearing about changes. Let us find out why.',
    history: 'Open the integrations, choose production, and look at the history. The last message was answered with 401. That means the key was refused.',
    reason: 'The other team tell us that they have changed their key. So we need to change it here, too.',
    clear: 'In the configuration, clear the header, as an encrypted value can\'t be edited. Then type the new key, and encrypt it again.',
    save: 'Save, and send a test.',
    done: 'The history now shows 200, so it works. Had 5 messages in a row failed, FeatureHub would have turned the webhook off, and we would have to turn it on again.',
  },
  prepare: async (world, ui) => {
    receiver = await Receiver.start();
    receiver.require(header, 'partner-key-new');
    const application = await world.application('Portail partenaires', 'Les réservations des agences partenaires');
    const key = 'INSTANT_COMMISSION';
    await world.feature(application, { key, name: 'Commission immédiate', values: { development: true, test: true, production: false } });
    const hook = 'webhook.features';
    await world.integration(application, 'production', {
      [`${hook}.enabled`]: 'true', [`${hook}.endpoint`]: `${hooks}/partners`,
      [`${hook}.headers.${header}`]: 'partner-key-old', [`${hook}.encrypt`]: `${hook}.headers.${header}`,
    });
    await world.setValue(application, key, 'BOOLEAN', 'production', true);
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say }) => {
    try {
      await say('why');
      await say('history', async () => {
        await ui.openIntegrations('production', 'Webhook: Feature updates');
        await expect(ui.page.getByText('401').first()).toBeVisible();
      });
      await say('reason');
      await say('clear', async () => {
        await ui.click(ui.button('Webhook Configuration'));
        await ui.click(ui.button('Clear HTTP header'));
        await ui.type(ui.field('Value'), 'partner-key-new');
        await ui.click(ui.page.getByRole('checkbox', { name: `Encrypt ${header}` }));
      });
      await say('save', async () => {
        await ui.click(ui.button('Save'));
        await expect(ui.page.getByText('updated with webhook details').first()).toBeVisible();
        await ui.click(ui.button('Test Webhook'));
        await expect.poll(() => receiver.received.length).toBe(1);
      });
      await say('done', async () => {
        await ui.click(ui.button('Webhook History'));
        await expect(ui.page.getByText('200').first()).toBeVisible();
      });
    } finally {
      await receiver.stop();
    }
  },
});
