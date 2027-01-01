import { APIRequestContext, APIResponse, expect, request, test } from '@playwright/test';
import * as path from 'path';
import { skipWithToken, tokenSession, usingToken } from './token';

/**
 * Seeds data straight through the MR API, so a test starts from a known state and only drives the UI for what it is
 * testing. The superuser is the one adks/e2e-sdk uses, so both suites can share one FeatureHub: on a new install it is
 * created through /mr-api/initialize.
 */
export const superuser = {
  email: process.env.FEATUREHUB_ADMIN_EMAIL ?? 'irina@i.com',
  password: process.env.FEATUREHUB_ADMIN_PASSWORD ?? 'password123',
};

/**
 * What a seeded portfolio is named after, so someone looking through a FeatureHub these tests have run against can
 * tell what each portfolio was for: the spec it was made by ("scheduled-rollouts.spec.ts" is "Scheduled rollouts").
 */
function specLabel(): string {
  try {
    const name = path.basename(test.info().file).replace(/\.spec\.ts$/, '').replace(/-/g, ' ');
    return name.charAt(0).toUpperCase() + name.slice(1);
  } catch {
    // not inside a test or hook
    return 'Admin UI test';
  }
}

/** The test, or the hook's spec, a portfolio was made for, as its description. */
function testDescription(): string {
  try {
    return test.info().titlePath.join(' › ');
  } catch {
    return '';
  }
}

/** [url] ending in a slash, so the relative paths the calls use are added to any path it has. */
function withSlash(url: string): string {
  return url.endsWith('/') ? url : `${url}/`;
}

/** The calls made to the MR API, which Playwright's own requests have and [TokenRequests] has too. */
type Requests = Pick<APIRequestContext, 'get' | 'put' | 'fetch' | 'dispose'>;

/**
 * Calls made when FEATUREHUB_TOKEN is set, whose token is a real person's. They are made by Node and not by Playwright, which
 * keeps the headers of a request that gets no response in the error of its step: that goes into the report before a test
 * sees the error, so taking the token out of what is thrown isn't enough.
 */
class TokenRequests {
  constructor(private readonly baseURL: string, private readonly token: string) {}

  async fetch(url: string, { method = 'GET', data }: { method?: string; data?: unknown } = {}): Promise<APIResponse> {
    const response = await fetch(new URL(url, this.baseURL), {
      method,
      headers: { Authorization: `Bearer ${this.token}`, ...(data === undefined ? {} : { 'Content-Type': 'application/json' }) },
      body: data === undefined ? undefined : JSON.stringify(data),
      signal: AbortSignal.timeout(20_000), // dispose has to finish within the minute an afterAll is given
    }).catch((e: Error) => {
      // what Node says went wrong, such as ECONNREFUSED: it has nothing of the request in it
      throw new Error(`${method} ${url} got no response: ${(e.cause as { code?: string })?.code ?? e.message}`);
    });
    const text = await response.text();
    return {
      ok: () => response.ok,
      status: () => response.status,
      headers: () => Object.fromEntries(response.headers),
      text: async () => text,
      json: async () => JSON.parse(text),
    } as APIResponse;
  }

  get = (url: string) => this.fetch(url);
  put = (url: string, options?: { data?: unknown }) => this.fetch(url, { ...options, method: 'PUT' });

  async dispose() {}
}

/** A suffix that keeps names made by different tests and runs apart. */
export function uniqueSuffix(): string {
  return Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
}

export interface Seeded {
  portfolio: { id: string; name: string };
  application: { id: string; name: string };
  environment: { id: string; name: string };
  serviceAccount: { id: string; name: string };
}

/** An environment policy, as the MR API gives it. */
export interface EnvironmentPolicy {
  id: string;
  name: string;
  description?: string | null;
  colour: string;
  lockDefault: boolean;
  retireDefault: boolean;
  aiChanges: boolean;
  deleteWarning: boolean;
  legacyProduction: boolean;
  originalProduction: boolean;
  version: number;
  environments?: Array<{ id: string; name: string; applicationId: string; applicationName: string }> | null;
}

