import { expect, test } from '@playwright/test';
import { execFile } from 'child_process';
import * as path from 'path';

/** Runs made with FEATUREHUB_TOKEN, which is a real person's token. This needs no FeatureHub. */

test('a request that gets no response does not put the token in the report', async ({}, testInfo) => {
  const token = 'keep-silent-kwong-pastry';
  const nowhere = 'http://127.0.0.1:1'; // nothing listens on port 1
  const root = path.join(__dirname, '..');
  const output = await new Promise<string>(resolve => execFile(process.execPath, [
    require.resolve('@playwright/test/cli'), 'test', 'tests/feature-groups.spec.ts', '--retries=0', '--max-failures=1',
    '--reporter=./tests/support/everything-reported.ts', `--output=${testInfo.outputPath('run')}`,
  ], {
    cwd: root,
    env: { ...process.env, FEATUREHUB_TOKEN: token, FEATUREHUB_ADMIN_URL: nowhere, FEATUREHUB_MR_URL: nowhere },
  }, (_, stdout, stderr) => resolve(stdout + stderr)));

  expect(output, 'the run failed for having no server').toContain('ECONNREFUSED');
  expect(output).not.toContain(token);
});
