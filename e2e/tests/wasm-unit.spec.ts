import { test, expect } from '@playwright/test';
import fs from 'fs';
import path from 'path';

// Runs the Bazel-built wasmJsTest bundle (//kmp:web_test_bundle). Skipped for the app suites.
const grep = process.env.WASM_UNIT_GREP;

// The @Ignore'd tests in commonTest. Anything else ignored fails the run.
const IGNORED = [
  /ASTDebugTest debug AST structure/,
  /BlockConstructsSpec indented code block - four space indented text/,
  /BlockConstructsSpec thematic break - spaced dashes/,
];

// Every file with tests must contribute a result, so a file that silently stops being compiled fails
// the full run instead of shrinking it. An abstract suite reports under its subclasses.
function testFilesWithoutResults(titles: string[]): string[] {
  const ran = new Set(titles.flatMap((t) => t.split(' ').slice(1, 2)));
  const files = ['../kmp/src/commonTest/kotlin', '../kmp/src/wasmJsTest/kotlin'].flatMap((root) =>
    (fs.readdirSync(root, { recursive: true }) as string[])
      .filter((file) => file.endsWith('.kt'))
      .map((file) => ({ file: path.join(root, file), source: fs.readFileSync(path.join(root, file), 'utf8') })),
  );
  const subclassesOf = (name: string) =>
    files.flatMap(({ source }) =>
      [...source.matchAll(new RegExp(`class (\\w+)[^{]*?:\\s*${name}\\b`, 'g'))].map((m) => m[1]),
    );
  return files
    .filter(({ source }) => /^\s*@Test\b/m.test(source))
    .filter(({ source }) => {
      const declared = [...source.matchAll(/^(?:(?:internal|public|private) )?(abstract |open )?class (\w+)/gm)];
      const suites = declared.filter((m) => m[1] === 'abstract ').map((m) => m[2]);
      const expected = suites.length > 0 ? suites.flatMap(subclassesOf) : declared.map((m) => m[2]);
      return expected.length > 0 && !expected.some((name) => ran.has(name));
    })
    .map(({ file }) => file);
}

test('wasmJs unit tests', async ({ page }) => {
  test.skip(grep === undefined, 'set WASM_UNIT_GREP and point DEMO_DIST at the test bundle');
  test.setTimeout(10 * 60_000);
  const errors: string[] = [];
  const uncaught: string[] = [];
  page.on('pageerror', (e) => uncaught.push(e.message));
  let last = 'no test started';
  page.on('console', (m) => {
    if (m.text().startsWith('start ')) last = m.text();
    else if (m.type() === 'error') errors.push(m.text());
  });

  await page.goto(`/index.html?grep=${encodeURIComponent(grep ?? '')}`);
  const results = await page
    .waitForFunction(() => (window as any).testResults, null, { timeout: Number(process.env.WASM_UNIT_TIMEOUT_MS ?? 9 * 60_000) })
    .then((handle) => handle.jsonValue() as Promise<{ passed: string[]; ignored: string[]; failures: string[] }>)
    .catch(() => {
      throw new Error(`no result; last: ${last}\n${[...uncaught, ...errors].slice(0, 20).join('\n')}`);
    });

  console.log(`wasmJs: ${results.passed.length} passed, ${results.failures.length} failed, ${results.ignored.length} ignored`);
  expect(results.failures, errors.join('\n')).toEqual([]);
  expect(results.ignored.filter((t) => !IGNORED.some((allowed) => allowed.test(t))), 'unexpectedly ignored').toEqual([]);
  expect(uncaught, 'errors thrown outside any test').toEqual([]);
  // One combined count would hide a class that was renamed, deleted or no longer compiled.
  const missing = (grep ?? '').split('|').filter((term) => !results.passed.some((title) => new RegExp(term).test(title)));
  expect(missing, 'selected classes with no passing test').toEqual([]);
  if (grep === '.') {
    expect(testFilesWithoutResults([...results.passed, ...results.ignored]), 'test files that ran nothing').toEqual([]);
  }
  expect(results.passed.length).toBeGreaterThan(0);
});