/** A person made by a test, with the password they sign in with. */
export interface Person {
  id: string;
  name: string;
  email: string;
  password: string;
}

/** An application or portfolio strategy as the strategy lists give it. */
export interface SharedStrategy {
  strategy: {
    id: string;
    name: string;
    attributes: Array<{ conditional: string; fieldName: string; type: string; values: any[] }>;
  };
}

/** What a group or a service account can be given in an environment. CHANGE_VALUE is both SET_VALUE and RETIRE. */
export type EnvironmentRole = 'READ' | 'LOCK' | 'UNLOCK' | 'CHANGE_VALUE' | 'SET_VALUE' | 'RETIRE';

export class MrApi {
  /**
   * The paths of what this connection made that isn't in something else it made: portfolios, and people (admin service
   * accounts among them). With FEATUREHUB_TOKEN, [dispose] deletes them again.
   */
  private readonly made = new Set<string>();

  private constructor(private readonly api: Requests, private readonly baseURL: string) {}

  /** The MR API as the superuser or, with FEATUREHUB_TOKEN, as the person that token belongs to (see token.ts). */
  static async connect(baseURL: string): Promise<MrApi> {
    if (usingToken()) {
      return MrApi.withToken(baseURL, tokenSession.token!);
    }
    const anonymous = await request.newContext({ baseURL: withSlash(baseURL) });
    let response = await anonymous.post('mr-api/login', { data: superuser });
    if (response.status() !== 200) {
      response = await anonymous.post('mr-api/initialize', {
        data: { ...superuser, emailAddress: superuser.email, name: 'Superuser',
          portfolio: 'First Portfolio', organizationName: 'SampleOrg' },
      });
    }
    expect(response.status(), `cannot log in or set up ${superuser.email}: ${await response.text()}`).toBe(200);
    const { accessToken } = await response.json();
    await anonymous.dispose();
    return MrApi.withToken(baseURL, accessToken);
  }

  /**
   * The MR API as [person], who must already be registered: for checking that the server itself refuses what the
   * Admin UI does not offer them. Use [send] to see the status of a call they should not be allowed to make.
   */
  static async connectAs(baseURL: string, person: { email: string; password: string }): Promise<MrApi> {
    skipWithToken('signs in to the MR API with a password, and FEATUREHUB_TOKEN is set');
    const anonymous = await request.newContext({ baseURL: withSlash(baseURL) });
    const response = await anonymous.post('mr-api/login', { data: { email: person.email, password: person.password } });
    expect(response.status(), `cannot log in as ${person.email}: ${await response.text()}`).toBe(200);
    const { accessToken } = await response.json();
    await anonymous.dispose();
    return MrApi.withToken(baseURL, accessToken);
  }

  /** The MR API as whoever [accessToken] belongs to, such as an admin service account. */
  static async withToken(baseURL: string, accessToken: string): Promise<MrApi> {
    if (usingToken()) {
      const url = tokenSession.mrUrl ?? baseURL;
      return new MrApi(new TokenRequests(withSlash(url), accessToken), url);
    }
    return new MrApi(await request.newContext({
      baseURL: withSlash(baseURL), extraHTTPHeaders: { Authorization: `Bearer ${accessToken}` },
    }), baseURL);
  }

  /** Makes any call to the MR API ([path] is after /mr-api) and gives back the response, whatever its status. */
  async send(method: 'GET' | 'POST' | 'PUT' | 'DELETE', path: string, data?: object): Promise<APIResponse> {
    const response = await this.api.fetch(`mr-api${path}`, { method, data });
    if (method === 'POST' && response.ok()) {
      if (path === '/portfolio') this.made.add(`/portfolio/${(await response.json()).id}`);
      if (path === '/person') this.made.add(`/person/${(await response.json()).personId}`);
    }
    return response;
  }

  private async post(path: string, data: object): Promise<any> {
    const response = await this.send('POST', path, data);
    expect(response.ok(), `POST ${path}: ${response.status()} ${await response.text()}`).toBeTruthy();
    return response.json();
  }

