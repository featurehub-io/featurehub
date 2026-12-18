import {After, Given, Then, When} from '@cucumber/cucumber';
import {expect} from 'chai';
import {
  ApplicationRolloutStrategyServiceApi,
  Configuration,
  CreatePersonalAccessToken,
  CreatePersonDetails,
  CreateApplication,
  PersonalAccessTokenServiceApi,
  PersonServiceApi,
  PersonType,
  PortfolioServiceApi,
  RolloutStrategyValidationRequest,
  SystemConfigServiceApi,
  UpdatedSystemConfig,
  UpdatedSystemConfigs
} from '../apis/mr-service';
import {ApiUser, SdkWorld} from '../support/world';
import {
  createPersonalAccessToken,
  heldScopes,
  knownScopes,
  NamedPersonalAccessToken,
  runWithPersonalAccessToken,
  scopeFrom,
  sessionTokenOf
} from '../support/personal_access_tokens';
import {makeid} from '../support/random';

const switchKey = 'security.personal-access-tokens.enabled';
const allowedScopesKey = 'security.personal-access-tokens.allowed-scopes';

function namedToken(world: SdkWorld, name: string): NamedPersonalAccessToken {
  const named = world.personalAccessTokens[name];
  expect(named, `no personal access token called ${name} in this scenario`).to.not.be.undefined;
  return named;
}

/** a configuration that sends this bearer token as it is, with no session fallback for it */
function configWith(world: SdkWorld, token: string): Configuration {
  return new Configuration({basePath: world.adminUrl, accessToken: token, axiosInstance: world.axiosInstance});
}

function tokenConfig(world: SdkWorld, name: string): Configuration {
  return configWith(world, namedToken(world, name).created.token);
}

/** a well formed token (prefix, random part and checksum) that was never issued */
function unissuedToken(): string {
  const body = makeid(43);
  // the checksum is the CRC32 of the random part, in base62 and padded to six characters
  let crc = 0xFFFFFFFF;
  for (const ch of Buffer.from(body, 'ascii')) {
    crc ^= ch;
    for (let i = 0; i < 8; i++) {
      crc = (crc >>> 1) ^ (0xEDB88320 & -(crc & 1));
    }
  }
  crc = (crc ^ 0xFFFFFFFF) >>> 0;
  const alphabet = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz';
  let checksum = '';
  for (let n = crc; n > 0; n = Math.floor(n / 62)) {
    checksum = alphabet[n % 62] + checksum;
  }
  return `fhp_${body}_${checksum.padStart(6, '0')}`;
}

/** the person's id; ApiUser.me is filled in without being waited for, so it may not be there yet */
async function personIdOf(world: SdkWorld, user: ApiUser): Promise<string> {
  if (!user.me) {
    user.me = (await new PersonServiceApi(configWith(world, sessionTokenOf(user))).getPerson('self')).data;
  }
  return user.me.id.id;
}

async function expectStatus(call: () => Promise<any>, status: number, message?: string) {
  try {
    const response = await call();
    expect.fail(`expected ${status} but got ${response.status}`);
  } catch (e: any) {
    if (!e.response) throw e;
    expect(e.response.status, JSON.stringify(e.response.data)).to.eq(status);
    if (message) {
      expect(`${e.response.data}`).to.contain(message);
    }
  }
}

async function setTokensSwitch(world: SdkWorld, on: boolean) {
  // with the login session: once tokens are off, no token could turn them back on
  const api = new SystemConfigServiceApi(configWith(world, sessionTokenOf(world.superuser)));
  const existing = (await api.getSystemConfig([switchKey])).data.configs?.find(c => c.key === switchKey);
  const result = await api.createOrUpdateSystemConfigs(new UpdatedSystemConfigs({
    configs: [new UpdatedSystemConfig({key: switchKey, version: existing?.version ?? -1, value: on})]
  }));
  expect(result.status).to.eq(200);
}

