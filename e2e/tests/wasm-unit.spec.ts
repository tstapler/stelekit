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

// Every class with tests must report a result, so one that silently stops being compiled fails the full
// run instead of shrinking it. Matched by package and name; an abstract suite reports under each subclass.
function testClassesWithoutResults(titles: string[]): string[] {
  const ran = new Set(titles.map((t) => t.split(' ').slice(0, 2).join(' ')));
  const sources = ['../kmp/src/commonTest/kotlin', '../kmp/src/wasmJsTest/kotlin'].flatMap((root) =>
    (fs.readdirSync(root, { recursive: true }) as string[])
      .filter((file) => file.endsWith('.kt'))
      .map((file) => fs.readFileSync(path.join(root, file), 'utf8')),
  );
  const classes = sources.flatMap((source) => {
    const pkg = source.match(/^package ([\w.]+)/m)?.[1] ?? '';
    const declared = [...source.matchAll(/^(?:(?:internal|public|private) )?(abstract |open )?class (\w+)([^{]*)/gm)];
    return declared.map((m, i) => ({
      name: m[2],
      id: `${pkg} ${m[2]}`,
      isAbstract: m[1] === 'abstract ',
      header: m[3],
      hasTests: /^\s*@Test\b/m.test(source.slice(m.index, declared[i + 1]?.index)),
    }));
  });
  return classes
    .filter((c) => c.hasTests)
    .flatMap((c) => {
      if (!c.isAbstract) return [c];
      // With no subclass found its tests run nowhere, so report the suite itself.
      const subclasses = classes.filter((sub) => new RegExp(`:\\s*${c.name}\\b`).test(sub.header));
      return subclasses.length > 0 ? subclasses : [c];
    })
    .filter((c) => !ran.has(c.id))
    .map((c) => c.id);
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
    expect(testClassesWithoutResults([...results.passed, ...results.ignored]), 'test classes that ran nothing').toEqual([]);
  }
  expect(results.passed.length).toBeGreaterThan(0);
});
