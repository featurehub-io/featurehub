import { APIRequestContext, expect, Page, request } from '@playwright/test';

/**
 * The made-up company every scenario takes place in. All of this is shown to the public: keep names businesslike, keep
 * several languages in them, and use only example.com addresses. The passwords are for a server that is thrown away.
 */
export const company = 'Meridian Voyages';
export const password = 'Voyage-Demo-2027';

export interface Person {
  name: string;
  email: string;
  password: string;
}

const person = (name: string, email: string): Person => ({ name, email: `${email}@example.com`, password });

export const people = {
  administrator: person('Amelia Hartley', 'amelia.hartley'),
  product: person('Mateo Fernández García', 'mateo.fernandez'),
  developer: person('Katharina Müller', 'katharina.mueller'),
  tester: person('佐藤 美咲', 'misaki.sato'),
  marketing: person('陈伟', 'wei.chen'),
  support: person('สมชาย ใจดี', 'somchai.jaidee'),
  // each of these is in one scenario only, which adds, resets or limits them
  newcomer: person('Chloé Lefèvre', 'chloe.lefevre'),
  returning: person('Henrik Lindqvist', 'henrik.lindqvist'),
  teamLead: person('Priya Raman', 'priya.raman'),
};

/** The portfolio FeatureHub is set up with, which the features are shown in. */
export const firstPortfolio = 'Customer Experience';

/** The other portfolios of the company, and what is in them. */
export const portfolios = {
  bookings: { name: 'Buchungsplattform', description: 'Suche, Preise und Buchungen für alle Märkte' },
  operations: { name: 'Operaciones', description: 'Aeropuertos, traslados y atención en destino' },
  finance: { name: 'Finance', description: 'Payments, invoices and refunds' },
  loyalty: { name: 'Fidélité et offres', description: 'Programme de fidélité et promotions' },
  japan: { name: '日本市場', description: '日本のお客様向けのサービス' },
  thailand: { name: 'ตลาดประเทศไทย', description: 'บริการสำหรับลูกค้าในประเทศไทย' },
};

export type Role = 'READ' | 'LOCK' | 'UNLOCK' | 'CHANGE_VALUE';

export type ValueType = 'BOOLEAN' | 'STRING' | 'NUMBER' | 'JSON';

/** A rule of a strategy, as the API has it. All the rules of a strategy have to match. */
export interface Rule {
  fieldName: string;
  conditional: string;
  type: string;
  values: (string | number | boolean)[];
}

/** Who gets another value of a feature. */
export interface NewStrategy {
  name: string;
  /** What they get. A shared strategy gets its value where it is used. */
  value?: boolean | string | number;
  /** Of everyone, or of those who match the rules. */
  percentage?: number;
  rules?: Rule[];
}

export const country = (...values: string[]): Rule => ({ fieldName: 'country', conditional: 'EQUALS', type: 'STRING', values });
export const custom = (fieldName: string, ...values: string[]): Rule => ({ fieldName, conditional: 'EQUALS', type: 'STRING', values });

const strategyBody = ({ name, value, percentage, rules = [] }: NewStrategy) => ({
  name, value, attributes: rules,
  ...(percentage === undefined ? {} : { percentage: percentage * 10_000 }), // it has four decimal places
});

export interface NewFeature {
  key: string;
  name: string;
  valueType?: ValueType;
  description?: string;
  link?: string;
  /** Its value in some environments, by their name. It is unlocked in them. */
  values?: Record<string, boolean | string | number>;
  /** Strategies set on this feature alone, in the environments that are named. */
  strategies?: Record<string, NewStrategy[]>;
  /** The feature filters it has, by their ids. */
  filters?: string[];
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

  /** [who] has to exist, unless it is the administrator. */
  constructor(private readonly baseURL: string, private readonly who = people.administrator) {}

  /** The same FeatureHub, as somebody else: dispose of it when done. */
  as(person: Person): World {
    return new World(this.baseURL, person);
  }

  /** Calls the API as whoever is signed in on [page], for a FeatureHub where nobody has a password. */
  async useSessionOf(page: Page) {
    const token = (await page.context().cookies()).find((c) => c.name === 'bearer-token')?.value;
    expect(token, 'somebody is signed in').toBeTruthy();
    this.connection = request.newContext({ baseURL: this.baseURL, extraHTTPHeaders: { Authorization: `Bearer ${token}` } });
  }

  /** Whether somebody has set this FeatureHub up. */
  async isSetUp(): Promise<boolean> {
    const anonymous = await request.newContext({ baseURL: this.baseURL });
    const status = (await anonymous.get('/mr-api/initialize')).status();
    await anonymous.dispose();
    expect([200, 404], 'whether FeatureHub is set up').toContain(status);
    return status === 200;
  }

