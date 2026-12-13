'use strict';
// Run: node --test scripts/web-sqlite-startup.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const root = path.join(__dirname, '../kmp/src/wasmJsMain/kotlin/dev/stapler/stelekit');
const source = name => fs.readFileSync(path.join(root, name), 'utf8');
function inlineJs(file, name) {
  const text = source(file).split(`fun ${name}(`)[1]?.split(/\n(?:private |internal )?(?:suspend )?fun /)[0];
  assert.ok(text, `Missing ${name}`);
  const match = text.match(/js\(\s*"""([\s\S]*?)"""\s*\)/);
  if (match) return match[1];
  const single = text.match(/js\(\s*("(?:[^"\\]|\\.)*")/);
  assert.ok(single, `Missing inline JS in ${name}`);
  return JSON.parse(single[1]);
}
test('mounted folder reconnect starts the graph-bound native request before launching completion', () => {
  const main = source('browser/Main.kt');
  const callback = main.split('onReconnectHostDirectory = {')[1]?.split('onContinueWithoutHostDirectory =')[0];
  assert.ok(callback);
  const begin = callback.indexOf('beginHostDirectoryAccessRequest(opfsFileSystem.currentGraphId())');
  const launch = callback.indexOf('scope.launch');
  assert.ok(begin >= 0 && launch > begin);
  assert.ok(callback.includes('completeHostDirectoryAccessRequest(request)'));
  assert.ok(callback.includes('showReconnectUnavailable()'));
  assert.ok(!callback.includes('requestHostDirectoryAccess('));
});

function harness(postError) {
  const listeners = new Map();
  const timers = new Set();
  let timer;
  let terminated = 0;
  const worker = {
    addEventListener(type, fn) { listeners.set(type, fn); },
    removeEventListener(type, fn) { if (listeners.get(type) === fn) listeners.delete(type); },
    terminate() { terminated++; },
    postMessage(message) { assert.equal(message.type, 'init'); if (postError) throw new Error(postError); },
  };
  const promise = vm.runInNewContext(inlineJs('db/SqliteWorkerInterop.kt', 'createWorkerReadyPromise'), {
    worker, dbPath: '/graph-test.sqlite3', mode: 'persistent',    setTimeout(fn, ms) { assert.ok(ms > 0 && ms <= 60000); timer = fn; timers.add(1); return 1; },
    clearTimeout(id) { timers.delete(id); },
  });
  return {
    promise,
    emit(type, event) { listeners.get(type)?.(event); },
    timeout() { assert.ok(timer, 'initialization must have a deadline'); timer(); },
    clean() { assert.equal(listeners.size, 0); assert.equal(timers.size, 0); },
    terminated: () => terminated,
  };
}
test('synchronous init post failure rejects and cleans up immediately', async () => {
  const h = harness('post failed');
  await assert.rejects(h.promise, /post failed/);
  h.clean();
  assert.equal(h.terminated(), 1);
});

test('ready succeeds, removes all startup listeners and timer, and retains worker', async () => {
  const h = harness();
  const ready = { type: 'ready', backend: 'opfs-sahpool' };
  h.emit('message', { data: ready });
  assert.equal(await h.promise, ready);
  h.clean();
  assert.equal(h.terminated(), 0);
});
for (const [name, type, event, message] of [
  ['init protocol error without request id', 'message', { data: { type: 'error', id: undefined, message: 'sqlite init failed' } }, /sqlite init failed/],
  ['module load error', 'error', { message: 'module fetch failed', preventDefault() {} }, /module fetch failed/],
  ['unreadable worker message', 'messageerror', {}, /message/i],
]) {
  test(`${name} rejects, cleans listeners and timer, and terminates worker`, async () => {
    const h = harness();
    const result = assert.rejects(h.promise, message);
    h.emit(type, event);
    // Old implementation never settles; the assertion also detects that synchronously.
    h.clean();
    await result;
    assert.equal(h.terminated(), 1);
  });
}
test('silent worker times out, cleans up, terminates and ignores late ready', async () => {
  const h = harness();
  const result = assert.rejects(h.promise, /timed out/i);
  h.timeout();
  await result;
  h.clean();
  h.emit('message', { data: { type: 'ready' } });
  assert.equal(h.terminated(), 1);
});
test('irrelevant and malformed messages do not settle initialization', async () => {
  const h = harness();
  h.emit('message', { data: null });
  h.emit('message', { data: { type: 'result', id: 0 } });
  h.emit('message', { data: { type: 'ready' } });
  await h.promise;
  h.clean();
});
test('boot failure wiring preserves stored graph pointers and offers retry, not demo', () => {
  const main = source('browser/Main.kt');
  assert.doesNotMatch(main, /useDemoFallback/);
  assert.doesNotMatch(main, /removeItem\("(?:graph_registry|cached_graph_path)"\)/);
  const failure = main.split('catch (e: GraphLockedElsewhereException)')[1].split('val graphManager')[0];
  assert.match(failure, /showBootError\(\)/);
  assert.doesNotMatch(failure, /GraphBackend.IN_MEMORY|DemoFileSystem\(\)/);
  assert.match(main, /Fatal startup error:[\s\S]*?showBootError\(\)/);
  assert.match(source('browser/BootRefusal.kt'), /fun showBootError\(/);
  assert.match(source('browser/BootRefusal.kt'), /Browser storage could not be opened/);
});
test('held graph lock can be released and reacquired after failed initialization', async () => {
  let held = false;
  let pending;
  const navigator = { locks: { request(_name, _options, callback) {
    if (held) return callback(null);
    held = true;
    pending = Promise.resolve(callback({ name: 'test' })).finally(() => { held = false; });
    return pending;
  } } };
  const acquire = () => vm.runInNewContext(inlineJs('platform/WebLock.kt', 'jsRequestLockHandleIfAvailable'), { navigator, name: 'test' });
  const handle = acquire();
  assert.ok(await handle.acquired);
  const busy = acquire();
  assert.equal(await busy.acquired, null);
  handle.release();
  await pending;
  const retry = await acquire();
  assert.ok(retry);
  retry.release();
  await pending;
  assert.equal(held, false);
});

test('failed driver creation closes worker and releases its releasable graph lock', () => {
  const factory = source('db/DriverFactory.js.kt');
  assert.match(factory, /WebLock.tryAcquireHeld\(/);
  assert.match(factory, /catch \(e: Throwable\)\s*\{[\s\S]*?driver\?\.terminate\(\)[\s\S]*?\.release\(\)[\s\S]*?throw e/);
  assert.match(factory, /check\(opened.actualBackend != "memory"\)/);
  assert.match(source('db/WasmOpfsSqlDriver.kt'), /internal fun terminate\(\)\s*=\s*terminateSqliteWorker\(worker\)/);
  assert.match(source('db/WasmOpfsSqlDriver.kt'), /override fun close\(\) \{\}/);
});

function bootStageHarness() {
  const html = fs.readFileSync(path.join(__dirname, '../kmp/src/wasmJsMain/resources/index.html'), 'utf8');
  const scripts = [...html.matchAll(/<script>([\s\S]*?)<\/script>/g)].map(match => match[1]);
  const stageScript = scripts.find(script => script.includes('window.__stelekit_set_boot_stage ='));
  assert.ok(stageScript, 'stage reporter must be installed before kmp.js starts');
  assert.ok(html.indexOf(stageScript) < html.indexOf('<script src="kmp.js">'));
  const timerScript = scripts.find(script => script.includes('function hasCanvas()'));
  const status = { textContent: '' };
  const intervals = new Map();
  let now = 0;
  const window = {};
  const context = vm.createContext({
    window, Date: { now: () => now },
    document: { body: {}, getElementById: () => status },
    setInterval(fn, ms) { intervals.set(ms, fn); return ms; },
    clearInterval(id) { intervals.delete(id); }, setTimeout(fn) { fn(); },
  });
  vm.runInContext(stageScript, context);
  vm.runInContext(timerScript, context);
  return {
    window, status,
    stage(stage) { vm.runInNewContext(inlineJs('browser/Main.kt', 'markBootStage'), { window, stage }); },
    tick(ms) { now = ms; intervals.get(1000)?.(); },
  };
}

test('actual boot stage bridge updates status immediately and timer reports local startup stalls', () => {
  const h = bootStageHarness();
  assert.equal(h.window.__stelekit_boot_stage, 'app-loading');
  for (const [stage, label] of [
    ['credentials-loading', /credentials/i], ['credential-migration', /migrat/i],
    ['filesystem-loading', /files/i], ['host-reconnecting', /folder/i],
    ['host-saved-handle-lookup', /saved.*folder/i],
    ['host-folder-permission-check', /folder.*permission/i],
    ['database-opening', /database/i], ['compose-mounting', /interface/i],
  ]) {
    h.stage(stage);
    assert.equal(h.window.__stelekit_boot_stage, stage);
    assert.match(h.status.textContent, label);
  }
  h.tick(21000);
  assert.match(h.status.textContent, /interface.*taking longer than expected/i);
  assert.doesNotMatch(h.status.textContent, /slow connection|cached after|download/i);
  h.stage('compose-mounted');
  assert.doesNotMatch(h.status.textContent, /taking longer/);
  h.tick(22000);
  assert.doesNotMatch(h.status.textContent, /taking longer/);
});

test('stage rendering rejects unknown values and never overwrites safe boot refusal text', () => {
  const h = bootStageHarness();
  h.window.__stelekit_set_boot_stage('private graph name');
  assert.equal(h.window.__stelekit_boot_stage, 'app-loading');
  assert.doesNotMatch(h.status.textContent, /private graph name/);
  h.window.__stelekit_boot_error = true;
  h.status.textContent = 'Safe boot refusal';
  h.stage('database-opening');
  h.tick(95000);
  assert.equal(h.status.textContent, 'Safe boot refusal');
  delete h.window.__stelekit_set_boot_stage;
  h.stage('filesystem-loading');
  assert.equal(h.window.__stelekit_boot_stage, 'filesystem-loading');
  h.window.__stelekit_set_boot_stage = () => { throw new Error('DOM unavailable'); };
  assert.doesNotThrow(() => h.stage('filesystem-ready'));
});

test('linked-folder boot deadline degrades to a reconnect prompt instead of refusing to boot', () => {
  const main = source('browser/Main.kt');
  const boundary = main.split('internal suspend fun reconnectLinkedFolderAtBoot(')[1]?.split('@OptIn')[0];
  assert.ok(boundary, 'boot reconnect must have its own bounded boundary');
  assert.match(boundary, /sync\.reconnectOrPrompt\(graphId, timeoutMs, reportStage\)/);
  assert.match(boundary, /HostReconnectStage\.SavedHandleLookup -> "host-saved-handle-lookup"/);
  assert.match(boundary, /HostReconnectStage\.FolderPermissionCheck -> "host-folder-permission-check"/);
  const boot = main.split('markBootStage("host-reconnecting")')[1].split('markBootStage("host-reconnected")')[0];
  assert.doesNotMatch(boot, /showBootError|return@launch/);
  const sync = source('platform/HostDirectorySync.kt');
  const prompt = sync.split('suspend fun reconnectOrPrompt(')[1].split('private fun promptAfterFailedReconnect')[0];
  assert.match(prompt, /withTimeout\(timeoutMs\)/);
  assert.match(prompt, /catch \(e: TimeoutCancellationException\)\s*\{\s*promptAfterFailedReconnect/);
  assert.match(prompt, /catch \(e: Throwable\)\s*\{\s*promptAfterFailedReconnect/);
  const lookup = source('platform/HostDirectorySync.kt').split('private suspend fun defaultLookupPersistedHandle')[1].split('internal var lookupPersistedHandle')[0];
  assert.doesNotMatch(lookup, /catch \(e: Throwable\)[\s\S]*?\n\s*null/);
});

test('saved-handle read failures reject rather than masquerading as an absent link', async () => {
  const request = {};
  const promise = vm.runInNewContext(inlineJs('platform/HostDirectoryInterop.kt', 'idbGetHandlePromise'), {
    db: { transaction() { return { objectStore() { return { get() { return request; } }; } }; } }, key: 'saved',
  });
  const rejected = assert.rejects(promise, /read failed/);
  request.error = new Error('read failed');
  request.onerror();
  await rejected;
});

test('saved-handle reads retain successful and missing-key semantics and reject transaction aborts', async () => {
  for (const value of ['saved-envelope', null]) {
    const request = {};
    const tx = { objectStore() { return { get() { return request; } }; } };
    const promise = vm.runInNewContext(inlineJs('platform/HostDirectoryInterop.kt', 'idbGetHandlePromise'), {
      db: { transaction() { return tx; } }, key: 'saved',
    });
    request.result = value;
    request.onsuccess();
    assert.equal(await promise, value);
  }
  const tx = { objectStore() { return { get() { return {}; } }; } };
  const promise = vm.runInNewContext(inlineJs('platform/HostDirectoryInterop.kt', 'idbGetHandlePromise'), {
    db: { transaction() { return tx; } }, key: 'saved',
  });
  const rejected = assert.rejects(promise, /aborted/);
  tx.onabort();
  await rejected;
});

test('startup stage markers bracket awaited work in normal and ephemeral boot paths', () => {
  const [normal, ephemeral] = source('browser/Main.kt').split('private suspend fun runEphemeralSession(');
  function bracket(text, before, call, after) {
    assert.ok(text.includes(call), `missing ${call}`);
    const position = text.indexOf(call);
    assert.ok(text.slice(0, position).trimEnd().endsWith(`markBootStage("${before}")`), `missing ${before} before ${call}`);
    assert.ok(text.slice(position + call.length).trimStart().startsWith(`markBootStage("${after}")`), `missing ${after} after ${call}`);
  }
  for (const text of [normal, ephemeral]) {
    bracket(text, 'credentials-loading', 'CredentialStore.preload()', 'credentials-ready');
    assert.match(text, /markBootStage\("compose-mounting"\)[\s\S]*?ComposeViewport\(document.body!!\)\s*\{\s*SideEffect\s*\{\s*markBootStage\("compose-mounted"\)/);
  }
  bracket(normal, 'credential-migration', 'migrateLegacyGitCredential(graphId)', 'credential-migrated');
  bracket(normal, 'filesystem-loading', 'opfsFileSystem.preload(opfsGraphPath)', 'filesystem-ready');
  bracket(ephemeral, 'filesystem-loading', 'fileSystem.preload(graphPath)', 'filesystem-ready');
  const gate = normal.indexOf('awaitLinkedFolderRecovery(opfsFileSystem.hostDirectorySync)');
  assert.ok(gate > normal.indexOf('reconnectLinkedFolderAtBoot(opfsFileSystem.hostDirectorySync, graphId)'));
  const databaseOpen = normal.indexOf('driverFactory.createDriverAsync(graphId)', gate);
  const graphCreation = normal.indexOf('val graphManager = GraphManager(', gate);
  const editableApp = normal.indexOf('StelekitApp(', gate);
  assert.ok(databaseOpen > gate, 'recovery must precede opening the persistent database');
  assert.ok(graphCreation > gate, 'recovery must precede creating the graph manager');
  assert.ok(editableApp > gate, 'recovery must precede mounting the editable app');
  assert.ok(normal.indexOf('markBootStage("host-reconnected")') > gate);
  bracket(normal, 'database-opening', 'driverFactory.createDriverAsync(graphId)', 'database-ready');
  bracket(ephemeral, 'database-opening', 'driverFactory.createEphemeralDriverAsync()', 'database-ready');
});
