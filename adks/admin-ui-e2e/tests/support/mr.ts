import { APIRequestContext, APIResponse, expect, request } from '@playwright/test';
import { isSaas, saas } from './saas';
import { proxy } from './proxy';

/**
 * Seeds data straight through the MR API, so a test starts from a known state and only drives the UI for what it is
 * testing. The superuser is the one adks/e2e-sdk uses, so both suites can share one FeatureHub: on a new install it is
 * created through /mr-api/initialize.
 */
export const superuser = {
  email: process.env.FEATUREHUB_ADMIN_EMAIL ?? 'irina@i.com',
  password: process.env.FEATUREHUB_ADMIN_PASSWORD ?? 'password123',
};

/** [url] ending in a slash, so the relative paths the calls use are added to any path it has. */
function withSlash(url: string): string {
  return url.endsWith('/') ? url : `${url}/`;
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

export class MrApi {
  /** Portfolios this connection made: on SaaS they are deleted again by [dispose], as an organisation has limits. */
  private readonly portfolioIds: string[] = [];

  private constructor(private readonly api: APIRequestContext, private readonly baseURL: string) {}

  static async connect(baseURL: string): Promise<MrApi> {
    if (isSaas()) {
      return MrApi.connectToSaas(process.env.FEATUREHUB_MR_URL ?? baseURL);
    }
    const anonymous = await request.newContext({ baseURL: withSlash(baseURL), proxy });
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
   * On SaaS there is no password sign-in: the MR API is called with the bearer token of someone already signed in
   * (see saas.ts), as the Authorization header. Each organisation has its own MR API, at the urlPrefix the customer
   * service gives for it, unless FEATUREHUB_MR_URL says where.
   */
  private static async connectToSaas(siteURL: string): Promise<MrApi> {
    const headers = { Authorization: `Bearer ${saas.token}`, Accept: 'application/json' };
    let mrURL = process.env.FEATUREHUB_MR_URL;
    if (!mrURL) {
      const site = await request.newContext({ baseURL: withSlash(siteURL), proxy, extraHTTPHeaders: headers });
      const response = await site.get('cs/organisation');
      expect(response.status(), `GET ${siteURL}/cs/organisation with FEATUREHUB_SAAS_TOKEN: ${response.status()}`
        + ` ${(await response.text()).slice(0, 200)}. A 401 means the token has expired: copy a fresh one from your browser.`)
        .toBe(200);
      const organisations: Array<{ id: string; name: string; urlPrefix: string }> = (await response.json()).organisations ?? [];
      await site.dispose();
      const wanted = saas.organisation;
      const organisation = wanted
        ? organisations.find(o => o.id === wanted || o.name === wanted)
        : organisations[0];
      expect(organisation, wanted
        ? `no organisation "${wanted}" among ${organisations.map(o => `"${o.name}" (${o.id})`).join(', ')}`
        : 'the person FEATUREHUB_SAAS_TOKEN belongs to is in no organisation').toBeDefined();
      if (!wanted && organisations.length > 1) {
        console.warn(`testing in organisation "${organisation!.name}": set FEATUREHUB_SAAS_ORGANISATION to choose another`);
      }
      mrURL = organisation!.urlPrefix;
    }

    const api = await request.newContext({ baseURL: withSlash(mrURL), proxy, extraHTTPHeaders: headers });
    const response = await api.get('mr-api/person/self');
    const body = await response.text();
    expect(response.status(), `GET ${mrURL}/mr-api/person/self: ${response.status()} ${body.slice(0, 200)}`).toBe(200);
    expect(body.trimStart().startsWith('{'),
      `${mrURL}/mr-api/person/self gave a web page, not the MR API: set FEATUREHUB_MR_URL to where the MR API is`).toBeTruthy();
    return new MrApi(api, mrURL);
  }

  /**
   * The MR API as [person], who must already be registered: for checking that the server itself refuses what the
   * Admin UI does not offer them. Use [send] to see the status of a call they should not be allowed to make.
   */
  static async connectAs(baseURL: string, person: { email: string; password: string }): Promise<MrApi> {
    const anonymous = await request.newContext({ baseURL: withSlash(baseURL), proxy });
    const response = await anonymous.post('mr-api/login', { data: { email: person.email, password: person.password } });
    expect(response.status(), `cannot log in as ${person.email}: ${await response.text()}`).toBe(200);
    const { accessToken } = await response.json();
    await anonymous.dispose();
    return MrApi.withToken(baseURL, accessToken);
  }

  private static async withToken(baseURL: string, accessToken: string): Promise<MrApi> {
    return new MrApi(await request.newContext({
      baseURL: withSlash(baseURL), proxy, extraHTTPHeaders: { Authorization: `Bearer ${accessToken}` },
    }), baseURL);
  }

  /** Makes any call to the MR API ([path] is after /mr-api) and gives back the response, whatever its status. */
  async send(method: 'GET' | 'POST' | 'PUT' | 'DELETE', path: string, data?: object): Promise<APIResponse> {
    return this.api.fetch(`mr-api${path}`, { method, data });
  }

  private async post(path: string, data: object): Promise<any> {
    const response = await this.api.post(`mr-api${path}`, { data });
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
   */
  async seedApplicationWithServiceAccount(): Promise<Seeded> {
    const suffix = uniqueSuffix();
    const portfolio = await this.post('/portfolio', { name: `Kwong Pastry ${suffix}`, description: 'kwong pastry' });
    this.portfolioIds.push(portfolio.id);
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

  /** A new environment in [applicationId], after the ones it has. */
  async createEnvironment(applicationId: string, name: string): Promise<{ id: string; name: string }> {
    const environment = await this.post(`/application/${applicationId}/environment`, { name, description: name });
    return { id: environment.id, name: environment.name };
  }

  /** The environments of [applicationId], in the order the Admin UI shows them. */
  async environments(applicationId: string): Promise<Array<{ id: string; name: string }>> {
    return this.get(`/application/${applicationId}/environment`);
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
   * Changes a feature's value in an environment as the superuser: [changes] go over what it has now, e.g.
   * { locked: false } to unlock it so others can change it. A value that has never been set starts empty and unlocked.
   */
  async setFeatureValue(environmentId: string, key: string, changes: object) {
    const existing = await this.send('GET', `/features/${environmentId}/feature/${key}`);
    const current = existing.status() === 404 ? { locked: false } : await existing.json();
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
    environments?: Record<string, Array<'READ' | 'LOCK' | 'UNLOCK' | 'CHANGE_VALUE'>>,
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
   * start of their email address.
   */
  async createPerson(name: string, groupIds: string[]): Promise<Person> {
    expect(isSaas(), 'SaaS has no password sign-in, so people cannot be registered: skip this test with skipOnSaas()')
      .toBeFalsy();
    const email = `${name.toLowerCase().replace(/[^a-z0-9]+/g, '.')}@kwongpastry.example`;
    const password = `Juad-${uniqueSuffix()}`;
    const registration = await this.post('/person', { email, name, personType: 'PERSON', groupIds });
    const anonymous = await request.newContext({ baseURL: withSlash(this.baseURL), proxy });
    const response = await anonymous.post('mr-api/authentication', {
      data: { name, email, password, confirmPassword: password, registrationToken: registration.token },
    });
    expect(response.ok(), `register ${email}: ${response.status()} ${await response.text()}`).toBeTruthy();
    await anonymous.dispose();
    return { id: registration.personId, name, email, password };
  }

  /** The service accounts of [portfolioId]. */
  async serviceAccounts(portfolioId: string): Promise<Array<{ id: string; name: string; description?: string }>> {
    return this.get(`/portfolio/${portfolioId}/service-account`);
  }

  /** Gives [serviceAccountId] exactly [permissions] in [environmentId]. */
  async setServiceAccountPermissions(portfolioId: string, serviceAccountId: string, environmentId: string,
                                     permissions: Array<'READ' | 'LOCK' | 'UNLOCK' | 'CHANGE_VALUE'>) {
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

  /** A new feature group in [applicationId] for [environmentId], with no features and no strategy. */
  async createFeatureGroup(applicationId: string, environmentId: string, name: string): Promise<{ id: string; name: string }> {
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
   * On SaaS (or with FEATUREHUB_CLEAN_UP=true) deletes the portfolios this connection made, with everything in them:
   * a SaaS organisation can only have so many features. Elsewhere they are kept, to look at after a run.
   */
  async dispose() {
    if (isSaas() || process.env.FEATUREHUB_CLEAN_UP === 'true') {
      for (const id of this.portfolioIds.splice(0)) {
        const response = await this.send('DELETE', `/portfolio/${id}`);
        if (!response.ok()) console.warn(`could not delete portfolio ${id}: ${response.status()}`);
      }
    }
    await this.api.dispose();
  }
}
