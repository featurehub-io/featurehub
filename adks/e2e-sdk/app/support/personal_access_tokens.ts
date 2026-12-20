import type {AxiosInstance, AxiosResponse, InternalAxiosRequestConfig} from 'axios';
import type {ApiUser, SdkWorld} from './world';
import {
  CreatedPersonalAccessToken,
  CreatePersonalAccessToken
} from '../apis/mr-service';
import {expect} from 'chai';
import {makeid} from './random';
import {logger} from './logging';

/**
 * Running scenarios with a personal access token instead of a login session.
 *
 * A scenario tagged @pat-full or @pat-read, or every scenario when E2E_PAT_SCOPE is `full` or `read`, gets the
 * superuser's requests sent with a token of that scope, made for the scenario and revoked after it. The step
 * "I use a full access personal access token" (or "read only", or "a personal access token with the scopes ...")
 * does the same part way through a scenario, for whoever is the current user.
 *
 * No token may call a session only operation (making or revoking a token, creating a person, logging in, setting a
 * password),
 * so while a user runs with a token those requests alone still go with their login session, as the admin app would.
 * Tokens made with "I create a ... personal access token {string}" are never swapped like this, so steps that check
 * what a token may not do see the real answer.
 */

export interface NamedPersonalAccessToken {
  owner: ApiUser;
  created: CreatedPersonalAccessToken;
  // the response that created it, for its headers
  response: AxiosResponse<CreatedPersonalAccessToken>;
}

// the operations no token may call, as method and path (mr-api.yaml and personal-access-tokens.yaml)
const sessionOnlyOperations: Array<[string, RegExp]> = [
  ['post', /\/mr-api\/person$/],
  ['post', /\/mr-api\/person\/[^/]+\/token-reset$/],
  ['get', /\/mr-api\/logout$/],
  ['post', /\/mr-api\/authentication\/[^/]+\/expiredTokenReset$/],
  ['put', /\/mr-api\/authentication\/[^/]+\/resetPassword$/],
  ['post', /\/mr-api\/person\/self\/access-tokens$/],
  ['delete', /\/mr-api\/person\/self\/access-tokens\/[^/]+$/],
  ['delete', /\/mr-api\/person\/[^/]+\/access-tokens$/],
  ['delete', /\/mr-api\/person\/[^/]+\/access-tokens\/[^/]+$/],
  ['post', /\/mr-api\/authentication$/],
  ['post', /\/mr-api\/login$/],
  ['put', /\/mr-api\/authentication\/[^/]+\/replaceTempPassword$/],
  ['put', /\/mr-api\/authentication\/[^/]+\/changePassword$/],
  ['post', /\/mr-api\/initialize$/],
];

// token in use for a user running with one => that user's login session
const sessionFor = new Map<string, string>();

function isSessionOnly(config: InternalAxiosRequestConfig): boolean {
  const method = (config.method ?? 'get').toLowerCase();
  const path = new URL(config.url ?? '', 'http://localhost').pathname;
  return sessionOnlyOperations.some(([m, p]) => m === method && p.test(path));
}

export function attachSessionOnlyFallback(axios: AxiosInstance) {
  axios.interceptors.request.use((config: InternalAxiosRequestConfig) => {
    const auth = config.headers?.['Authorization'] as string | undefined;
    const token = auth?.startsWith('Bearer ') ? auth.substring('Bearer '.length) : undefined;
    const session = token ? sessionFor.get(token) : undefined;
    if (session && isSessionOnly(config)) {
      logger.info('%s %s is session only, so it is sent with the login session', config.method, config.url);
      config.headers['Authorization'] = `Bearer ${session}`;
    }
    return config;
  }, (error) => Promise.reject(error));
}

export const knownScopes = ['read', 'feature-values', 'features', 'group-management', 'group-members',
  'portfolios-applications', 'full'];

/**
 * The scopes to ask for: "full access" or "read only", or scope names separated by spaces
 * ("features feature-values").
 */
export function scopeFrom(description: string): string[] {
  switch (description.toLowerCase().replace(/[\s_-]/g, '')) {
    case 'full':
    case 'fullaccess':
      return ['full'];
    case 'read':
    case 'readonly':
      return ['read'];
  }

  const names = description.toLowerCase().split(/\s+/).filter(n => n.length > 0);
  names.forEach(n => expect(knownScopes, `unknown personal access token scope ${n}`).to.include(n));
  return names;
}

/** the scopes a token asked for with [requested] holds: those, and read, which every token has */
export function heldScopes(requested: string[]): string[] {
  return knownScopes.filter(s => s === 'read' || requested.includes(s));
}

/** [user]'s login session, even while their requests carry a personal access token */
export function sessionTokenOf(user: ApiUser): string {
  return sessionFor.get(user.bearerToken) ?? user.bearerToken;
}

/** makes a token for [owner] with their login session, and remembers it so it is revoked after the scenario */
export async function createPersonalAccessToken(world: SdkWorld, owner: ApiUser, name: string,
                                                scopes: string[],
                                                expiresInDays?: number): Promise<NamedPersonalAccessToken> {
  const expiresAt = expiresInDays === undefined ? undefined : new Date(Date.now() + expiresInDays * 86400000);
  const response = await owner.personalAccessTokenApi.createOwnAccessToken(new CreatePersonalAccessToken({
    name, scopes, expiresAt
  }));
  expect(response.status).to.eq(201);
  expect(response.data.token).to.match(/^fhp_[A-Za-z0-9]{43}_[A-Za-z0-9]{6}$/);

  const named = {owner, created: response.data, response};
  // the name finds it in later steps, but two people can each have a token of the same name, so the cleanup list
  // keeps every one
  world.personalAccessTokens[name] = named;
  world.personalAccessTokensToRevoke.push(named);
  return named;
}

/** from now on [user]'s requests carry a new token of this scope, except the session only ones */
export async function runWithPersonalAccessToken(world: SdkWorld, user: ApiUser, scopes: string[]) {
  const session = sessionFor.get(user.bearerToken) ?? user.bearerToken;
  // back on the session first, so the token is made by a login, as it must be
  user.bearerToken = session;

  const named = await createPersonalAccessToken(world, user, `e2e ${scopes.join(' ')} ${makeid(12)}`, scopes);
  sessionFor.set(named.created.token, session);
  user.bearerToken = named.created.token;
  logger.info('now running with a personal access token %s with scopes %s', named.created.hint, scopes.join(' '));
}

/** puts every user back on their login session and revokes the tokens the scenario made */
export async function revokeScenarioTokens(world: SdkWorld) {
  // the owners of the tokens too: a user the scenario has since replaced under the same name still has their token
  const users = new Set<ApiUser>([world.superuser, ...Object.values(world.namedUsers),
    ...world.personalAccessTokensToRevoke.map(named => named.owner)]);
  if (world.user) users.add(world.user);

  for (const user of users) {
    const session = sessionFor.get(user.bearerToken);
    if (session) {
      sessionFor.delete(user.bearerToken);
      user.bearerToken = session;
    }
  }

  for (const named of world.personalAccessTokensToRevoke) {
    sessionFor.delete(named.created.token);
    try {
      await named.owner.personalAccessTokenApi.revokeOwnAccessToken(named.created.id);
    } catch (e: any) {
      // already revoked by the scenario, or the owner is gone
      logger.info('personal access token %s not revoked after the scenario: %s', named.created.hint,
        e?.response?.status);
    }
  }

  world.personalAccessTokens = {};
  world.personalAccessTokensToRevoke = [];
}