  private async get(path: string): Promise<any> {
    const response = await this.api.get(`mr-api${path}`);
    expect(response.ok(), `GET ${path}: ${response.status()} ${await response.text()}`).toBeTruthy();
    return response.json();
  }

  /**
   * A portfolio of its own with an application (which comes with a "production" environment) and a service account
   * that has no permissions yet: setup progress steps 1 to 5 are done, step 6 is not.
   *
   * The portfolio is named after [label], a few words saying what it is for (by default, its spec's name), and its
   * description is the test it was made for, so the data a run leaves behind can be found by what it covers.
   */
  async seedApplicationWithServiceAccount(label: string = specLabel()): Promise<Seeded> {
    const suffix = uniqueSuffix();
    const portfolio = await this.post('/portfolio', { name: `${label} ${suffix}`, description: (testDescription() || label).slice(0, 255) });
    const application = await this.post(`/portfolio/${portfolio.id}/application`,
      { name: `Always Wonder ${suffix}`, description: 'always wonder' });
    const environments: any[] = await this.get(`/application/${application.id}/environment`);
    const environment = environments.find(e => e.name === 'production') ?? environments[0];
    expect(environment, 'a new application has an environment').toBeDefined();
    const serviceAccount = await this.post(`/portfolio/${portfolio.id}/service-account`,
      { name: `chago-${suffix}`, description: 'chago' });
    return {
      portfolio: { id: portfolio.id, name: portfolio.name },
      application: { id: application.id, name: application.name },
      environment: { id: environment.id, name: environment.name },
      serviceAccount: { id: serviceAccount.id, name: serviceAccount.name },
    };
  }

  /** A feature in [applicationId]: its key is also its name. */
  async createFeature(applicationId: string, key: string, valueType: 'BOOLEAN' | 'STRING' | 'NUMBER' | 'JSON' = 'BOOLEAN') {
    const features: any[] = await this.post(`/application/${applicationId}/features`, { key, name: key, valueType });
    return features.find(f => f.key === key);
  }

  async createGroup(portfolioId: string, name: string): Promise<{ id: string; name: string }> {
    const group = await this.post(`/portfolio/${portfolioId}/group`, { name });
    return { id: group.id, name: group.name };
  }

  /** The environment roles a group has, by environment id. */
  async groupEnvironmentRoles(groupId: string): Promise<Record<string, string[]>> {
    const group = await this.get(`/group/${groupId}?includeGroupRoles=true`);
    return Object.fromEntries((group.environmentRoles ?? []).map((r: any) => [r.environmentId, r.roles ?? []]));
  }

  /** The roles the group has across the seeded application, in order. */
  async groupApplicationRoles(groupId: string): Promise<string[]> {
    const group = await this.get(`/group/${groupId}?includeGroupRoles=true`);
    return (group.applicationRoles ?? []).flatMap((r: { roles: string[] }) => r.roles).sort();
  }

  /** A new environment in [applicationId], after the ones it has. */
  async createEnvironment(applicationId: string, name: string): Promise<{ id: string; name: string }> {
    const environment = await this.post(`/application/${applicationId}/environment`, { name, description: name });
    return { id: environment.id, name: environment.name };
  }

  /** The environments of [applicationId], in the order the Admin UI shows them, each with its policy. */
  async environments(applicationId: string): Promise<Array<{ id: string; name: string; policy?: EnvironmentPolicy | null }>> {
    return this.get(`/application/${applicationId}/environment`);
  }

  /** The name of the policy environment [name] of [applicationId] has, or undefined. */
  async environmentPolicyName(applicationId: string, name: string): Promise<string | undefined> {
    const environment = (await this.environments(applicationId)).find(e => e.name === name);
    expect(environment, `environment ${name}`).toBeDefined();
    return environment!.policy?.name;
  }

