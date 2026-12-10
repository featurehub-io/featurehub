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

export class MrApi {
  private constructor(private readonly api: APIRequestContext) {}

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
    }));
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

  async dispose() {
    await this.api.dispose();
  }
}
