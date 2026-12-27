import { APIRequestContext, expect, request } from '@playwright/test';

/**
 * The made-up company every scenario takes place in. All of this is shown to the public: keep names businesslike, keep
 * several languages in them, and use only example.com addresses. The passwords are for a server that is thrown away.
 */
export const company = 'Meridian Voyages';
export const password = 'Voyage-Demo-2027';

const person = (name: string, email: string) => ({ name, email: `${email}@example.com`, password });

export const people = {
  administrator: person('Amelia Hartley', 'amelia.hartley'),
  product: person('Mateo Fernández García', 'mateo.fernandez'),
  developer: person('Katharina Müller', 'katharina.mueller'),
  tester: person('佐藤 美咲', 'misaki.sato'),
  marketing: person('陈伟', 'wei.chen'),
  support: person('สมชาย ใจดี', 'somchai.jaidee'),
};

/** The portfolio FeatureHub is set up with, which the features are shown in. */
export const firstPortfolio = 'Customer Experience';

/** The other portfolios of the company, and what is in them. */
export const portfolios = {
  bookings: { name: 'Buchungsplattform', description: 'Suche, Preise und Buchungen für alle Märkte' },
  operations: { name: 'Operaciones', description: 'Aeropuertos, traslados y atención en destino' },
  finance: { name: 'Finance', description: 'Payments, invoices and refunds' },
  japan: { name: '日本市場', description: '日本のお客様向けのサービス' },
  thailand: { name: 'ตลาดประเทศไทย', description: 'บริการสำหรับลูกค้าในประเทศไทย' },
};

export type ValueType = 'BOOLEAN' | 'STRING' | 'NUMBER' | 'JSON';

export interface NewFeature {
  key: string;
  name: string;
  valueType?: ValueType;
  description?: string;
  link?: string;
  /** Its value in some environments, by their name. It is unlocked in them. */
  values?: Record<string, boolean | string | number>;
}

export interface NewApplication {
  portfolio?: string;
  environments?: string[];
  /** The policy of some environments, by their name: production has the policy production unless told otherwise. */
  policies?: Record<string, string>;
}

export interface Application {
  id: string;
  name: string;
  environments: Record<string, string>;
}

/** Makes what a scenario needs but does not show, straight through the API. */
export class World {
  private connection?: Promise<APIRequestContext>;

  constructor(private readonly baseURL: string) {}

  /** Whether somebody has set this FeatureHub up. */
  async isSetUp(): Promise<boolean> {
    const anonymous = await request.newContext({ baseURL: this.baseURL });
    const status = (await anonymous.get('/mr-api/initialize')).status();
    await anonymous.dispose();
    expect([200, 404], 'whether FeatureHub is set up').toContain(status);
    return status === 200;
  }

  /** Signs in as the administrator, first setting FeatureHub up if it is empty: getting-started/01 does the same. */
  private async connect(): Promise<APIRequestContext> {
    const setUp = await this.isSetUp();
    const anonymous = await request.newContext({ baseURL: this.baseURL });
    const { name, email } = people.administrator;
    const response = setUp
      ? await anonymous.post('/mr-api/login', { data: { email, password } })
      : await anonymous.post('/mr-api/initialize', {
        data: { name, emailAddress: email, password, organizationName: company, portfolio: firstPortfolio },
      });
    expect(response.status(), `sign in or set up: ${await response.text()}`).toBe(200);
    const { accessToken } = await response.json();
    await anonymous.dispose();
    return request.newContext({ baseURL: this.baseURL, extraHTTPHeaders: { Authorization: `Bearer ${accessToken}` } });
  }

  async call(method: 'GET' | 'POST' | 'PUT' | 'DELETE', path: string, data?: object): Promise<any> {
    const api = await (this.connection ??= this.connect());
    const response = await api.fetch(`/mr-api${path}`, { method, data });
    expect(response.ok(), `${method} ${path}: ${response.status()} ${await response.text()}`).toBeTruthy();
    const body = await response.text();
    return body === '' ? undefined : JSON.parse(body);
  }

  async portfolio(name: string, description = name): Promise<{ id: string; name: string }> {
    const found = (await this.call('GET', '/portfolio')).find((p: any) => p.name === name);
    return found ?? this.call('POST', '/portfolio', { name, description });
  }

  /**
   * A new application with the environments development, test and production, in that order, unless told otherwise.
   * Each scenario makes its own, so scenarios do not depend on each other.
   */
  async application(name: string, description: string, options: NewApplication = {}): Promise<Application> {
    const { id: portfolio } = await this.portfolio(options.portfolio ?? firstPortfolio);
    const names = options.environments ?? ['development', 'test', 'production'];
    const { id } = await this.call('POST', `/portfolio/${portfolio}/application`, { name, description });
    // it comes with production
    for (const environment of names.filter((e) => e !== 'production')) {
      await this.call('POST', `/application/${id}/environment`, { name: environment, description: environment });
    }
    const byName = new Map<string, any>((await this.call('GET', `/application/${id}/environment`)).map((e: any) => [e.name, e]));
    const order = names.map((e) => byName.get(e));
    await this.call('POST', `/application/${id}/environment-ordering`,
      order.map((e, i) => ({ ...e, priorEnvironmentId: i === 0 ? null : order[i - 1].id })));
    const policies = options.policies ? (await this.call('GET', `/portfolio/${portfolio}/environment-policy`)).policies : [];
    for (const [environment, policy] of Object.entries(options.policies ?? {})) {
      // ordering them made new versions of them
      const { id: environmentId, version } = (await this.call('GET', `/application/${id}/environment`)).find((e: any) => e.name === environment);
      const policyId = policies.find((p: any) => p.name === policy).id;
      await this.call('PUT', `/application/${id}/environment`, { id: environmentId, version, policyId });
    }
    return { id, name, environments: Object.fromEntries(order.map((e) => [e.name, e.id])) };
  }

  async feature(application: Application, feature: NewFeature) {
    const { key, name, valueType = 'BOOLEAN', description, link, values = {} } = feature;
    await this.call('POST', `/application/${application.id}/features`, { key, name, valueType, description, link });
    for (const [environment, value] of Object.entries(values)) {
      await this.setValue(application, key, valueType, environment, value);
    }
  }

  async setValue(application: Application, key: string, valueType: ValueType, environment: string, value: boolean | string | number) {
    const path = `/features/${application.environments[environment]}/feature/${key}`;
    const field = { BOOLEAN: 'valueBoolean', STRING: 'valueString', NUMBER: 'valueNumber', JSON: 'valueJson' }[valueType];
    // a locked value can only be unlocked, so that is a change of its own
    const locked = await this.call('GET', path);
    if (locked.locked) await this.call('PUT', path, { ...locked, key, locked: false });
    await this.call('PUT', path, { ...(await this.call('GET', path)), key, locked: false, value, [field]: value });
    expect((await this.call('GET', path))[field], `${key} in ${environment}`).toEqual(value);
  }

  async dispose() {
    await (await this.connection)?.dispose();
  }
}
