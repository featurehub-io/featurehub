import type { Reporter, TestCase, TestResult, TestStep } from '@playwright/test/reporter';

/** Prints all that a test's result has for a report: its errors, and those of every step in it. For token.spec.ts. */
export default class EverythingReported implements Reporter {
  onTestEnd(test: TestCase, result: TestResult) {
    const step = (s: TestStep): object => ({ title: s.title, error: s.error, steps: s.steps.map(step) });
    console.log(JSON.stringify({ test: test.title, errors: result.errors, steps: result.steps.map(step),
      stdout: result.stdout.map(String), stderr: result.stderr.map(String) }));
  }
}