// whichever way the scenario ends, the organisation keeps its tokens
After({tags: '@pat-switch'}, async function () {
  await setTokensSwitch(this as SdkWorld, true);
});

/** [scopes] limits them; null clears the setting, which allows every scope, including any added later */
async function setAllowedScopes(world: SdkWorld, scopes: string[] | null) {
  // with the login session: a token the change suspends could not undo it
  const api = new SystemConfigServiceApi(configWith(world, sessionTokenOf(world.superuser)));
  const existing = (await api.getSystemConfig([allowedScopesKey])).data.configs?.find(c => c.key === allowedScopesKey);
  const result = await api.createOrUpdateSystemConfigs(new UpdatedSystemConfigs({
    configs: [new UpdatedSystemConfig({key: allowedScopesKey, version: existing?.version ?? -1, value: scopes})]
  }));
  expect(result.status).to.eq(200);
}

// whichever way the scenario ends, the organisation allows every scope again
After({tags: '@pat-allowed-scopes'}, async function () {
  await setAllowedScopes(this as SdkWorld, null);
});

When(/^the organisation only allows tokens with the scopes "([^"]*)"$/, async function (scopes: string) {
  await setAllowedScopes(this as SdkWorld, scopeFrom(scopes));
});

When('the organisation allows every token scope', async function () {
  await setAllowedScopes(this as SdkWorld, null);
});

Then(/^the token scopes offered allow only "([^"]*)"$/, async function (scopes: string) {
  const world = this as SdkWorld;
  const response = await world.currentUser.personalAccessTokenApi.listAccessTokenScopes();
  expect(response.status).to.eq(200);
  expect(response.data.map(s => s.name)).to.deep.eq(knownScopes);
  expect(response.data.every(s => s.description.length > 0)).to.be.true;
  expect(response.data.filter(s => s.allowed).map(s => s.name)).to.deep.eq(heldScopes(scopeFrom(scopes)));
});

// --- running steps with a token

Given(/^I use an? (read only|full access) personal access token$/, async function (scope: string) {
  const world = this as SdkWorld;
  await runWithPersonalAccessToken(world, world.currentUser, scopeFrom(scope));
});

Given(/^I use a personal access token with the scopes "([^"]*)"$/, async function (scope: string) {
  const world = this as SdkWorld;
  await runWithPersonalAccessToken(world, world.currentUser, scopeFrom(scope));
});

// --- making tokens

Given(/^I create a personal access token "([^"]*)" with the scopes "([^"]*)"$/, async function (name: string, scope: string) {
  const world = this as SdkWorld;
  await createPersonalAccessToken(world, world.currentUser, name, scopeFrom(scope));
});

Then(/^I cannot create an? (read only|full access) personal access token called "([^"]*)" because the organisation doesn't allow it$/,
  async function (scope: string, name: string) {
    const world = this as SdkWorld;
    await expectStatus(() => world.currentUser.personalAccessTokenApi.createOwnAccessToken(new CreatePersonalAccessToken({
      name, scopes: scopeFrom(scope)
    })), 403, "doesn't allow tokens with these scopes");
  });

Given(/^I create an? (read only|full access) personal access token "([^"]*)"$/, async function (scope: string, name: string) {
  const world = this as SdkWorld;
  await createPersonalAccessToken(world, world.currentUser, name, scopeFrom(scope));
});

Given(/^I create an? (read only|full access) personal access token "([^"]*)" that expires in (\d+) days$/,
  async function (scope: string, name: string, days: string) {
    const world = this as SdkWorld;
    await createPersonalAccessToken(world, world.currentUser, name, scopeFrom(scope), parseInt(days));
  });