  /** The policy of [portfolioId] named [name], or undefined, with the environments that have it. */
  async environmentPolicy(portfolioId: string, name: string): Promise<EnvironmentPolicy | undefined> {
    const policies: EnvironmentPolicy[] =
      (await this.get(`/portfolio/${portfolioId}/environment-policy?includeEnvironments=true`)).policies;
    return policies.find(p => p.name === name);
  }

  /** A new environment policy in [portfolioId]. */
  async createEnvironmentPolicy(portfolioId: string, policy: Partial<EnvironmentPolicy> & { name: string }): Promise<EnvironmentPolicy> {
    return this.post(`/portfolio/${portfolioId}/environment-policy`, policy);
  }

  /** Gives environment [environmentId] of [applicationId] the policy [policyId]. */
  async setEnvironmentPolicy(applicationId: string, environmentId: string, policyId: string) {
    const environment = (await this.environments(applicationId)).find(e => e.id === environmentId) as any;
    const response = await this.api.put(`mr-api/application/${applicationId}/environment`,
      { data: { id: environmentId, version: environment.version, policyId } });
    expect(response.ok(), `PUT environment policy: ${response.status()} ${await response.text()}`).toBeTruthy();
  }

  async featureValue(environmentId: string, key: string): Promise<any> {
    return this.get(`/features/${environmentId}/feature/${key}`);
  }

  /** The application strategies of [applicationId], each with its rules (attributes) and where it is used. */
  async applicationStrategies(applicationId: string): Promise<SharedStrategy[]> {
    return (await this.get(`/application/${applicationId}/strategy?includeUsage=true`)).items;
  }

  /** The portfolio strategies of [portfolioId], each with its rules (attributes) and where it is used. */
  async portfolioStrategies(portfolioId: string): Promise<SharedStrategy[]> {
    return (await this.get(`/portfolio/${portfolioId}/strategy?includeUsage=true`)).items;
  }

  /** A new application strategy in [applicationId] for people in [country] (lower case, e.g. "thailand"). */
  async createApplicationStrategy(applicationId: string, name: string, country: string): Promise<{ id: string; name: string }> {
    const created = await this.post(`/application/${applicationId}/strategy`, {
      name, attributes: [{ conditional: 'EQUALS', fieldName: 'country', type: 'STRING', values: [country] }],
    });
    return { id: created.id, name: created.name };
  }

  /** A new portfolio strategy in [portfolioId] for a custom string attribute that equals one of [values]. */
  async createPortfolioStrategy(portfolioId: string, name: string, fieldName: string, values: string[]): Promise<{ id: string; name: string }> {
    const created = await this.post(`/portfolio/${portfolioId}/strategy`, {
      name, attributes: [{ conditional: 'EQUALS', fieldName, type: 'STRING', values }],
    });
    return { id: created.id, name: created.name };
  }

  /** The features of [applicationId] by key, or an empty list. */
  async featureKeys(applicationId: string): Promise<string[]> {
    return (await this.get(`/application/${applicationId}/features`) as any[]).map(f => f.key);
  }

  async feature(applicationId: string, key: string): Promise<any> {
    return this.get(`/application/${applicationId}/features/${key}`);
  }

  /**
   * Changes a feature's value in an environment as the superuser: [changes] go over what it has now, version included,
   * e.g. { locked: false } to unlock it so others can change it. Every feature has a value in every environment from
   * the start, made as the environment's policy says: in the seeded "production" environment the production policy
   * makes it locked, and the server refuses (409) a change to a locked value, so to change one there give
   * { locked: false } as well.
   */
  async setFeatureValue(environmentId: string, key: string, changes: object) {
    const current = await this.get(`/features/${environmentId}/feature/${key}`);
    const response = await this.api.put(`mr-api/features/${environmentId}/feature/${key}`,
      { data: { ...current, key, ...changes } });
    expect(response.ok(), `PUT feature value ${key}: ${response.status()} ${await response.text()}`).toBeTruthy();
  }

  /** Unlocks a feature's value in an environment as the superuser, so others can change it. */
  async unlockFeatureValue(environmentId: string, key: string) {
    await this.setFeatureValue(environmentId, key, { locked: false });
  }

