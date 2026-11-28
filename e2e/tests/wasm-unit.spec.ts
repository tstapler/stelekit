import { test, expect } from '@playwright/test';

// Runs the Bazel-built wasmJsTest bundle (//kmp:web_test_bundle). Skipped for the app suites.
const grep = process.env.WASM_UNIT_GREP;

test('wasmJs unit tests', async ({ page }) => {
  test.skip(grep === undefined, 'set WASM_UNIT_GREP and point DEMO_DIST at the test bundle');
  test.setTimeout(10 * 60_000);
  const errors: string[] = [];
  page.on('pageerror', (e) => errors.push(e.message));
  let last = 'no test started';
  page.on('console', (m) => {
    if (m.text().startsWith('start ')) last = m.text();
    else if (m.type() === 'error') errors.push(m.text());
  });

  await page.goto(`/index.html?grep=${encodeURIComponent(grep ?? '')}`);
  const results = await page
    .waitForFunction(() => (window as any).testResults, null, { timeout: Number(process.env.WASM_UNIT_TIMEOUT_MS ?? 9 * 60_000) })
    .then((handle) => handle.jsonValue() as Promise<{ passes: number; failures: string[] }>)
    .catch(() => {
      throw new Error(`no result; last: ${last}\n${errors.slice(0, 20).join('\n')}`);
    });

  console.log(`wasmJs: ${results.passes} passed, ${results.failures.length} failed`);
  expect(results.failures, errors.join('\n')).toEqual([]);
  expect(results.passes).toBeGreaterThan(0);
});
