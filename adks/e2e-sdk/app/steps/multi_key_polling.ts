import {Then, When} from '@cucumber/cucumber';
import {expect} from 'chai';
import axios, {AxiosResponse} from 'axios';
import waitForExpect from 'wait-for-expect';
import {SdkWorld} from '../support/world';
import {logger} from '../support/logging';

/** the keys being polled, in the order they are sent, and the last full response's etag */
interface MultiKeyPoll {
  keys: Array<string>;
  environmentIds: Array<string>;
  etag?: string;
  last?: AxiosResponse;
}

function multiKeyPoll(world: SdkWorld): MultiKeyPoll {
  const poll = (world as any).multiKeyPoll as MultiKeyPoll;
  expect(poll, 'no multi-key poll has been started').to.not.be.undefined;
  return poll;
}

async function pollEdge(world: SdkWorld, poll: MultiKeyPoll, etag?: string): Promise<AxiosResponse> {
  const query = poll.keys.map(k => `apiKey=${encodeURIComponent(k)}`).join('&');
  const url = `${world.featureUrl}/features?${query}&contextSha=0&sdk_version=2`;
  const response = await axios.get(url, {
    headers: etag ? {'If-None-Match': etag} : {},
    validateStatus: () => true,
  });
  logger.info(`multi-key poll ${url} (etag ${etag}) -> ${response.status}, etag ${response.headers['etag']}`);
  poll.last = response;
  return response;
}

function expectBothEnvironmentsWithTheFeature(world: SdkWorld, poll: MultiKeyPoll, response: AxiosResponse) {
  expect(response.status, `expected a full poll, got ${response.status}: ${JSON.stringify(response.data)}`).to.eq(200);
  const environments = response.data as Array<any>;
  expect(environments.map(e => e.id)).to.deep.eq(poll.environmentIds);
  for (const env of environments) {
    expect((env.features || []).map((f: any) => f.key), `environment ${env.id} has no feature ${world.feature.key}`)
      .to.include(world.feature.key);
  }
  const etag = response.headers['etag'];
  expect(etag, 'a full poll has an etag').to.not.be.undefined;
  // one tag per key; an unchanged environment used to give an empty tag
  const tags = etag.replace(/^W\//, '').replace(/"/g, '').split('//')[0].split(';').filter((t: string) => t.length > 0);
  expect(tags).to.have.length(poll.keys.length);
  // the environments hold different values, so their tags differ: tags out of key order would then fail the next 304
  expect(new Set(tags).size, `the environments should have different tags: ${etag}`).to.eq(poll.keys.length);
  poll.etag = etag;
}

When(/^I poll the feature server with the (client|server) evaluated keys of both environments$/, async function (evaluation: string) {
  const world = this as SdkWorld;
  const accounts = await world.serviceAccountApi.searchServiceAccountsInPortfolio(world.portfolio.id, true,
    world.serviceAccount.name, world.application.id, true);
  expect(accounts.status).to.eq(200);
  const account = accounts.data.find(sa => sa.id === world.serviceAccount.id);
  expect(account, 'cannot find the service account').to.not.be.undefined;
  expect(account.permissions, 'the service account needs a key for each of two environments').to.have.length(2);

  const poll: MultiKeyPoll = {
    keys: account.permissions.map(p => evaluation === 'client' ? p.sdkUrlClientEval : p.sdkUrlServerEval),
    environmentIds: account.permissions.map(p => p.environmentId),
  };
  poll.keys.forEach(k => expect(k, 'a permission has no API key').to.not.be.undefined);
  (world as any).multiKeyPoll = poll;

  // the cache may not have the new environments, their features or the value just set yet: a 200 can come back
  // before then, and when the rest arrives the etag changes and the next poll is not a 304. Until the value arrives
  // both environments can also hold the same versions and so the same tag (the SaaS cache hears of changes through
  // Pub/Sub, a moment later)
  const saved = await world.getFeatureValue();
  await waitForExpect(async () => {
    const response = await pollEdge(world, poll);
    expect(response.status).to.eq(200);
    expectEdgeHasTheSavedValue(world, response, saved.version);
    expectBothEnvironmentsWithTheFeature(world, poll, response);
  }, 10000, 500);
});

/** the environment the feature value was set in has reached the cache with the version MR saved */
function expectEdgeHasTheSavedValue(world: SdkWorld, response: AxiosResponse, version: number | undefined) {
  const environment = (response.data as Array<any>).find(e => e.id === world.environment.id);
  expect(environment, `the poll has no environment ${world.environment.id}`).to.not.be.undefined;
  const feature = (environment.features || []).find((f: any) => f.key === world.feature.key);
  expect(feature, `environment ${world.environment.id} has no feature ${world.feature.key} yet`).to.not.be.undefined;
  expect(feature.version, `the cache has version ${feature.version} of ${world.feature.key}, MR saved ${version}`)
    .to.eq(version);
}

Then('the poll returns both environments in key order, each with the feature', function () {
  const world = this as SdkWorld;
  const poll = multiKeyPoll(world);
  expectBothEnvironmentsWithTheFeature(world, poll, poll.last);
});

Then('polling again with the etag is not modified {int} times', async function (times: number) {
  const world = this as SdkWorld;
  const poll = multiKeyPoll(world);
  for (let count = 0; count < times; count++) {
    const response = await pollEdge(world, poll, poll.etag);
    expect(response.status,
      `poll ${count + 1} with etag ${poll.etag} should be 304, got ${response.status}: ${JSON.stringify(response.data)}`)
      .to.eq(304);
  }
});

Then('polling with the etag returns both environments in key order, each with the feature', async function () {
  const world = this as SdkWorld;
  const poll = multiKeyPoll(world);
  const previous = poll.etag;
  // the change takes a moment to reach the cache: wait for the version MR saved, not just any change
  const saved = await world.getFeatureValue();
  await waitForExpect(async () => {
    const response = await pollEdge(world, poll, previous);
    expect(response.status).to.eq(200);
    expectEdgeHasTheSavedValue(world, response, saved.version);
  }, 10000, 500);
  expectBothEnvironmentsWithTheFeature(world, poll, poll.last);
  expect(poll.etag).to.not.eq(previous);
});