  /** The group that makes its members admins of [portfolioId], which FeatureHub creates with the portfolio. */
  async portfolioAdminGroup(portfolioId: string): Promise<{ id: string; name: string }> {
    const admin: any = (await this.groups(portfolioId)).find((g: any) => g.admin === true);
    expect(admin, `portfolio ${portfolioId} has an admin group`).toBeDefined();
    return { id: admin.id, name: admin.name };
  }

  async groups(portfolioId: string): Promise<Array<{ id: string; name: string }>> {
    return this.get(`/portfolio/${portfolioId}/group`);
  }

  /** The people in [groupId], by email. */
  async groupMemberEmails(groupId: string): Promise<string[]> {
    const group = await this.get(`/group/${groupId}?includeMembers=true`);
    return (group.members ?? []).map((p: any) => p.email);
  }

  /**
   * Gives [groupId] exactly these roles: portfolio roles, feature roles on [applicationId] and roles in each environment
   * named by id. Anything it had before is replaced.
   */
  async setGroupRoles(portfolioId: string, groupId: string, roles: {
    portfolio?: Array<'GROUP_MEMBER_MANAGER' | 'PORTFOLIO_STRATEGY_EDIT' | 'PORTFOLIO_STRATEGY_EDIT_AND_DELETE'>,
    applicationId?: string,
    application?: Array<'FEATURE_CREATE' | 'FEATURE_EDIT' | 'FEATURE_EDIT_AND_DELETE' | 'APP_STRATEGY_CREATE' | 'APP_STRATEGY_EDIT' | 'APP_STRATEGY_EDIT_AND_DELETE'>,
    environments?: Record<string, EnvironmentRole[]>,
  }) {
    const group = await this.get(`/group/${groupId}`);
    const response = await this.api.put(
      `mr-api/portfolio/${portfolioId}/v2/group?updateEnvironmentGroupRoles=true&updateApplicationGroupRoles=true`, {
        data: {
          id: groupId,
          version: group.version,
          portfolioRoles: roles.portfolio ?? [],
          applicationRoles: roles.applicationId
            ? [{ applicationId: roles.applicationId, groupId, roles: roles.application ?? [] }] : [],
          environmentRoles: Object.entries(roles.environments ?? {})
            .map(([environmentId, envRoles]) => ({ environmentId, groupId, roles: envRoles })),
        },
      });
    expect(response.ok(), `PUT group ${groupId}: ${response.status()} ${await response.text()}`).toBeTruthy();
  }

  /**
   * A new person in [groupIds], registered with a password so they can sign in straight away. The name is also the
   * start of their email address. With FEATUREHUB_TOKEN, it skips the test instead.
   */
  async createPerson(name: string, groupIds: string[]): Promise<Person> {
    // with FEATUREHUB_TOKEN there may be no password sign-in, and signIn could only be the token's person anyway
    skipWithToken('makes a person who signs in with a password, and FEATUREHUB_TOKEN is set');
    const email = `${name.toLowerCase().replace(/[^a-z0-9]+/g, '.')}@kwongpastry.example`;
    const password = `Juad-${uniqueSuffix()}`;
    const registration = await this.post('/person', { email, name, personType: 'PERSON', groupIds });
    const anonymous = await request.newContext({ baseURL: withSlash(this.baseURL) });
    const response = await anonymous.post('mr-api/authentication', {
      data: { name, email, password, confirmPassword: password, registrationToken: registration.token },
    });
    expect(response.ok(), `register ${email}: ${response.status()} ${await response.text()}`).toBeTruthy();
    await anonymous.dispose();
    return { id: registration.personId, name, email, password };
  }

  /** Someone who has been added and hasn't registered yet. */
  async invitePerson(name: string): Promise<{ id: string; email: string }> {
    const email = `${name.toLowerCase().replace(/[^a-z0-9]+/g, '.')}@kwongpastry.example`;
    const registration = await this.post('/person', { email, personType: 'PERSON', groupIds: [] });
    return { id: registration.personId, email };
  }

