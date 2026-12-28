import { execFile } from 'child_process';
import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import { promisify } from 'util';
import { expect } from '@playwright/test';
import { address, directoryAddress, directoryPort, image, keycloakImage, server, signOnPort } from './settings';
import { company, people } from './world';

const run = promisify(execFile);
const docker = async (...args: string[]) => (await run('docker', args)).stdout.trim();

const realm = 'meridian';
const client = { id: 'featurehub', secret: 'docs-media-only' };

/** The company's accounts, which are the people of the scenarios, as Keycloak imports them. */
const accounts = () => ({
  realm, displayName: company, enabled: true, sslRequired: 'none',
  clients: [{
    clientId: client.id, secret: client.secret, name: 'FeatureHub', enabled: true, protocol: 'openid-connect',
    publicClient: false, standardFlowEnabled: true, redirectUris: [`${address}/oauth/auth`],
  }],
  users: Object.values(people).map(({ name, email, password }) => {
    const [firstName, ...others] = name.split(' ');
    return {
      username: email, email, emailVerified: true, enabled: true, firstName, lastName: others.join(' '),
      credentials: [{ type: 'password', value: password, temporary: false }],
    };
  }),
});

/**
 * A company's own accounts, in a real Keycloak, and an empty party server of its own that people sign in to with them.
 * How people sign in is decided when FeatureHub starts, so a scenario about it can't use the one all others share.
 */
export class SignOn {
  readonly server = `http://localhost:${signOnPort}`;
  private readonly folder = fs.mkdtempSync(path.join(os.tmpdir(), 'docs-media-'));
  private readonly name = `docs-media-sign-on-${new URL(server).port}`;
  // bin/run.sh removes everything with its label, if this doesn't get to
  private readonly label = `docs-media-run=${process.env.DOCS_MEDIA_RUN ?? 'by-hand'}`;
  private readonly started: string[] = [];
  private network = '';
  private featurehub = '';

  private constructor() {}

  /** [settings] are FeatureHub's, besides those that connect it to Keycloak. */
  static async start(settings: Record<string, string>): Promise<SignOn> {
    const signOn = new SignOn();
    try {
      await signOn.run(settings);
    } catch (e) {
      await signOn.stop();
      throw e;
    }
    return signOn;
  }

  private async run(settings: Record<string, string>) {
    const file = path.join(this.folder, 'realm.json');
    fs.writeFileSync(file, JSON.stringify(accounts()));
    fs.chmodSync(this.folder, 0o755);
    this.network = await docker('network', 'create', '--label', this.label, this.name);
    await docker('volume', 'create', '--label', this.label, this.name);

    await this.container('--name', `${this.name}-keycloak`, '--network-alias', new URL(directoryAddress).hostname,
      '-p', `127.0.0.1:${directoryPort}:80`, '-v', `${file}:/opt/keycloak/data/import/realm.json:ro`,
      '-e', `KC_HOSTNAME=${directoryAddress}`, keycloakImage, 'start-dev', '--http-port=80', '--import-realm');
    // FeatureHub asks it where to sign in as it starts
    await answers(`http://127.0.0.1:${directoryPort}/realms/${realm}`, [200]);

    await this.open(settings);
  }

  /** Starts FeatureHub again with other settings, keeping everything that is in it. */
  async restart(settings: Record<string, string>) {
    // stopped, not killed, so that it closes its database
    await docker('stop', this.featurehub);
    await docker('rm', this.featurehub);
    this.started.splice(this.started.indexOf(this.featurehub), 1);
    await this.open(settings);
  }

  private async open(settings: Record<string, string>) {
    const all: Record<string, string> = {
      'oauth2.providers': 'oauth2-keycloak',
      'oauth2.redirectUrl': `${address}/oauth/auth`,
      'oauth2.adminUiUrlSuccess': `${address}/?accessibility=on`,
      'oauth2.adminUiUrlFailure': `${address}/oauth2-failure?accessibility=on`,
      'oauth2.providers.keycloak.url': directoryAddress,
      'oauth2.providers.keycloak.realm': realm,
      'oauth2.providers.keycloak.id': client.id,
      'oauth2.providers.keycloak.secret': client.secret,
      ...settings,
    };
    this.featurehub = await this.container('--name', `${this.name}-featurehub`, '-p', `127.0.0.1:${signOnPort}:8085`,
      '-v', `${this.name}:/db`,
      ...Object.entries(all).flatMap(([key, value]) => ['-e', `${key}=${value}`]), image);
    await answers(`${this.server}/mr-api/initialize`, [200, 404]);
  }

  private async container(...args: string[]): Promise<string> {
    const id = await docker('run', '-d', '--label', this.label, '--network', this.network, ...args);
    this.started.push(id);
    return id;
  }

  async stop() {
    if (this.started.length > 0) await docker('rm', '-fv', ...this.started);
    if (this.network) {
      await docker('network', 'rm', this.network);
      await docker('volume', 'rm', '-f', this.name);
    }
    fs.rmSync(this.folder, { recursive: true, force: true });
  }
}

async function answers(url: string, statuses: number[]) {
  await expect.poll(() => fetch(url).then((r) => statuses.includes(r.status), () => false),
    { message: `${url} answers`, timeout: 90_000, intervals: [500] }).toBe(true);
}
