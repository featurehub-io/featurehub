import { expect, test } from '@playwright/test';
import { execFile } from 'child_process';
import * as http from 'http';
import { AddressInfo } from 'net';
import * as path from 'path';
import { MrApi } from './support/mr';
import { tokenSession } from './support/token';

/** Runs made with FEATUREHUB_TOKEN, which is a real person's token. These need no FeatureHub. */

const token = 'keep-silent-kwong-pastry';

/** Starts [server] on a free port and gives back its address. */
async function listen(server: http.Server): Promise<string> {
  await new Promise<void>(resolve => server.listen(0, '127.0.0.1', resolve));
  return `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
}

/** Runs these tests with the token against [url]: how the run exited, and everything a report of it would be given. */
async function run(url: string, output: string, ...args: string[]): Promise<{ code: unknown; output: string }> {
  return new Promise(resolve => execFile(process.execPath, [
    require.resolve('@playwright/test/cli'), 'test', ...args, '--retries=0',
    '--reporter=./tests/support/everything-reported.ts', `--output=${output}`,
  ], {
    cwd: path.join(__dirname, '..'),
    env: { ...process.env, FEATUREHUB_TOKEN: token, FEATUREHUB_ADMIN_URL: url, FEATUREHUB_MR_URL: url },
  }, (error, stdout, stderr) => resolve({ code: error ? error.code ?? error.signal : 0, output: stdout + stderr })));
}

/** Runs [test] in this process as if FEATUREHUB_TOKEN and FEATUREHUB_MR_URL were set, the MR API being [server]. */
async function withTokenOn(server: http.Server, under: string, test: () => Promise<void>) {
  const before = { ...tokenSession };
  Object.assign(tokenSession, { token, mrUrl: await listen(server) + under });
  try {
    await test();
  } finally {
    Object.assign(tokenSession, before);
    server.closeAllConnections();
    server.close();
  }
}

test('a request that gets no response does not put the token in the report', async ({}, testInfo) => {
  // a port that was free a moment ago, so nothing listens on it. Node won't even try some low ones, such as 1
  const server = http.createServer();
  const nowhere = await listen(server);
  await new Promise(resolve => server.close(resolve));

  const { output } = await run(nowhere, testInfo.outputPath('run'), 'tests/feature-groups.spec.ts', '--max-failures=1');

  // with the address: the words alone can be in the code that an error quotes
  expect(output, 'the run failed for having no server').toMatch(/POST \S*mr-api\/portfolio\S* got no response: ECONNREFUSED|connect ECONNREFUSED 127/);
  expect(output).not.toContain(token);
});

test('a portfolio whose delete gets no response does not keep the others from being deleted', async () => {
  const deleted: string[] = [];
  let made = 0;
  const server = http.createServer((request, response) => {
    if (request.method === 'POST') {
      response.end(JSON.stringify({ id: `isaan-${++made}` }));
    } else if (!request.url!.endsWith('isaan-1')) { // that one is never answered
      deleted.push(request.url!);
      response.end('true');
    }
  });
  await withTokenOn(server, '', async () => {
    const mr = await MrApi.connect('http://unused');
    for (const name of ['chago', 'tofu', 'char-siu']) await mr.send('POST', '/portfolio', { name, description: name });

    const started = Date.now();
    await mr.dispose();

    expect(deleted.sort()).toEqual(['/mr-api/portfolio/isaan-2', '/mr-api/portfolio/isaan-3']);
    expect(Date.now() - started, 'well within the time an afterAll has').toBeLessThan(40_000);
  });
});

test('the people and admin service accounts a test made are deleted, whether or not it deleted them itself', async () => {
  const deleted: string[] = [];
  let made = 0;
  const server = http.createServer((request, response) => {
    if (request.method === 'DELETE') {
      deleted.push(request.url!);
      response.statusCode = request.url!.endsWith('fwend-1') ? 404 : 200; // the test deleted that one
    }
    response.end(JSON.stringify({ personId: `fwend-${++made}`, token: 'abu' }));
  });
  await withTokenOn(server, '', async () => {
    const mr = await MrApi.connect('http://unused');
    await mr.send('POST', '/person', { name: 'Isaan bot', personType: 'serviceAccount', groupIds: [] });
    await mr.invitePerson('Orm Kornaphat');
    await mr.dispose();
  });
  expect(deleted.sort()).toEqual(['/mr-api/person/fwend-1', '/mr-api/person/fwend-2']);
});

test('a call made with another token goes to FEATUREHUB_MR_URL too', async () => {
  const called: string[] = [];
  const server = http.createServer((request, response) => {
    called.push(`${request.url} ${request.headers.authorization}`);
    response.end('{}');
  });
  await withTokenOn(server, '/kwong', async () => {
    const bot = await MrApi.withToken('http://127.0.0.1:1', 'fhp_tofu');
    expect((await bot.send('GET', '/person/self')).status()).toBe(200);
    await bot.dispose();
  });
  expect(called).toEqual(['/kwong/mr-api/person/self Bearer fhp_tofu']);
});

test('the settings of the whole installation are left alone', async ({}, testInfo) => {
  const changes: string[] = [];
  const server = http.createServer((request, response) => {
    if (request.method !== 'GET') changes.push(`${request.method} ${request.url}`);
    response.end(JSON.stringify({ id: 'isaan', configs: [], tokens: [], groups: [], environments: [] }));
  });
  const url = await listen(server);
  let ran: Awaited<ReturnType<typeof run>>;
  try {
    ran = await run(url, testInfo.outputPath('run'), 'tests/mcp.spec.ts', 'tests/scim.spec.ts');
  } finally {
    server.closeAllConnections();
    server.close();
  }
  expect(changes).toEqual([]);
  // and not because the tests never got as far as being skipped
  expect(ran.code, ran.output).toBe(0);
  const results = ran.output.split('\n').filter(line => line.startsWith('{')).map(line => JSON.parse(line));
  expect([...new Set(results.map(r => `${r.file} ${r.status}`))].sort())
    .toEqual(['mcp.spec.ts skipped', 'scim.spec.ts skipped']);
});