Then(/^I cannot create a personal access token called "([^"]*)" that expires in (\d+) days because (?:of )?(.*)$/,
  async function (name: string, days: string, reason: string) {
    const world = this as SdkWorld;
    const statuses: Record<string, number> = {
      'the name is in use': 409, 'the expiry is too far away': 400, 'the name is empty': 400,
      'I am in no group': 403, 'tokens are turned off': 403
    };
    expect(statuses[reason], `unknown reason ${reason}`).to.not.be.undefined;
    await expectStatus(() => world.currentUser.personalAccessTokenApi.createOwnAccessToken(new CreatePersonalAccessToken({
      name, scopes: ['read'], expiresAt: new Date(Date.now() + parseInt(days) * 86400000)
    })), statuses[reason]);
  });

Then('the personal access token {string} was returned once, never to be cached', function (name: string) {
  const named = namedToken(this as SdkWorld, name);
  expect(named.response.headers['cache-control']).to.contain('no-store');
  expect(named.created.hint).to.eq(`fhp_…${named.created.token.slice(-4)}`);
});

Then(/^my personal access tokens include "([^"]*)" as (read only|full access), without its value$/,
  async function (name: string, scope: string) {
    const world = this as SdkWorld;
    const response = await world.currentUser.personalAccessTokenApi.listOwnAccessTokens();
    expect(response.status).to.eq(200);
    const found = response.data.find(t => t.name === name);
    expect(found, `${name} not in ${JSON.stringify(response.data)}`).to.not.be.undefined;
    expect(found.scopes).to.deep.eq(heldScopes(scopeFrom(scope)));
    expect(JSON.stringify(response.data)).to.not.contain(namedToken(world, name).created.token);
  });

Then(/^my personal access tokens expiring within (\d+) days are "([^"]*)"$/, async function (days: string, names: string) {
  const world = this as SdkWorld;
  const response = await world.currentUser.personalAccessTokenApi.listOwnAccessTokens(parseInt(days));
  const ours = Object.keys(world.personalAccessTokens);
  expect(response.data.map(t => t.name).filter(n => ours.includes(n))).to.deep.eq(names.split(',').map(n => n.trim()));
});

Then(/^the organisation's tokens expiring within (\d+) days include "([^"]*)" for (?:me|"([^"]*)")$/,
  async function (days: string, name: string, user?: string) {
    const world = this as SdkWorld;
    const owner = user ? world.namedUsers[user] : world.currentUser;
    const response = await world.superuser.personalAccessTokenApi.listOrganisationAccessTokens(parseInt(days), 0, 100);
    expect(response.status).to.eq(200);
    const ownerId = await personIdOf(world, owner);
    const person = response.data.people.find(p => p.person.id === ownerId);
    expect(person, `${owner.me.email} not in ${JSON.stringify(response.data.people.map(p => p.person.email))}`)
      .to.not.be.undefined;
    expect(person.tokens.map(t => t.name)).to.contain(name);
  });

// --- what a token may do

Then('the personal access token {string} describes itself', async function (name: string) {
  const world = this as SdkWorld;
  const named = namedToken(world, name);
  const response = await new PersonalAccessTokenServiceApi(tokenConfig(world, name)).getCurrentAccessToken();
  expect(response.status).to.eq(200);
  expect(response.data.tokenId).to.eq(named.created.id);
  expect(response.data.name).to.eq(name);
  expect(response.data.scopes).to.deep.eq(named.created.scopes);
  expect(response.data.person.id).to.eq(await personIdOf(world, named.owner));
});

Then('my login session is not a personal access token', async function () {
  const world = this as SdkWorld;
  await expectStatus(() => new PersonalAccessTokenServiceApi(configWith(world, sessionTokenOf(world.currentUser)))
    .getCurrentAccessToken(), 404);
});

Then('the personal access token {string} can list portfolios', async function (name: string) {
  const world = this as SdkWorld;
  const response = await new PortfolioServiceApi(tokenConfig(world, name)).findPortfolios();
  expect(response.status).to.eq(200);
});

