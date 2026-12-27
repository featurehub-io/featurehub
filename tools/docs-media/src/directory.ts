import { APIRequestContext, expect, request } from '@playwright/test';
import { server } from './settings';

/** Stands in for an identity provider, such as Entra ID or Okta: it tells FeatureHub about people and groups with SCIM. */
export class Directory {
  private constructor(private readonly api: APIRequestContext) {}

  static async connect(token: string): Promise<Directory> {
    return new Directory(await request.newContext({
      baseURL: server, extraHTTPHeaders: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/scim+json' },
    }));
  }

  /** A person, whose id it gives. */
  person(name: string, email: string): Promise<string> {
    return this.create('Users', { userName: email, displayName: name });
  }

  group(name: string, members: string[]): Promise<string> {
    return this.create('Groups', { displayName: name, members: members.map((value) => ({ value })) });
  }

  private async create(what: string, data: object): Promise<string> {
    const response = await this.api.post(`/scim/v2/${what}`, { data });
    expect(response.status(), await response.text()).toBe(201);
    return (await response.json()).id;
  }

  async dispose() {
    await this.api.dispose();
  }
}
