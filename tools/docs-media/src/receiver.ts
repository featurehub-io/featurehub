import * as http from 'http';
import { request } from '@playwright/test';
import { receiverPort, server } from './settings';

/** Where scenarios have FeatureHub send webhooks. */
export const hooks = 'http://hooks.example.com';
const slack = 'http://slack.example.com/api/chat.postMessage';

export interface Received {
  url: string;
  headers: http.IncomingHttpHeaders;
  body: any;
}

/**
 * Stands in for the systems FeatureHub sends messages to: a company's own, which gets webhooks, and Slack. bin/run.sh has
 * the party server send everything that isn't https through this port, as a proxy, so they can have example.com addresses.
 */
export class Receiver {
  readonly received: Received[] = [];
  /** What webhooks have to have in this header, if they are to be accepted. */
  private wanted?: { header: string; value: string };

  private constructor(private readonly listener: http.Server) {}

  static async start(): Promise<Receiver> {
    const listener = http.createServer();
    const receiver = new Receiver(listener);
    listener.on('request', (incoming, response) => receiver.answer(incoming, response));
    await new Promise<void>((resolve, reject) => listener.once('error', reject).listen(receiverPort, '127.0.0.1', resolve));
    return receiver;
  }

  /** Refuses webhooks from now on, unless [header] has [value]. */
  require(header: string, value: string) {
    this.wanted = { header: header.toLowerCase(), value };
  }

  /** Has FeatureHub send its Slack messages here, which only a server started by bin/run.sh allows. */
  async beSlack() {
    const api = await request.newContext({ baseURL: server });
    const response = await api.post('/mr-api/testing/slack-testing', { data: { 'slack-url': slack } });
    if (!response.ok()) throw new Error(`Slack can't be stood in for: ${response.status()}`);
    await api.dispose();
  }

  private answer(incoming: http.IncomingMessage, response: http.ServerResponse) {
    const parts: Buffer[] = [];
    incoming.on('data', (part) => parts.push(part));
    incoming.on('end', () => {
      const text = Buffer.concat(parts).toString();
      const url = incoming.url ?? '';
      const { wanted } = this;
      const refused = url.startsWith(hooks) && wanted && incoming.headers[wanted.header] !== wanted.value;
      if (!refused) this.received.push({ url, headers: incoming.headers, body: text ? JSON.parse(text) : undefined });
      response.writeHead(refused ? 401 : 200, { 'Content-Type': 'application/json' });
      response.end(JSON.stringify(refused ? { error: 'unauthorized' } : { ok: true }));
    });
  }

  async stop() {
    this.listener.closeAllConnections();
    await new Promise((resolve) => this.listener.close(resolve));
  }
}