Then(/^the personal access token "([^"]*)" is refused as (unauthorised|turned off|holding scopes the organisation doesn't allow)$/, async function (name: string, why: string) {
  const world = this as SdkWorld;
  const messages: Record<string, string | undefined> = {
    'turned off': 'personal access tokens are turned off',
    // suspended, not revoked: a revoked token would be refused without this message
    "holding scopes the organisation doesn't allow": "this token has scopes this organisation doesn't allow: full",
  };
  await expectStatus(() => new PortfolioServiceApi(tokenConfig(world, name)).findPortfolios(), 401, messages[why]);
});

Then('a well formed personal access token nobody issued is refused', async function () {
  const world = this as SdkWorld;
  await expectStatus(() => new PortfolioServiceApi(configWith(world, unissuedToken())).findPortfolios(), 401);
});

Then('a personal access token with a bad checksum is refused', async function () {
  const world = this as SdkWorld;
  const token = unissuedToken();
  const broken = token.slice(0, -1) + (token.endsWith('0') ? '1' : '0');
  await expectStatus(() => new PortfolioServiceApi(configWith(world, broken)).findPortfolios(), 401);
});

Then('the personal access token {string} cannot make or revoke personal access tokens', async function (name: string) {
  const world = this as SdkWorld;
  const named = namedToken(world, name);
  const api = new PersonalAccessTokenServiceApi(tokenConfig(world, name));
  await expectStatus(() => api.createOwnAccessToken(new CreatePersonalAccessToken({
    name: 'made by a token', scopes: ['read']
  })), 403);
  await expectStatus(() => api.revokeOwnAccessToken(named.created.id), 403);
  const ownerId = await personIdOf(world, named.owner);
  await expectStatus(() => api.revokeAllPersonAccessTokens(ownerId), 403);
  // but it may look at them
  expect((await api.listOwnAccessTokens()).status).to.eq(200);
});

Then('the personal access token {string} cannot create a person', async function (name: string) {
  const world = this as SdkWorld;
  await expectStatus(() => new PersonServiceApi(tokenConfig(world, name)).createPerson(new CreatePersonDetails({
    email: `${makeid(10)}@kwongpastry.example`, personType: PersonType.Person, groupIds: []
  })), 403);
});

// the person "there is a person who has not registered yet" made, so the searches find them whatever else is there
let unregistered: {email: string, personId: string} | undefined;

Given('there is a person who has not registered yet', async function () {
  const world = this as SdkWorld;
  const email = `${makeid(10)}@omuandco.example`;
  const created = await world.superuser.personApi.createPerson(new CreatePersonDetails({
    email, personType: PersonType.Person, groupIds: []
  }));
  expect(created.status).to.be.lessThan(205);
  unregistered = {email, personId: created.data.personId};
});

Then('searching for people with the personal access token {string} shows no registration tokens', async function (name: string) {
  const world = this as SdkWorld;
  expect(unregistered, 'a person who has not registered yet').to.not.be.undefined;
  // only that person, so a page of other people can't hide their registration
  const search = (api: PersonServiceApi) => api.findPeople(undefined, undefined, undefined, unregistered!.email);

  const withToken = await search(new PersonServiceApi(tokenConfig(world, name)));
  expect(withToken.status).to.eq(200);
  expect(withToken.data.outstandingRegistrations ?? []).to.be.empty;

  const withSession = await search(new PersonServiceApi(configWith(world, sessionTokenOf(world.superuser))));
  expect(withSession.status).to.eq(200);
  expect((withSession.data.outstandingRegistrations ?? []).map(r => r.id)).to.include(unregistered!.personId);
});

Then('I can read the feature flag', async function () {
  const world = this as SdkWorld;
  // not getFeatureValue, which takes a 404 for a value that isn't set: the token has to be able to read it
  const response = await world.currentUser.featureValueApi.getFeatureForEnvironment(world.environment.id, world.feature.key);
  expect(response.status).to.eq(200);
  expect(response.data.key).to.eq(world.feature.key);
});