  /** Signs in, first setting FeatureHub up if it is empty: getting-started/01 does the same. */
  private async connect(): Promise<APIRequestContext> {
    const setUp = await this.isSetUp();
    const anonymous = await request.newContext({ baseURL: this.baseURL });
    const { name, email } = this.who;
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
    const { key, name, valueType = 'BOOLEAN', description, link, values = {}, strategies = {}, filters } = feature;
    await this.call('POST', `/application/${application.id}/features`, { key, name, valueType, description, link, featureFilter: filters });
    for (const [environment, value] of Object.entries(values)) {
      await this.setValue(application, key, valueType, environment, value);
    }
    for (const [environment, list] of Object.entries(strategies)) {
      const path = `/features/${application.environments[environment]}/feature/${key}`;
      await this.call('PUT', path, { ...(await this.call('GET', path)), key, rolloutStrategies: list.map(strategyBody) });
    }
  }

  /** A strategy the features of an application can share. */
  async applicationStrategy(application: Application, strategy: NewStrategy) {
    await this.call('POST', `/application/${application.id}/strategy`, strategyBody(strategy));
  }

  /** Has a feature use a strategy of its application, by its name, with a value of its own. */
  async useApplicationStrategy(application: Application, key: string, environment: string, strategy: string, value: boolean | string | number) {
    const found = (await this.call('GET', `/application/${application.id}/strategy`)).items.find((s: any) => s.strategy.name === strategy);
    const path = `/features/${application.environments[environment]}/feature/${key}`;
    await this.call('PUT', path, { ...(await this.call('GET', path)), key, rolloutStrategyInstances: [{ strategyId: found.strategy.id, value }] });
  }

  /** A strategy all the applications of a portfolio can share. */
  async portfolioStrategy(portfolio: { id: string }, strategy: NewStrategy) {
    await this.call('POST', `/portfolio/${portfolio.id}/strategy`, strategyBody(strategy));
  }

  /** A feature group in an environment, with the value it gives each of its features, by their key. */
  async featureGroup(application: Application, environment: string, name: string, description: string,
    values: Record<string, boolean | string | number>, strategy?: NewStrategy) {
    const features = await Promise.all(Object.entries(values).map(async ([key, value]) =>
      ({ id: (await this.call('GET', `/application/${application.id}/features/${key}`)).id, value })));
    await this.call('POST', `/application/${application.id}/feature-groups`, {
      name, description, environmentId: application.environments[environment], features,
      strategies: strategy ? [strategyBody(strategy)] : [],
    });
  }

  /**
   * A scheduled rollout of an inline strategy's percentage, from [first] at a point every hour, already enabled. The
   * points are not waited for: [nextPoint] applies them.
   */
  async rollout(application: Application, environment: string, key: string, name: string, percentages: number[], first: Date) {
    const id = application.environments[environment];
    const value = await this.call('GET', `/features/${id}/feature/${key}`);
    const { id: strategyRef } = value.rolloutStrategies[0];
    const steps = percentages.map((p, i) => ({
      at: new Date(first.getTime() + i * 3_600_000).toISOString(), percentage: { set: p * 10_000 },
    }));
    const { id: rollout, version } = await this.call('POST', `/environment/${id}/scheduled-rollouts`,
      { name, featureValues: [{ featureValueId: value.id, targets: [{ type: 'FV_INLINE', strategyRef, steps }] }] });
    await this.call('POST', `/scheduled-rollout/${rollout}/enable`, { version });
    return rollout as string;
  }

  /** Applies a scheduled rollout's next point now, which only a server started by bin/run.sh allows. */
  async nextPoint(rollout: string) {
    await this.call('POST', `/test/scheduled-rollout/${rollout}/tick-now`);
  }

