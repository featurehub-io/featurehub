import { APIRequestContext, expect, request } from '@playwright/test';

/**
 * Seeds data straight through the MR API, so a test starts from a known state and only drives the UI for what it is
 * testing. The superuser is the one adks/e2e-sdk uses, so both suites can share one FeatureHub: on a new install it is
 * created through /mr-api/initialize.
 */
export const superuser = {
  email: process.env.FEATUREHUB_ADMIN_EMAIL ?? 'irina@i.com',
  password: process.env.FEATUREHUB_ADMIN_PASSWORD ?? 'password123',
};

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
  private constructor(private readonly api: APIRequestContext, private readonly baseURL: string) {}

  static async connect(baseURL: string): Promise<MrApi> {
    const anonymous = await request.newContext({ baseURL });
    let response = await anonymous.post('/mr-api/login', { data: superuser });
    if (response.status() !== 200) {
      response = await anonymous.post('/mr-api/initialize', {
        data: { ...superuser, emailAddress: superuser.email, name: 'Superuser',
          portfolio: 'First Portfolio', organizationName: 'SampleOrg' },
      });
    }
    expect(response.status(), `cannot log in or set up ${superuser.email}: ${await response.text()}`).toBe(200);
    const { accessToken } = await response.json();
    await anonymous.dispose();
    return new MrApi(await request.newContext({
      baseURL, extraHTTPHeaders: { Authorization: `Bearer ${accessToken}` },
    }), baseURL);
  }

  private async post(path: string, data: object): Promise<any> {
    const response = await this.api.post(`/mr-api${path}`, { data });
    expect(response.ok(), `POST ${path}: ${response.status()} ${await response.text()}`).toBeTruthy();
    return response.json();
  }

  private async get(path: string): Promise<any> {
    const response = await this.api.get(`/mr-api${path}`);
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

  /** Sets a feature's value in an environment as the superuser: here, to unlock it so others can change it. */
  async unlockFeatureValue(environmentId: string, key: string) {
    const current = await this.featureValue(environmentId, key);
    const response = await this.api.put(`/mr-api/features/${environmentId}/feature/${key}`,
      { data: { ...current, key, locked: false } });
    expect(response.ok(), `PUT feature value ${key}: ${response.status()} ${await response.text()}`).toBeTruthy();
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
      `/mr-api/portfolio/${portfolioId}/v2/group?updateEnvironmentGroupRoles=true&updateApplicationGroupRoles=true`, {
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
    const email = `${name.toLowerCase().replace(/[^a-z0-9]+/g, '.')}@kwongpastry.example`;
    const password = `Juad-${uniqueSuffix()}`;
    const registration = await this.post('/person', { email, name, personType: 'PERSON', groupIds });
    const anonymous = await request.newContext({ baseURL: this.baseURL });
    const response = await anonymous.post('/mr-api/authentication', {
      data: { name, email, password, confirmPassword: password, registrationToken: registration.token },
    });
    expect(response.ok(), `register ${email}: ${response.status()} ${await response.text()}`).toBeTruthy();
    await anonymous.dispose();
    return { id: registration.personId, name, email, password };
  }

  async dispose() {
    await this.api.dispose();
  }
}