  /** The service accounts of [portfolioId]. */
  async serviceAccounts(portfolioId: string): Promise<Array<{ id: string; name: string; description?: string }>> {
    return this.get(`/portfolio/${portfolioId}/service-account`);
  }

  /** Gives [serviceAccountId] exactly [permissions] in [environmentId]. */
  async setServiceAccountPermissions(portfolioId: string, serviceAccountId: string, environmentId: string,
                                     permissions: EnvironmentRole[]) {
    const serviceAccount = await this.get(`/service-account/${serviceAccountId}?includePermissions=true`);
    const response = await this.api.put(`mr-api/portfolio/${portfolioId}/service-account`, {
      data: { ...serviceAccount, permissions: [{ environmentId, permissions }] },
    });
    expect(response.ok(), `PUT service account ${serviceAccountId}: ${response.status()} ${await response.text()}`)
      .toBeTruthy();
  }

  /** The feature groups of [applicationId], by name. */
  async featureGroupNames(applicationId: string): Promise<string[]> {
    return ((await this.get(`/application/${applicationId}/feature-groups`)).featureGroups ?? []).map((g: any) => g.name);
  }

  /** A feature group in an environment, giving [key] this value. */
  async createFeatureGroup(
    applicationId: string, environmentId: string, name: string, key: string, value: string | boolean, strategies: any[] = [],
  ) {
    const feature = await this.feature(applicationId, key);
    await this.post(`/application/${applicationId}/feature-groups`, {
      name, description: name, environmentId, features: [{ id: feature.id, value }], strategies,
    });
  }

  /** What the feature group called [name] gives [key]. */
  async featureGroupValue(applicationId: string, name: string, key: string): Promise<any> {
    const groups = (await this.get(`/application/${applicationId}/feature-groups`)).featureGroups ?? [];
    const group = await this.get(`/application/${applicationId}/feature-groups/${groups.find((g: any) => g.name === name).id}`);
    return group.features.find((f: any) => f.key === key).value;
  }

  /** A new feature group in [applicationId] for [environmentId], with no features and no strategy. */
  async createEmptyFeatureGroup(applicationId: string, environmentId: string, name: string): Promise<{ id: string; name: string }> {
    const group = await this.post(`/application/${applicationId}/feature-groups`,
      { name, description: `${name} description`, environmentId, features: [] });
    return { id: group.id, name: group.name };
  }

  /** The feature group [groupId], with its features (and the value each is given) and its strategy, if any. */
  async featureGroup(applicationId: string, groupId: string): Promise<{
    id: string; name: string; description?: string;
    features: Array<{ key: string; value?: any }>;
    strategies?: Array<{ name: string; attributes?: Array<{ fieldName: string; conditional: string; values: any[] }> }>;
  }> {
    return this.get(`/application/${applicationId}/feature-groups/${groupId}`);
  }

  /** The feature filters of [portfolioId], by name. */
  async featureFilterNames(portfolioId: string): Promise<string[]> {
    return ((await this.get(`/portfolio/${portfolioId}/feature-filter`)).filters ?? []).map((f: any) => f.name);
  }

  /**
   * With FEATUREHUB_TOKEN, deletes the portfolios this connection made, with everything in them, as that FeatureHub is
   * likely not only for tests. Otherwise they are kept, to look at after a run.
   */
  async dispose() {
    try {
      if (usingToken()) {
        // each on its own and all at once, so one that fails, or gets no response at all, leaves the rest to be deleted
        await Promise.all([...this.made].map(async path => {
          try {
            const response = await this.send('DELETE', path);
            if (response.ok() || response.status() === 404) { // a test may have deleted it itself
              this.made.delete(path);
            } else {
              console.warn(`could not delete ${path}: ${response.status()}`);
            }
          } catch (e) {
            console.warn(`could not delete ${path}: ${e}`);
          }
        }));
      }
    } finally {
      await this.api.dispose();
    }
  }
}
