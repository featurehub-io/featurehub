import { createHash, randomBytes } from 'crypto';
import { createServer, Server } from 'http';
import { AddressInfo } from 'net';
import { APIRequestContext, expect, request } from '@playwright/test';
import { address, server } from './settings';
import { Ui } from './ui';
import { Person } from './world';

/**
 * Stands in for an AI assistant: it connects as a real one does, with OAuth in the person's browser, and calls the same
 * tools. There is no model behind it: a scenario says what it does.
 */
export class Assistant {
  private readonly verifier = randomBytes(48).toString('base64url');
  private listener?: Server;
  private api?: APIRequestContext;
  private clientId = '';
  private callback = '';
  private code?: string;
  private token = '';

  constructor(readonly name: string) {}

  /** Where it sends the person's browser, for them to sign in and allow it. */
  async start(): Promise<string> {
    // it hears that it was allowed when the browser comes back to it, on this computer
    this.listener = createServer((req, res) => {
      const url = new URL(req.url!, 'http://127.0.0.1');
      if (url.pathname === '/callback') this.code = url.searchParams.get('code') ?? undefined;
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      res.end(`<!DOCTYPE html><title>${this.name}</title><body style="font-family: system-ui, sans-serif; text-align: center; margin-top: 25vh">
        <h1>${this.name} is connected</h1><p>You can close this window.</p>`);
    });
    await new Promise<void>((resolve) => this.listener!.listen(0, '127.0.0.1', resolve));
    this.callback = `http://127.0.0.1:${(this.listener.address() as AddressInfo).port}/callback`;

    // it calls the server by the address the browser uses
    this.api = await request.newContext({ baseURL: server, extraHTTPHeaders: { 'X-Forwarded-Host': new URL(address).host } });
    const registered = await this.api.post('/mcp/oauth/register', {
      data: { client_name: this.name, redirect_uris: ['http://127.0.0.1/callback'], token_endpoint_auth_method: 'none' },
    });
    expect(registered.status(), await registered.text()).toBe(201);
    this.clientId = (await registered.json()).client_id;
    return `${address}/mcp/oauth/authorize?${new URLSearchParams({
      response_type: 'code', client_id: this.clientId, redirect_uri: this.callback, code_challenge_method: 'S256',
      code_challenge: createHash('sha256').update(this.verifier).digest('base64url'),
      scope: 'mcp:read mcp:full', state: 'demo', resource: `${address}/mcp`,
    })}`;
  }

  /** Once the person has allowed it. */
  async connect() {
    await expect.poll(() => this.code, 'the browser came back with a code').toBeTruthy();
    const response = await this.api!.post('/mcp/oauth/token', {
      form: { grant_type: 'authorization_code', code: this.code!, redirect_uri: this.callback, client_id: this.clientId,
        code_verifier: this.verifier, resource: `${address}/mcp` },
    });
    expect(response.status(), await response.text()).toBe(200);
    this.token = (await response.json()).access_token;
  }

  /** Has [person] connect it, for a scenario that starts when it already is. */
  async connectAs(ui: Ui, person: Person) {
    await ui.page.goto(await this.start());
    await ui.type(ui.page.getByLabel('Email'), person.email);
    await ui.type(ui.page.getByLabel('Password'), person.password);
    await ui.click(ui.button('Sign in'));
    await ui.click(ui.button('Allow'));
    await this.connect();
  }

  /** Uses one of FeatureHub's tools, and gives what it answered. */
  async use(tool: string, args: Record<string, unknown>): Promise<any> {
    const response = await this.api!.post('/mcp', {
      headers: { Authorization: `Bearer ${this.token}`, Accept: 'application/json, text/event-stream', 'MCP-Protocol-Version': '2025-11-25' },
      data: { jsonrpc: '2.0', id: 1, method: 'tools/call', params: { name: tool, arguments: args } },
    });
    const { result, error } = await response.json();
    expect(error ?? (result.isError ? result.content : undefined), tool).toBeUndefined();
    return result.structuredContent ?? JSON.parse(result.content[0].text);
  }

  async stop() {
    this.listener?.close();
    await this.api?.dispose();
  }
}