Then('I cannot change the feature flag, as the token is read only', async function () {
  const world = this as SdkWorld;
  const value = await world.getFeatureValue();
  value.value = !value.value;
  value.whenUpdated = undefined;
  value.whoUpdated = undefined;
  await expectStatus(() => world.currentUser.featureValueApi.updateFeatureForEnvironment(world.environment.id,
    world.feature.key, value), 403, 'it needs the `feature-values` scope');
});

Then('I can change the feature flag with this token', async function () {
  const world = this as SdkWorld;
  const value = await world.getFeatureValue();
  // a new flag starts locked: unlocking it is part of the feature-values scope too
  value.locked = false;
  value.value = !value.value;
  value.whenUpdated = undefined;
  value.whoUpdated = undefined;
  const response = await world.currentUser.featureValueApi.updateFeatureForEnvironment(world.environment.id,
    world.feature.key, value);
  expect(response.status).to.eq(200);
});

Then(/^I cannot create an application, as the token needs the "([^"]*)" scope$/, async function (scope: string) {
  const world = this as SdkWorld;
  await expectStatus(() => world.currentUser.applicationApi.createApplication(world.portfolio.id, new CreateApplication({
    name: `always wonder ${makeid(6)}`, description: 'made by a token'
  })), 403, `\`${scope}\``);
});

Then('I can check application strategies before saving them', async function () {
  const world = this as SdkWorld;
  const api = new ApplicationRolloutStrategyServiceApi(world.currentUser.adminApiConfig);
  const response = await api.validate(world.application.id, new RolloutStrategyValidationRequest({
    customStrategies: [], sharedStrategies: []
  }));
  expect(response.status).to.eq(200);
});

// --- a superuser looking after other people's tokens

Then('the superuser can see the personal access token {string} of {string}', async function (name: string, user: string) {
  const world = this as SdkWorld;
  const owner = world.namedUsers[user];
  const response = await world.superuser.personalAccessTokenApi.listPersonAccessTokens(await personIdOf(world, owner));
  expect(response.status).to.eq(200);
  expect(response.data.map(t => t.name)).to.contain(name);
});

When('the superuser revokes the personal access token {string}', async function (name: string) {
  const world = this as SdkWorld;
  const named = namedToken(world, name);
  const response = await world.superuser.personalAccessTokenApi.revokePersonAccessToken(
    await personIdOf(world, named.owner), named.created.id);
  expect(response.status).to.eq(204);
});

When('the superuser revokes all the personal access tokens of {string}', async function (user: string) {
  const world = this as SdkWorld;
  const response = await world.superuser.personalAccessTokenApi.revokeAllPersonAccessTokens(
    await personIdOf(world, world.namedUsers[user]));
  expect(response.status).to.eq(204);
});

When('I revoke the personal access token {string}', async function (name: string) {
  const world = this as SdkWorld;
  const named = namedToken(world, name);
  const response = await named.owner.personalAccessTokenApi.revokeOwnAccessToken(named.created.id);
  expect(response.status).to.eq(204);
});

Then('I cannot look at other people\'s personal access tokens', async function () {
  const world = this as SdkWorld;
  await expectStatus(() => world.currentUser.personalAccessTokenApi.listOrganisationAccessTokens(), 403);
  const superuserId = await personIdOf(world, world.superuser);
  await expectStatus(() => world.currentUser.personalAccessTokenApi.listPersonAccessTokens(superuserId), 403);
});

When('the superuser deletes the user {string}', async function (user: string) {
  const world = this as SdkWorld;
  const response = await world.superuser.personApi.deletePerson(await personIdOf(world, world.namedUsers[user]));
  expect(response.status).to.eq(200);
});

// --- the organisation's switch

When(/^I turn personal access tokens (on|off) for the organisation$/, async function (onOff: string) {
  await setTokensSwitch(this as SdkWorld, onOff === 'on');
});
