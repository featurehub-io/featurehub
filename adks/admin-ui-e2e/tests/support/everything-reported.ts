import * as path from 'path';
import type { Reporter, TestCase, TestResult, TestStep } from '@playwright/test/reporter';

/**
 * Prints all that a test's result has for a report, a line for each: how it ended, its errors, and those of every step in
 * it. For token.spec.ts.
 */
export default class EverythingReported implements Reporter {
  onTestEnd(test: TestCase, result: TestResult) {
    const step = (s: TestStep): object => ({ title: s.title, error: s.error, steps: s.steps.map(step) });
    console.log(JSON.stringify({ file: path.basename(test.location.file), test: test.title, status: result.status,
      errors: result.errors, steps: result.steps.map(step),
      stdout: result.stdout.map(String), stderr: result.stderr.map(String) }));
  }
}
