import {Given, Then, When} from '@cucumber/cucumber';
import {expect} from 'chai';
import waitForExpect from 'wait-for-expect';
import {Environment, UpdateEnvironment} from '../apis/mr-service';
import {SdkWorld} from '../support/world';
import {makeid, sleep} from '../support/random';
import {getWebserverExternalAddress, webhookRequests} from '../support/make_me_a_webserver';
import {EnrichedFeatures} from '../apis/webhooks';
import {featurehubCloudEventBodyParser} from 'featurehub-cloud-event-tools';

// what the server shows in place of a secret it holds encrypted (WebhookEncryptionService.ENCRYPTEDTEXT)
const PLACEHOLDER = 'ENCRYPTED-TEXT';
// the prefix of the settings the webhook sends as headers (WebhookFeature.WEBHOOK_HEADERS)
const HEADER_PREFIX = 'webhook.features.headers.';

function webhooksCannotReachUs(): boolean {
  return !process.env.EXTERNAL_NGROK && !!process.env.REMOTE_BACKEND;
}

async function environmentWithDetails(world: SdkWorld): Promise<Environment> {
  return (await world.environmentApi.getEnvironment(world.environment.id, false, false, true)).data;
}

async function saveWebhookSettings(world: SdkWorld, env: Environment, webhookEnvironmentInfo: Record<string, string>) {
  await world.environment2Api.updateEnvironmentV2(env.id, new UpdateEnvironment({
    version: env.version,
    webhookEnvironmentInfo: webhookEnvironmentInfo
  }));

  world.environment = await environmentWithDetails(world);

  // the webhook settings go out with the next feature change, so give the change time to arrive
  await sleep(3000);
}

Given('I update the environment for feature webhooks with secret headers', async function () {
  const world = this as SdkWorld;

  const app = await world.applicationApi.getApplication(world.application.id, true);
  world.application = app.data;
  world.environment = app.data.environments[0];

  world.webhookSecretHeaders = {
    'x-chago': `char-siu-${makeid(10)}`,
    'authorization': `bearer ormkorn-${makeid(16)}`,
  };

  const info: Record<string, string> = {
    'webhook.features.enabled': 'true',
    'webhook.features.endpoint': `${getWebserverExternalAddress()}/webhook`,
    'webhook.messages.enabled': 'false',
    'webhook.features.encrypt': Object.keys(world.webhookSecretHeaders).map(h => `${HEADER_PREFIX}${h}`).join(','),
  };

  Object.entries(world.webhookSecretHeaders).forEach(([name, value]) => info[`${HEADER_PREFIX}${name}`] = value);

  await saveWebhookSettings(world, world.environment, info);
});

Then('the environment shows each webhook secret as the placeholder', async function () {
  const world = this as SdkWorld;

  const info = (await environmentWithDetails(world)).webhookEnvironmentInfo ?? {};
  const shown = JSON.stringify(info);

  Object.entries(world.webhookSecretHeaders).forEach(([name, value]) => {
    expect(info[`${HEADER_PREFIX}${name}`], `secret header ${name} in ${shown}`).to.eq(PLACEHOLDER);
    expect(shown, `the value of secret header ${name} was returned`).to.not.contain(value);
  });

  const encryptionFields = Object.keys(info).filter(k => k.endsWith('.salt') || k.endsWith('.encrypted'));
  expect(encryptionFields, `the encrypted text or salt was returned in ${shown}`).to.be.empty;
});

When('I save the environment\'s webhook settings as they were shown', async function () {
  const world = this as SdkWorld;

  // the admin UI sends back each secret it didn't change as the placeholder it was shown
  const env = await environmentWithDetails(world);
  await saveWebhookSettings(world, env, {...env.webhookEnvironmentInfo});
});

When('I change the webhook secret header {string}', async function (name: string) {
  const world = this as SdkWorld;

  expect(world.webhookSecretHeaders[name], `${name} is not a secret header`).to.not.be.undefined;

  const env = await environmentWithDetails(world);
  const newValue = `juad-${makeid(12)}`;

  // the other secrets go back as the placeholder, as the admin UI sends them
  await saveWebhookSettings(world, env, {...env.webhookEnvironmentInfo, [`${HEADER_PREFIX}${name}`]: newValue});

  world.webhookSecretHeaders[name] = newValue;
});

Then('we receive a webhook with the secret headers', async function () {
  if (webhooksCannotReachUs()) {
    return;
  }

  const world = this as SdkWorld;

  await waitForExpect(async () => {
    const ours = webhookRequests.filter(r => r.events.find(ce => ce.type === 'enriched-feature-v1' &&
      (featurehubCloudEventBodyParser(ce) as EnrichedFeatures)?.environment?.environment?.id === world.environment.id));

    expect(ours, `no webhook arrived for environment ${world.environment.id}`).to.not.be.empty;

    ours.forEach(request => {
      Object.entries(world.webhookSecretHeaders).forEach(([name, value]) => {
        expect(request.headers[name], `header ${name} of the webhook`).to.eq(value);
      });
    });
  }, 10000, 200);
});