  /** A feature filter, whose id it gives. */
  async featureFilter(portfolio: { id: string }, name: string, description: string): Promise<string> {
    return (await this.call('POST', `/portfolio/${portfolio.id}/feature-filter`, { name, description })).id;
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

  /** Locks a feature's value, so that nothing changes it. */
  async lock(application: Application, key: string, environment: string) {
    const path = `/features/${application.environments[environment]}/feature/${key}`;
    await this.call('PUT', path, { ...(await this.call('GET', path)), key, locked: true });
  }

  /** Sets how an environment sends webhooks or Slack messages, as the Integrations page does. */
  async integration(application: Application, environment: string, values: Record<string, string>) {
    const id = application.environments[environment];
    const { version, webhookEnvironmentInfo = {} } = await this.call('GET', `/environment/${id}?includeDetails=true`);
    await this.call('PUT', `/application/${application.id}/environment`,
      { id, version, webhookEnvironmentInfo: { ...webhookEnvironmentInfo, ...values } });
  }

  /** A service account for the SDKs, whose id it gives. */
  async serviceAccount(portfolio: { id: string }, name: string, description: string, filters: string[] = []): Promise<string> {
    await this.call('POST', `/portfolio/${portfolio.id}/service-account`, { name, description, featureFilters: filters });
    return (await this.call('GET', `/portfolio/${portfolio.id}/service-account`)).find((a: any) => a.name === name).id;
  }

  /** Lets a service account do [permissions] in some environments of an application, by their name. */
  async serviceAccountPermissions(portfolio: { id: string }, id: string, application: Application, permissions: Record<string, Role[]>) {
    const account = await this.call('GET', `/service-account/${id}?includePermissions=true`);
    await this.call('PUT', `/portfolio/${portfolio.id}/service-account`, {
      ...account, permissions: Object.entries(permissions).map(([name, roles]) =>
        ({ environmentId: application.environments[name], permissions: roles })),
    });
  }

  /** A group of people in a portfolio, whose id it gives. */
  async group(portfolio: { id: string }, name: string): Promise<string> {
    const found = (await this.call('GET', `/portfolio/${portfolio.id}/group`)).find((g: any) => g.name === name);
    return (found ?? await this.call('POST', `/portfolio/${portfolio.id}/group`, { name })).id;
  }

  /** The group of a portfolio's administrators. */
  async administrators(portfolio: { id: string }): Promise<string> {
    return (await this.call('GET', `/portfolio/${portfolio.id}/group`)).find((g: any) => g.admin).id;
  }

  /** Somebody who can sign in, in some groups, by their ids. Scenarios share people: a second one adds the groups. */
  async person({ name, email, password }: Person, groupIds: string[] = []) {
    const known = (await this.call('GET', `/person?filter=${encodeURIComponent(email)}`)).people.find((p: any) => p.email === email);
    if (known) {
      for (const group of groupIds) {
        const { members = [] } = await this.call('GET', `/group/${group}?includeMembers=true`);
        if (!members.some((m: any) => m.email === email)) await this.call('POST', `/group/${group}/person/${known.id.id}`);
      }
      return;
    }
    const { token } = await this.call('POST', '/person', { name, email, personType: 'PERSON', groupIds });
    const anonymous = await request.newContext({ baseURL: this.baseURL });
    const response = await anonymous.post('/mr-api/authentication', {
      data: { name, email, password, confirmPassword: password, registrationToken: token },
    });
    expect(response.ok(), `register ${email}: ${response.status()} ${await response.text()}`).toBeTruthy();
    await anonymous.dispose();
  }

  /** Changes settings of the whole system, such as those in System Config. */
  async settings(values: Record<string, unknown>) {
    const filters = [...new Set(Object.keys(values).map((key) => `filters=${key.split('.')[0]}.`))].join('&');
    const saved = new Map<string, number>((await this.call('GET', `/system-api?${filters}`)).configs.map((c: any) => [c.key, c.version]));
    await this.call('POST', '/system-api', {
      configs: Object.entries(values).map(([key, value]) => ({ key, value, version: saved.get(key) ?? -1 })),
    });
  }

  /** Lets a group do things in an application, and in some of its environments, by their name. */
  async groupPermissions(portfolio: { id: string }, id: string, application: Application, roles: string[], environments: Record<string, Role[]>) {
    const { version } = await this.call('GET', `/group/${id}`);
    await this.call('PUT', `/portfolio/${portfolio.id}/v2/group?updateEnvironmentGroupRoles=true&updateApplicationGroupRoles=true`, {
      id, version, portfolioRoles: [],
      applicationRoles: [{ applicationId: application.id, groupId: id, roles }],
      environmentRoles: Object.entries(environments).map(([name, roles]) =>
        ({ environmentId: application.environments[name], groupId: id, roles })),
    });
  }

  /** An access token somebody made for themselves. */
  async accessToken({ email, password }: Person, name: string, scopes: string[], days: number) {
    const anonymous = await request.newContext({ baseURL: this.baseURL });
    const { accessToken } = await (await anonymous.post('/mr-api/login', { data: { email, password } })).json();
    const response = await anonymous.post('/mr-api/person/self/access-tokens', {
      headers: { Authorization: `Bearer ${accessToken}` },
      data: { name, scopes, expiresAt: new Date(Date.now() + days * 86_400_000).toISOString() },
    });
    expect(response.ok(), `${name}: ${response.status()} ${await response.text()}`).toBeTruthy();
    await anonymous.dispose();
  }

  async dispose() {
    await (await this.connection)?.dispose();
  }
}
