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

test('a request that gets no response does not put the token in the report', async ({}, testInfo) => {
  // a port that was free a moment ago, so nothing listens on it. Node won't even try some low ones, such as 1
  const server = http.createServer();
  const nowhere = await listen(server);
  await new Promise(resolve => server.close(resolve));

  const output = await new Promise<string>(resolve => execFile(process.execPath, [
    require.resolve('@playwright/test/cli'), 'test', 'tests/feature-groups.spec.ts', '--retries=0', '--max-failures=1',
    '--reporter=./tests/support/everything-reported.ts', `--output=${testInfo.outputPath('run')}`,
  ], {
    cwd: path.join(__dirname, '..'),
    env: { ...process.env, FEATUREHUB_TOKEN: token, FEATUREHUB_ADMIN_URL: nowhere, FEATUREHUB_MR_URL: nowhere },
  }, (_, stdout, stderr) => resolve(stdout + stderr)));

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
  const before = { ...tokenSession };
  Object.assign(tokenSession, { token, mrUrl: await listen(server) });
  try {
    const mr = await MrApi.connect('http://unused');
    for (const name of ['chago', 'tofu', 'char-siu']) await mr['post']('/portfolio', { name, description: name });

    const started = Date.now();
    await mr.dispose();

    expect(deleted.sort()).toEqual(['/mr-api/portfolio/isaan-2', '/mr-api/portfolio/isaan-3']);
    expect(Date.now() - started, 'well within the time an afterAll has').toBeLessThan(40_000);
  } finally {
    Object.assign(tokenSession, before);
    server.closeAllConnections();
    server.close();
  }
});
