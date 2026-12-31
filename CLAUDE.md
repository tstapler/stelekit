# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

SteleKit is a Kotlin Multiplatform (KMP) migration of Logseq — a Markdown-based outliner/note-taking app. It targets Desktop (JVM), Android, iOS, and Web from a single shared codebase in the `kmp/` module.

## Bazel Build Commands

**Bazel is the only build system** (there is no Gradle wrapper, `build.gradle.kts` or `settings.gradle.kts`).
It builds JVM/Desktop, Android, Web and iOS. Dependency versions live in `MODULE.bazel` (JVM, Android,
codegen), `third_party/kmp_klibs/*.deps.json` (wasmJs and iOS klibs) and `version.txt` (app version).

| Task | Command |
|------|---------|
| Run desktop | `bazel run //kmp:desktop_app` (`./dev.sh` for scratch data and JFR) |
| JVM tests | `bazel test //kmp:jvm_tests` |
| All tests | `bazel test //...` |
| CI gate | `bazel test //... --config=ci` |
| Release APK | `bazel build //androidApp:android_app --config=android-release --define=app_version=X.Y.Z`, then `scripts/ci/sign-android-release.sh <in> <out>` with `ANDROID_KEYSTORE_PATH` etc. (release.yml). `scripts/ci/check-apk-contents.sh <apk> --release` fails when permissions, components, assets or native libraries are missing; needs the SDK command-line tools for `profgen` |
| Install on a device | `bazel mobile-install //kmp:android_app --config=android` |
| Desktop package | `bazel run //kmp:package_desktop -- --type deb\|rpm\|app-image --version X.Y.Z --out /abs/dir` (Linux; release.yml uses `scripts/ci/package-linux-release.sh` and `scripts/ci/package-desktop-release.sh`) |
| Android unit tests | `bazel test //kmp/src/androidUnitTest/kotlin:android_unit_tests --config=android` |
| Android instrumented tests | `bazel test //androidApp:android_app_instrumented_tests --config=android-device` / `bazel test //kmp/src/androidInstrumentedTest/kotlin:kmp_instrumented_tests --config=android-device` (one connected device or emulator with animations off; `--test_env=INSTRUMENT_CLASS=<fqcn>` limits the run) |
| `androidApp` unit tests | `bazel test //androidApp:android_app_unit_tests --config=android` |
| Debug APK | `bazel build //androidApp:android_app --config=android` (the real app: `androidApp/src/main`, version from `version.txt`, `--define=git_commit=<sha>`) |
| Web bundle | `bazel build //kmp:web_app` |
| JMH | `bazel run -c opt //kmp:jvm_benchmark -- [regex] [JMH flags]` |
| Graph stats | `bazel run //kmp:graph_stats -- P` |
| Run sync | `bazel run //kmp:run_sync -- --graph P` |
| Recomposition report | `bazel build --config=recomposition //kmp:recomposition_report` (output: `/tmp/stelekit-recomposition`) |
| JFR profile | `./dev.sh`, `scripts/convert-jfr.sh` |
| Detekt baseline | `bazel run //kmp:detekt_baseline` |
| iOS (macOS only) | `bazel build --config=ios-sim //kmp/ios:kmp_framework`; `iosApp` runs it from an Xcode phase (`iosApp/README.md`) |

```bash
# Launch desktop app
bazel run //kmp:desktop_app

# Same against scratch data (kmp/build/devData), restarting on save if ibazel is installed
./dev.sh

# Install a "stelekit-dev" build beside the release (macOS and Linux)
./scripts/install-dev.sh

# Run all JVM tests. Desktop screenshot tests are included; on their own they need no display
# (bazel test //kmp/src/jvmTest/kotlin:jvm_screenshot_tests) and compare every capture with
# kmp/src/jvmTest/snapshots/images (scripts/screenshots.sh record desktop; Linux only, fonts pinned).
bazel test //kmp:jvm_tests

# Lint (the CI gate) and the custom lint rules' own tests
bazel test //kmp:detekt //buildSrc:detekt_rules_test

# Coverage of the lines changed vs origin/main, the PR gate (80%; needs uv). --mutation runs report-only PIT instead.
scripts/ci/bazel-diff-coverage.py --android

# Run only business-logic tests (no UI, fastest)
bazel test //kmp:business_tests

# `bazel test //kmp:jvm_tests` includes Compose Desktop UI tests, which need a real X11 display.
# On a native Wayland session (`echo $XDG_SESSION_TYPE` → wayland) there is no X11 DISPLAY at all
# for Bazel's sandbox to use — even with xorg-xwayland installed, nothing lazily starts it inside
# a plain shell/agent session, and a shell's inherited DISPLAY/XAUTHORITY env vars (e.g. from a
# stale Claude Code shell snapshot) can point at a socket that no longer exists. Symptom: every
# UI test fails identically with `NoClassDefFoundError: Could not initialize class
# sun.awt.X11.XToolkit` / `Can't connect to X11 window server using ':N' as the value of the
# DISPLAY variable` — dozens of failures, all with this one root cause, not a real regression.
#
# ALWAYS check display status before running jvm_tests/jvmTest, never assume from the session
# type alone — `scripts/jvm-display-check.sh` does the check (real DISPLAY vs. Wayland-only vs.
# headless, and whether xvfb-run is installed) and reports its verdict on stderr:
scripts/jvm-display-check.sh -- bazel test //kmp:jvm_tests \
  --sandbox_add_mount_pair=/tmp/.X11-unix --test_env=DISPLAY --test_env=XAUTHORITY
# If it exits 1 (no display and no Xvfb), install Xvfb once (`sudo pacman -S xorg-server-xvfb` on
# Arch/Manjaro — same package this repo's CI installs via apt as `xvfb`), or fall back to
# `bazel test //kmp:business_tests` (no UI, unaffected) for real local signal in the meantime.
# Treat any bare (non-wrapped) `bazel test //kmp:jvm_tests` UI-test failure as unverified rather
# than a regression until the script confirms a real display was used.

# Build Android APK (requires ANDROID_HOME to be set); a new androidApp test class goes in AllAndroidAppUnitTests
bazel build //kmp:android_app --config=android

# Build web (WASM/JS) bundle — output: bazel-bin/kmp/web_dist.tar.gz
# Bazel alone (third_party/rules_kotlin_wasm, third_party/web_bundler); this is what the site deploys.
bazel build //kmp:web_app

# Run all Bazel tests
bazel test //...

# Cap any build/test invocation so a starved or hung action can't run for
# hours unattended — see "Bazel server orphaning" below for why this matters
# especially inside a Claude Code worktree.
timeout 30m bazel build //kmp:android_app --config=android

# The web build's npm packages are pinned in third_party/web_bundler/bun.lock (`bun install --lockfile-only` there).
# Browser unit tests: bazel build //kmp:web_test_bundle, unpack it, then in e2e/
#   DEMO_DIST=<dir> WASM_UNIT_GREP='<ClassName>' bunx playwright test tests/wasm-unit.spec.ts

# MANDATORY after changing a .sq file, composeResources or demo-graph: Bazel compiles checked-in
# copies (kmp/src/generated, DemoFileSystem.kt). //tools/codegen rewrites them; commit
# the result. The CI job "Generated sources" and the website deploy run the same script.
scripts/ci/check-generated-sources.sh
# MANDATORY after changing a web dependency: edit third_party/kmp_klibs/wasmjs.deps.json (the source
# of truth for the Bazel wasm build), then regenerate the lock and commit both.
# For a dependency MODULE.bazel also pins, the check fails unless every pin there has the same
# version, or the exact difference is recorded in `differs_from_module_bazel`.
scripts/ci/check-klib-lock.sh --write
# Its tests: python3 -m unittest third_party/kmp_klibs/resolve_lock_test.py
```

### Bazel server orphaning and runaway builds

Each workspace directory (including every Claude Code agent worktree under
`.claude/worktrees/`) gets its own persistent Bazel server, keyed by a hash of
that path under `~/.cache/bazel/_bazel_$USER/`. Worktree teardown does not run
`bazel shutdown` first, so when an agent's worktree is removed, its Bazel
server doesn't stop — it just keeps running with no client left to hand
results to. `startup --max_idle_secs=1800` (this repo's `.bazelrc`) reaps a
server that's sitting idle after that, but it does **not** help a server
that's stuck actively running: Bazel has no default wall-clock timeout on a
build/compile action (only `bazel test` has `--test_timeout`), so a single
starved action can run for hours. This happened for real on 2026-09-05: a
`KotlinCompile` action ran 62,206s (~17.3h) inside an abandoned worktree's
Bazel server on a machine running many concurrent agents, consuming ~22GB RAM
across its worker processes before being found and killed by hand.

Mitigations in place:
- `startup --max_idle_secs=1800` in `.bazelrc` — reap truly-idle orphans within 30m instead of 3h.
- Wrap any bazel invocation you expect to run unattended (agent sessions, scripts) in `timeout <N> bazel ...` so a starved build can't run indefinitely.

Host-OOM protection: Bazel test JVMs are capped at `-Xmx4g` (`jvm_flags` in `kmp/src/jvmTest/kotlin/BUILD.bazel`; a JVM without `-Xmx` may claim 25% of host RAM), and `scripts/bazel-lowprio.sh <bazel args>` runs Bazel at `oom_score_adj=1000`, `nice 10`, idle IO so the kernel kills a runaway build before the desktop. The server inherits the setting from whoever starts it — `bazel shutdown` once if a server is already up.

If you're about to end an agent session/worktree that ran Bazel, run `bazel shutdown` from inside it first — it only tears down that workspace's own server, not anyone else's.

**Cleanup is the agent's job, not the owner's.** Whoever creates a worktree for this repo (a subagent, or the parent session that spawned it) removes it once its branch is merged or its work is handed off, and the parent session sweeps what subagents leave behind before reporting a goal complete:
- `git worktree remove <path>` (no `--force`) every worktree that is clean, has no unpushed commits, is not `locked` and has no process running in it. Leave dirty, unpushed and locked ones, and list them in the final report. The branch survives the removal, so nothing committed is lost.
- Delete the Bazel output base of every workspace that no longer exists (the `ORPHAN` loop above, then `chmod -R u+w` and `rm -rf` the base after killing its server). Do it after removing worktrees, since each removed worktree orphans its own base. Never touch a base whose workspace directory still exists.
- Local branches left by squash merges stay: `git branch -D` is blocked, and a squash-merged branch is never an ancestor of `main`.

To find and clear existing orphans:
```bash
# List each running server's output_base and workspace_directory, flagging any
# whose workspace no longer exists on disk (workspace_directory is in the
# server's `cmdline` file, not `server.pid.txt` — that one's just a bare PID).
for d in ~/.cache/bazel/_bazel_$USER/*/; do
  [ -f "$d/server/cmdline" ] || continue
  ws=$(tr '\0' '\n' < "$d/server/cmdline" | grep -oP '(?<=--workspace_directory=).*')
  [ -d "$ws" ] || echo "ORPHAN: $d -> $ws"
done

# Kill a specific orphaned server + its worker processes by output_base hash
pgrep -f '<output_base_hash>' | xargs -r kill -9
```

### Dependency updates

Dependabot covers only GitHub Actions (`.github/dependabot.yml`); everything else is updated by hand. Change the version in `MODULE.bazel` (Maven pins; one version per artifact across hubs), then repin the hub: `REPIN=1 bazel run @<hub>//:pin` (`@maven_desktop`, `@maven`, `@detekt_maven`, `@codegen_maven`, `@jmh_maven`, ...). For `bazel_dep` modules edit the version and run `bazel mod deps --lockfile_mode=update`. Klib versions (wasmJs, iOS): `third_party/kmp_klibs/*.deps.json`, then `scripts/ci/check-klib-lock.sh --write`. `scripts/ci/check-maven-pinned.sh` and the "Generated sources" job fail on drift.

### Two Maven hubs: `@maven` is Android's, `@maven_desktop` is every JVM target's

In one hub, androidx root POMs put `-android` variants on the desktop classpath. A dependency used by both is declared in both `maven.install` blocks in `MODULE.bazel`; shared sources get a twin target (`*_jvm`/`*_android`, `stats`/`stats_android`). Repin with `REPIN=1 bazel run @maven_desktop//:pin` (or `@maven//:pin`). The Compose and serialization compiler plugins still come from `@maven`, so a Kotlin bump moves both hubs. `DesktopBundledResourcesTest` fails if Android classes return.

### Bazel JVM module split (W9 stage A)

The JVM sources (`commonMain` + `jvmCommonMain` + `jvmMain`) are not one library any more: `kmp/modules_manifest.bzl` assigns **every file to exactly one module** (`core`, `fusion`, `model`, `platform`, `sched`, `persist`, `sketch_core`, `devices`, `ai`, `git`, `merge`, `asset`, `console`, `export`, `transfer`, `sketch_runtime`, `ui_found`, `ui_main`, `ui_sketch`, `ui_app`,  — 20 generated libraries — plus the prebuilt `stats`/`mermaid`, and the umbrella's `app` layer) and lists each module's direct module deps. `//kmp/modules` builds one `kt_jvm_library` per module (each with its own `common_srcs` expect/actual pair and friend access to the modules below it); `//kmp/src/jvmMain/kotlin:jvm_main_lib` is an umbrella that compiles `app` and re-exports all modules, so `desktop_app` and the test libraries still depend on one label. Android is **not** split (`android_main` still compiles all of `commonMain`).

- **New or moved source file:** run `scripts/kmp-modules-sync.py` (adds it to the module that owns its directory, drops deleted files) or edit the manifest by hand. `ModuleManifestGuardTest` fails if a file is in no module or two, if the module graph has a cycle, or if a file imports a declaration from a module outside its dependency closure. A new import that points "up" the DAG is a layering violation: extract a port or move the type down (see `project_plans/rules-kotlin-wasm-kmp/w9-module-split-analysis.md`), do not add a back edge.
- **Test targets** that need `internal` access list `["//kmp/src/jvmMain/kotlin:jvm_main_lib"] + kmp_module_labels()` (from `//kmp:modules.bzl`) in `associates`.
- **Per-module test targets** (e.g. `//kmp/modules:transfer_tests`) depend on the module, not the umbrella, so an edit outside the module's closure leaves them cached. Business tests that reference one module chain live in `//kmp/modules:<module>_business_tests` (generated by `scripts/kmp-module-tests-sync.py`; `//kmp:business_tests` is a `test_suite` over them plus the umbrella-bound audits/wiring tests). jvmTest classes that need no display (no Compose UI test, AWT/Swing or window) and reference one module chain live in `//kmp/modules:<module>_jvm_tests` the same way (`//kmp:jvm_tests` is a `test_suite` over them, `mermaid_jvm_tests` and the umbrella-bound `jvm_tests`, which keeps the UI, desktop, audit and wiring tests). Those targets carry the `jvm_module_tests` tag; the business CI job filters them out because the JVM job runs them.

### Sketch CLI for agents (headless)

`scripts/sketch-cli <build|render|validate|canonicalize|describe|from-excalidraw|to-excalidraw|place>` (Bazel `//kmp:sketch_cli`; sources `kmp/src/jvmMain/kotlin/dev/stapler/stelekit/cli/Sketch*.kt`, module `app`) lets an external agent read, render and author v2 sheets without the app. It reuses `SheetCodecV2`, `SvgExporter`, the Compose painter and `SidecarCodec`; format spec `docs/reference/sketch-format-v2.md`, JSON Schema `docs/reference/sketch-scene-v2.schema.json`, agent workflow `docs/agents/sketch-from-photo/SKILL.md`. When you add an element field or type to `SheetCodecV2`, update `SketchValidate`'s key table and the JSON Schema together (`SketchAgentCliTest` checks they agree) and the format doc.

## Local checks

```bash
# jvm_tests' UI/screenshot tests need a real X11 display. Never assume Wayland means no display is
# needed: a native Wayland session has no X11 DISPLAY at all (XWayland doesn't start lazily), while
# an X11 session or a Wayland session with XWayland already running both work directly.
# `scripts/jvm-display-check.sh` checks which case this session is in and wraps with
# `xvfb-run --auto-servernum` only when needed:
scripts/jvm-display-check.sh -- bazel test //kmp:jvm_tests \
  --sandbox_add_mount_pair=/tmp/.X11-unix --test_env=DISPLAY --test_env=XAUTHORITY
# README sync is not covered by `bazel test`: bash scripts/generate-readme.sh && git diff --exit-code README.md

# wasmJs tests run in a real browser through Bazel: see //kmp:web_test_bundle above.

# Lint all GitHub Actions workflow files (mirrors the actionlint step of the `Quick checks` CI job)
# Install once: curl -sSfL https://github.com/rhysd/actionlint/releases/download/v1.7.12/actionlint_1.7.12_linux_amd64.tar.gz | tar -xz -C ~/.local/bin actionlint
actionlint -color

# Security audit all workflow files (uses uvx — no persistent install required)
uvx 'zizmor==1.25.2' .

# Run benchmark locally (Bazel) — mirrors CI, generates flamegraph PNGs (requires async-profiler + librsvg)
./scripts/benchmark-local.sh /path/to/your/graph   # real graph (recommended — most representative)
./scripts/benchmark-local.sh                        # synthetic SMALL (200 pages, same as CI)
# BENCH_CONFIG=MEDIUM ./scripts/benchmark-local.sh # bigger synthetic graph; XLARGE exceeds the 900s test timeout
# Outputs to kmp/build/reports/:
#   graph-load.jfr              — raw JFR recording (alloc events)
#   graph-load-wall.jfr         — async-profiler wall-clock recording (all thread states)
#   graph-load-alloc.collapsed  — allocation stacks (collapsed, flamegraph-ready)
#   graph-load-cpu.collapsed    — wall-clock stacks filtered to DefaultDispatcher-worker-*
#                                 (Kotlin coroutine pool only)
#                                 Falls back to JFR CPU samples if async-profiler not found.
#   flamegraph.html             — interactive allocation flamegraph
#
# Wall-clock mode (macOS): brew install async-profiler
# Wall-clock mode (Linux): place async-profiler-4.4-linux-x64/ in repo root, or set AP_LIB=
# CI uploads flamegraph-alloc.png and flamegraph-cpu.png as individual artifacts
# viewable directly in the browser (no download required).
```

## Module Structure

All shared code lives in `kmp/src/`:

| Source Set | Purpose |
|------------|---------|
| `commonMain` | Platform-agnostic UI, domain, repository, DB, parser |
| `jvmMain` | Desktop entry point, file watching, JVM logging |
| `androidMain` | Android entry point, driver factory |
| `iosMain` | iOS driver |
| `wasmJsMain` | Web (Compose/Wasm), built by `//kmp:web_app` |
| `jvmTest` / `commonTest` / `businessTest` | Tests |

## Architecture

SteleKit follows a layered architecture inside `kmp/src/commonMain/kotlin/dev/stapler/stelekit/`:

```
UI (Compose)       → ui/ (App.kt, screens/, components/)
ViewModel          → ui/StelekitViewModel.kt, ui/LogseqViewModel.kt
Repository         → repository/ (Page, Block, Search, Journal)
Database/Files     → db/ (GraphManager, GraphLoader, GraphWriter)
Domain Models      → model/
Parser             → parser/ + outliner/
Platform abstracts → platform/
```

### Key Data Flow

1. **Startup**: `StelekitApp` → `GraphManager.addGraph(path)` creates per-graph `RepositorySet` (PageRepository, BlockRepository, SearchRepository)
2. **Page load**: `StelekitViewModel.navigateTo()` → `GraphLoader` reads markdown → `OutlinerPipeline` builds block tree → saved to repositories
3. **Editing**: `BlockEditor` → `BlockStateManager` (local state) → debounced 500ms → `GraphWriter.saveBlock()` writes to disk
4. **External changes**: `GraphLoader.externalFileChanges` (SharedFlow) detects disk writes → emits `DiskConflict` → user resolves in UI

### Multi-Graph Support

`GraphManager` maintains multiple isolated graphs simultaneously. Each graph has its own `RepositorySet` and `CoroutineScope`. Repository backends: `IN_MEMORY` (tests), `SQLDELIGHT` (production).

### State Management

- `StelekitViewModel`: central `StateFlow`-based state (navigation, open page, search)
- `AppState`: global UI flags (sidebar, search dialog, command palette)
- `BlockStateManager`: isolated block editing state per block

### Error handling — Arrow `Either`

All repository and service methods use [Arrow](https://arrow-kt.io)'s `Either<DomainError, T>` for error-returning operations. **Do not use `Result<T>`, nullable returns, or thrown exceptions for domain errors at repository boundaries.**

```kotlin
// Return success
return Unit.right()
return page.right()

// Return failure
return DomainError.DatabaseError.WriteFailed(e.message ?: "unknown").left()

// Consume at call site
result.onLeft { e -> logger.error("failed: ${e.message}") }
result.getOrNull()           // null on failure
result.fold({ err -> … }, { value -> … })
```

Rules:
- **Repository interfaces** return `Either<DomainError, T>` for `suspend fun` and `Flow<Either<DomainError, T>>` for reactive queries.
- **Never** let SQLite exceptions propagate raw — wrap in `DomainError.DatabaseError.WriteFailed`.
- **`getOrNull()`** is fine for internal callers that treat failure as absence. Use `.fold` or `.onLeft` when the error needs to be surfaced.
- Arrow is already on the classpath via `commonMain`; import `arrow.core.Either`, `arrow.core.left`, `arrow.core.right`.

### Database

SQLDelight 2.3.2 generates type-safe Kotlin from `.sq` files in `kmp/src/commonMain/sqldelight/`. Schema in `SteleDatabase.sq`.

#### Adding a new table — mandatory migration rule

**Every `CREATE TABLE IF NOT EXISTS <name>` added to `SteleDatabase.sq` must also appear in `MigrationRunner.all` (`db/MigrationRunner.kt`).**

Why: `DriverFactory.createDriver()` calls `SteleDatabase.Schema.create(driver)` first, but on any existing database that call fails immediately (its first `CREATE TABLE pages` has no `IF NOT EXISTS`), the exception is swallowed, and all subsequent DDL is silently skipped. `MigrationRunner.applyAll()` is the only mechanism that creates new tables on existing user databases.

`MigrationRunnerSchemaSyncTest` (businessTest) enforces this automatically — it reads `SteleDatabase.sq`, extracts all `IF NOT EXISTS` table names, and asserts each appears in `MigrationRunner.all`. It will fail at CI time if you forget.

#### Write enforcement — `@DirectSqlWrite`

**Never call mutating methods (`insert*`, `update*`, `delete*`, `upsert*`, `transaction`) directly on `SteleDatabaseQueries`.** All writes are gated behind `@DirectSqlWrite` on `RestrictedDatabaseQueries` (`db/RestrictedDatabaseQueries.kt`).

Rules:
- Route writes through `DatabaseWriteActor` (preferred) — use `actor.execute { ... }` or the typed methods (`saveBlock`, `savePage`, etc.).
- If a helper class needs to write inside an actor lambda, inject `RestrictedDatabaseQueries` and annotate the private write function `@OptIn(DirectSqlWrite::class)`.
- Migration-time writers (`MigrationRunner`, `UuidMigration`) run before the actor exists and may carry `@OptIn(DirectSqlWrite::class)` at class level — this is the only approved class-level opt-in outside the actor.
- When you add a new query to `SteleDatabase.sq` that performs INSERT/UPDATE/DELETE/UPSERT, add a corresponding forwarding stub to `RestrictedDatabaseQueries` annotated `@DirectSqlWrite`.

### Coroutine dispatcher and database connection pool

The database layer uses `PlatformDispatcher.DB` for all SQL work and `DatabaseWriteActor` to serialize writes. Follow these rules when adding or modifying repository code.

#### Dispatcher matrix

| Context | Dispatcher | Mechanism |
|---|---|---|
| Read `Flow` (SQLDelight generated) | `PlatformDispatcher.DB` | `mapToList(DB)` / `mapToOneOrNull(DB)` |
| Read `flow { }` block with raw SQL | `PlatformDispatcher.DB` | `.flowOn(DB)` at end of chain |
| Write `suspend fun` | `PlatformDispatcher.DB` | `withContext(DB) { ... }` |
| `DatabaseWriteActor` internal scope | `PlatformDispatcher.Default` | Owns its own `CoroutineScope` |
| Non-database IO (files, network) | `PlatformDispatcher.IO` | Direct or `withContext(IO)` |

#### Read pattern — use in every `SqlDelight*Repository`

**Prefer `asDbFlowList` / `asDbFlowOrNull` (defined in `repository/DbFlowExtensions.kt`).** These combine `asFlow() + mapToList/mapToOneOrNull + map + catchDbError()` into one call, so the closed-DB guard is structurally impossible to forget:

```kotlin
// ✓ Preferred — list query, guard built in
override fun getPages(limit: Int, offset: Int): Flow<Either<DomainError, List<Page>>> =
    queries.selectAllPagesPaginated(limit.toLong(), offset.toLong())
        .asDbFlowList(PlatformDispatcher.DB) { it.toModel() }

// ✓ Preferred — single-or-null query, guard built in
override fun getPageByUuid(uuid: PageUuid): Flow<Either<DomainError, Page?>> =
    queries.selectPageByUuid(uuid.value)
        .asDbFlowOrNull(PlatformDispatcher.DB) { it.toModel() }

// ✓ Manual chain required when mid-chain operators (e.g. conflate) are needed
override fun getAllPages(): Flow<Either<DomainError, List<Page>>> =
    queries.selectAllPages()
        .asFlow()
        .conflate()                                 // ← prevents O(N²) scans on bulk import
        .mapToList(PlatformDispatcher.DB)
        .map { list -> list.map { it.toModel() }.right() }
        .catchDbError()                             // ← must always terminate manual chains

// ✓ Custom flow with raw SQL calls (property parsing, hierarchy traversal, etc.)
override fun getBlockHierarchy(rootUuid: BlockUuid): Flow<Either<DomainError, List<BlockWithDepth>>> = flow {
    try {
        // Synchronous SQL here — flowOn switches the whole upstream to DB dispatcher
        emit(queries.selectBlockByUuid(rootUuid.value).executeAsOneOrNull()
            ?.let { buildHierarchy(it) }.right())
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) { emit(DomainError.DatabaseError.ReadFailed(e.message ?: "unknown").left()) }
}.flowOn(PlatformDispatcher.DB)                     // ← always at the end of the chain
```

#### Write pattern — use in every `SqlDelight*Repository`

```kotlin
override suspend fun savePage(page: Page): Either<DomainError, Unit> = withContext(PlatformDispatcher.DB) {
    try {
        queries.transaction { queries.insertPage(...); queries.updatePage(...) }
        Unit.right()
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) {
        DomainError.DatabaseError.WriteFailed(e.message ?: "unknown").left()
    }
}
```

All write calls reach the repository through `DatabaseWriteActor`, which serializes them to a single coroutine. The `withContext(PlatformDispatcher.DB)` inside the repository ensures the write always executes on a pooled DB connection thread, regardless of which thread the actor is currently running on.

#### Platform mapping for `PlatformDispatcher.DB`

| Platform | Value | Rationale |
|---|---|---|
| JVM | `Dispatchers.IO` | `PooledJdbcSqliteDriver` pre-creates 8 connections at startup — unlimited read concurrency; pool bounds total connection count |
| Android | `Dispatchers.IO` | Android SQLite driver manages its own native connection pool |
| iOS | `Dispatchers.Default` | Native driver, GCD handles threading |
| WASM/JS | `Dispatchers.Default` | Single-threaded runtime |

#### Never do

```kotlin
// ✗ Hardcode Dispatchers.IO — wrong on iOS/WASM and bypasses pool abstraction
.mapToList(Dispatchers.IO)

// ✗ Use PlatformDispatcher.DB for non-database IO
withContext(PlatformDispatcher.DB) { File("...").readText() }

// ✗ Use PlatformDispatcher.IO for database reads — bypasses pool abstraction on JVM
.mapToList(PlatformDispatcher.IO)

// ✗ Write SQL without withContext(DB) — inconsistent thread safety across platforms
override suspend fun addReference(...): Result<Unit> {
    queries.insertBlockReference(...)  // missing withContext
}

// ✗ Pass rememberCoroutineScope() into any class that touches the DB
val scope = rememberCoroutineScope()
val actor = remember { DatabaseWriteActor(repo, scope) }  // scope cancelled on recomposition
```

### Coroutine scope ownership — `rememberCoroutineScope` must not escape composition

**Never pass a `rememberCoroutineScope()` result to a class that outlives the composable.** Compose cancels `rememberCoroutineScope` scopes when the composable leaves the composition; any object still holding that scope will throw `ForgottenCoroutineScopeException` on its next `launch`.

Rules:
- Any class instantiated inside `remember { }` must own its `CoroutineScope` internally: `private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)`.
- `rememberCoroutineScope()` is for transient UI work only — event handlers, one-shot animations, button callbacks — never for objects stored in `remember`.
- Long-lived classes expose results as `StateFlow`/`Flow`; composables collect them with `collectAsState()`. They do not accept a caller-supplied scope.
- To audit: grep for `remember.*scope` or `scope.*remember` and confirm no `rememberCoroutineScope()` value is flowing into a constructor stored by `remember { }`.

Violation pattern (forbidden):
```kotlin
val scope = rememberCoroutineScope()
val manager = remember { SomeManager(scope) }  // scope will be cancelled on recomposition
```

Correct pattern:
```kotlin
// SomeManager.kt
class SomeManager(...) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}
// Composable
val manager = remember { SomeManager() }
```

### Uncaught coroutine Throwables kill the process on Android — guard long-lived scopes

An uncaught `Throwable` (notably `OutOfMemoryError`) escaping any coroutine reaches the platform default uncaught-exception handler. **On Android that handler kills the process ("app keeps stopping"); on desktop JVM it only prints** — so this class of crash never reproduces on desktop. Under heap pressure the OOM is thrown in whichever coroutine allocates next, not necessarily the one doing the heavy work, so per-call-site `catch(Throwable)` is not sufficient.

Rules:
- Every long-lived `CoroutineScope` that hosts user-path collectors or fire-and-forget launches must attach a `CoroutineExceptionHandler` (see `StelekitViewModel.scope`, `GraphLoader.parallelScope`). Surface errors as `fatalError` UI state where possible.
- Standing `collect { }` bodies and `stateIn` upstream chains on such scopes are the unguarded vectors — a repository flow's `catchDbError()` does not protect them.
- Regression tests: `StelekitViewModelCrashReproductionTest`, `PageNameIndexResilienceTest`, `LargeGraphWarmStartCrashTest` (8 030-page warm start with a recording default uncaught-exception handler).

### Graph-scale reads must be paginated, projected, or chunked — never O(graph)

Every DB write invalidates SQLDelight queries on the written table, so a standing collector of an unbounded query re-materializes its **entire result set per write burst**. During graph import/reconcile on an 8 000+ page graph this causes GC thrash (UI hang) and `OutOfMemoryError` (crash) on Android. **`PageRepository` therefore has no `getAllPages()` / unbounded `getUnloadedPages()` at all — the absence is compile-time enforced.** Do not add unbounded reads back to any repository interface.

Patterns, by consumer type:
- **Standing UI observers** (sidebar, etc.): bounded queries only — `getFavoritePages()` (`WHERE is_favorite = 1`), `getPages(limit, offset)`, `getPageByUuid` point lookups.
- **Standing whole-graph observers** (e.g. `PageNameIndex`): use a **projection** (`getPageNameEntries()` — name + is_journal only), plus `conflate()` + `distinctUntilChanged()` + debounce as backpressure, plus `Throwable` guards.
- **Bulk reconcile** (`GraphLoader.loadDirectory`): per-chunk `IN`-clause lookups — `getPagesByNames(chunk)` / `getJournalPagesByDates(chunk)` — never a full-table preload. `IN` lists chunked ≤500 (`SQLITE_MAX_VARIABLE_NUMBER` = 999 on Android API < 30).
- **Background indexing** (`GraphLoader.indexRemainingPages`): drain loop over `getUnloadedPages(limit, offset)` (`INDEX_BATCH_SIZE` = 100); offset advances past permanently-failing rows via an attempted-UUID set so the loop is guaranteed to terminate; `countUnloadedPages()` provides the O(1) progress denominator.
- **Whole-graph one-shots** (export, migration tooling, benchmarks, tests): `getAllPagesSnapshot()` — a suspend interface method that pages through `getPages(limit, offset)` in bounded batches (never a single unbounded query, never a reactive flow).
- Do not pin full-table snapshots in fields (the former `cachedAllPages` pattern is forbidden).

Regression tests: `LargeGraphWarmStartCrashTest` (asserts ≤100-row batches across a full 8 030-page warm start), `GraphLoaderIndexBatchingTest` (bounded drain + termination with permanently-failing pages), `QueryPlanAuditTest` (audits query plans for the bounded query set).

### Android Application.onCreate — catch Throwable, not Exception

`Application.onCreate()` must use `catch (e: Throwable)`, not `catch (e: Exception)`. Native library loading failures (`UnsatisfiedLinkError`, `NoClassDefFoundError`) are `Error` subclasses, not `Exception`. Catching only `Exception` lets them propagate uncaught and crash the app at startup before the UI is shown. See `SteleKitApplication.kt`.

### Repository Flow resilience — use `asDbFlowList` / `asDbFlowOrNull`, never raw `asFlow()`

When `GraphManager.shutdown()` or `switchGraph()` closes the database, any Compose `LaunchedEffect` still collecting a repository `Flow` will hit `IllegalStateException` on the closed driver and crash the main thread.

**The guard:** `catchDbError()` converts this to `Either.Left(DomainError.ReadFailed)` so the UI degrades gracefully instead of crashing.

**The enforcement:** `catchDbError()` is defined once in `repository/DbFlowExtensions.kt` (not copy-pasted per file). The preferred way to apply it is through the typed helpers that build it in automatically:

```kotlin
// ✓ Guard is structural — you cannot get asDbFlowList without catchDbError
queries.selectAllPages().asDbFlowList(PlatformDispatcher.DB) { it.toModel() }

// ✓ For manual chains that need mid-chain operators — guard must be explicit
queries.selectAllPages().asFlow().conflate().mapToList(DB).map { ... }.catchDbError()

// ✗ Raw asFlow() chain without catchDbError — will crash on DB close
queries.selectAllPages().asFlow().mapToList(DB).map { ... }
```

`flow { try/catch }` blocks that call `executeAsList()` / `executeAsOneOrNull()` directly already handle the exception inline — they do not need `catchDbError()`.

Regression tests: `UpgradeResilienceTest` (TC-UPGRADE-001 exercises every `Flow`-backed read across all repositories against a closed DB — any future method missing the guard will fail here), `RepositoryFlowResilienceTest`, `GraphManagerDatabaseLifecycleTest`.

### GitHub Actions — `workflow_call` propagates caller's `event_name`

When a workflow is called via `workflow_call`, `github.event_name` inside the called workflow reflects the **caller's** triggering event (e.g. `push`), not `workflow_call`. A job `if:` condition checking `github.event_name == 'workflow_call'` will always be false when called from a push-triggered parent. Remove the job-level `if:` entirely and rely on the workflow-level `on:` triggers instead.

### Cross-graph writes — one router, one lock, splice-only off-graph

`GraphManager` stays single-open: only one graph has a `RepositorySet`. Copying pages between graphs and sharing into a non-active graph therefore never opens a second database.

Rules:
- **All cross-graph writes go through `TargetWriterRouter`** (`merge/TargetWriterRouter.kt`) — one router for both page copies (`PageMergeService`) and shares (`JournalAppender`). Do not add a second class that chooses between the active and off-graph writers.
- **The router picks the writer at write time under `GraphWriteLock(target)`** (`db/GraphWriteLock.kt`): the active graph is written by `ActiveTargetWriter` (DB via `DatabaseWriteActor` + `GraphWriter`), an inactive one by `MarkdownTargetWriter` (markdown only; the next open reconciles it).
- **Lock order:** never hold one `GraphWriteLock` while acquiring another, and never `await` `GraphManager.awaitPendingMigration()` while holding one (the `switchGraph` init coroutine needs the lock to complete it). Readiness comes from the `GraphManager.readyGraph` pair, never from the registry's `activeGraphId`.
- **Never write markdown of the active graph behind `GraphWriter`.** Writing to the active graph's files bypasses its DB and the watcher's self-write suppression.
- **Off-graph writes only splice**: `MarkdownSplicer` inserts new lines into the original bytes and `RoundTripGuard` refuses (queued for shares, failed-with-retry for copies) any file where the splice would change an existing block. Never re-render an existing file.
- **Every merged block gets a remapped uuid and an explicit `id::`** (`UuidRemap`, SHA-256) plus `src-id::`. `LogseqPageSerializer` writes only keys already in `Block.properties`, so set `properties["id"]` before saving, and never insert a block whose uuid exists on another page (`INSERT OR REPLACE` would delete that page's block).
- **Scoped exception (owner-approved, ADR-006 / OD-H7): app-owned digest pages.** The app may replace a page's existing blocks ONLY through `OwnedPageWriter` (`merge/OwnedPageWriter.kt`, reached via `TargetWriterRouter.replaceOwnedPage`), and ONLY when the page is one the app created: block 0 carries `stelekit-owned:: true` and `stelekit-digest-hash::` equal to the `OwnedHash` of the page's current body blocks (`OwnedFileGuard`). The guard and the replace run in one `withWriter` block under `GraphWriteLock(target)`, and the replace still goes through `DatabaseWriteActor` + `GraphWriter`, never raw markdown. Refuse (`NotOwned` / `EditedByUser` / `Conflicted`) and write nothing when the marker is missing, the hash differs (the user edited it) or the file has conflict markers; an unchanged hash writes nothing. `DigestWriter` is the only caller. Every other page, and every off-graph target, keeps the splice-only rule above.
- **Copies never queue**; only shares use `ShareInbox`. Unwritable destinations are shown disabled with a reason (`TargetWriterCapabilities`), not hidden.

Regression tests: `TargetWriterContractSuite` (run against both writers), `CopyEditRecopyPropertyTest`, `MergePagePropertyTest`, `MergeRoundTripPropertyTest`, `GraphManagerSwitchLockStressTest`, `TargetWriterRouterInFlightSwitchTest`, `LargeGraphMergeTest`, `OffGraphReconcileRegressionTest`. Decisions: `project_plans/cross-graph-merge-share-target/decisions/ADR-001..004`.

### Background task scheduling — one port, fail-closed gate, lazy migration

Scheduled and one-shot background work goes through `BackgroundTaskScheduler` (`jobs/schedule/` in `commonMain`), with `WorkManagerTaskScheduler` (androidMain), `InProcessTaskScheduler` (Desktop) and `NoopTaskScheduler` (iOS/Web) as adapters. Consumers today: `git-sync` (`git/GitSyncTask.kt`) and `model-download` (`platform/ml/ModelDownloadTask.kt`); LFS shares `NetworkPolicy` but is not scheduled work.

Where things live: `TaskRegistry` (one per process, owned by `SteleKitApplication`), `TaskSettingsStore` (per graph, per kind, in `Settings`), `AppliedConfigLedger` (what was last applied, backs pause/resume), `SettingsTaskRunLog` (run records, Background and Foreground sources), `NetworkGate`, `ScheduleLateness` (the "Late" state), `KnownScopes` + `GraphRemovalTasks` (orphan reconcile), `ScheduleStartup` (androidMain, from `Application.onCreate`).

Rules:
- **`jobs.schedule` must not import `git`, `ui`, `db` or `merge`** (`JobsScheduleImportDirectionTest`). Consumer-specific behaviour goes in the consumer's `TaskSpec`/task, not the port.
- **Network policy is fail-closed.** `NetworkGate.evaluate` runs before `task.run`; `Unmetered` runs only when `isMetered == false`, so an unknown network skips. Never reuse an `?: false` default for metered. A skip is recorded in the run log, not treated as a failure.
- **`enabled` is periodic-only.** Explicit `runOnce` always runs; its network policy travels in the work input data, not the store.
- **Work names are fixed.** `git-sync` keeps `stelekit_git_sync_<graphId>` (shared with the clone-pause protocol); new kinds use `stelekit_task_<kind>_<hash(scope)>`. `GitSyncWorker` stays a thin worker with no registry or store dependency; it still evaluates the gate and writes one run record via `recordRun`.
- **Legacy `scheduled_sync_enabled` / `poll_interval_minutes` migrate lazily inside `TaskSettingsStore.read`** through `LegacyConfigSeed`. "Cannot read" is `Unavailable`, never "no remote", and writes no marker. Do not add an eager all-graphs migration.
- **Orphan cancel never acts on "unknown".** `KnownScopes` returns `Unknown` for an empty, unreadable or corrupt registry and nothing is cancelled; only `GraphManager.removeGraph` success writes a tombstone.
- **Register each new test class** in `AllBusinessTests` / `AllJvmTests` / `AllAndroidUnitTests` (explicit lists, guarded under Bazel); commonTest files also need a `kmp/src/commonTest/kotlin/BUILD.bazel` entry. Then run `scripts/kmp-module-tests-sync.py` (CI fails on drift): it moves businessTest classes whose module references form one chain out of `AllBusinessTests` into `//kmp/modules:<module>_business_tests` (listed in the generated `ModuleBusinessTests.kt`), does the same for jvmTest classes out of `AllJvmTests` into `<module>_jvm_tests` (`ModuleJvmTests.kt`), and gives unregistered commonTest classes a `<module>_tests` target. A new seam implementation must be constructed in a composition root or `WiringCompletenessTest` fails.
- Device behaviour (Doze, standby buckets, OEM killers, Keystore on a cold worker) cannot be tested in CI; see `project_plans/background-task-scheduling/implementation/owner-verification.md`.

Regression tests: `TaskSchedulerAndroidEntryPointTest`, `TaskSchedulerDesktopEntryPointTest`, `TaskRegistryBothRootsTest`, `WorkManagerSyncSchedulerUniqueWorkTest`, `NetworkGateTest`, `GraphRemovalTasksTest`, `TaskSettingsStoreMigrationTest`, `JitterPolicyPropertyTest`. Decisions: `project_plans/background-task-scheduling/decisions/ADR-001..006`.

### Table engine and sheet — pure engine, one commit one undo, flags off

The pipe-table editor is the `table` and `table.formula` packages (pure, no Compose, no `ui`/`db`/`repository` imports) plus the UI in `ui/components/sheet/` and `ui/components/Table*.kt`. Docs and decisions: `project_plans/table-sheet-editor/` (ADR-001..010).

Rules:
- **`table` must not import `table.formula`, `ui`, `db` or `repository`** (`TableEngineImportDirectionTest`, with planted-violation tests). Compose stays out of the engine; `TableEngine.editor()` is the one composition point.
- **One commit is one undo step, through `TableCommitter`** (sheet) or `LocalTableCommitAction` (inline). Every undo and redo must call `expectAdopt` on the `OwnCommitLedger` first; an unregistered undo reads as `Stale`. Commits are serialized (each joins its predecessor). Never write a table block's content around the committer or `BlockStateManager`.
- **Foreign-write sync is `TableSyncPolicy`** (`Echo`, `Stale`, `Adopt`, `Rebuild`, `Defer`, `ConflictKeepDraft`); it is keyed by content, never by DB or UI version (two different version spaces).
- **View state is session-only** (column widths, freeze, scroll, selection): nothing is written to the file or the DB; the file stays plain Logseq-compatible markdown. Serializer rewrites only dirty rows; untouched lines are byte for byte.
- **One gesture owner**: `TableGestureOwner` is the only pointer handler on a table; sheet and inline never both write one block (`LocalTableSheetOwner`). Do not add a second `pointerInput` for a gesture it already owns.
- **Shortcuts come from `TableShortcutMap`** (ADR-009: Alt+Enter line break, Shift+Enter commit up, Ctrl+Shift+Enter toggles the sheet). A new chord is added there and in `InlineShortcutParityTest`, not in a composable. Check it against the app's global chords and Chrome's zoom chords.
- **Flags `table_inline_edit_enabled` and `table_sheet_enabled` default off**; with both off `BlockItem` and `TableBlock` render exactly as before (`TableBlockLayoutTest`, `TableBlockFlagOffEquivalenceTest`, the baseline PNGs from `TableBaselineRenderTest`). Links in cells open only `http`, `https` and `mailto`; paste and parse stop at 10 000 cells.
- **Owner-gated, never claimed from a headless run:** Pixel_Fold touch/IME/rotation, Wasm clipboard and IME, TalkBack/NVDA/VoiceOver, Logseq fixtures. Each is listed in `project_plans/table-sheet-editor/implementation/owner-queue.md`; a default flip needs those first.
- Phone layout: render with `TablePhoneRenderTest` and open the PNGs; the IME is a placeholder there (no real insets under Robolectric).

### Android debugging — persisted logs, no logcat

The owner cannot run `adb logcat` (it crashes their Linux machine). Diagnose from what the app persists: `filesDir/logs/current.log`, `previous.log`, `last-crash.txt` (`AndroidFileLogSink`, `AndroidCrashRecorder`, wired in `SteleKitApplication.installPersistentLogging`). On next launch `PreviousSessionLog` replays the crash, the previous session's tail, and Android's recorded exit reason (OOM / ANR / native crash, API 30+) into the in-app Logs screen.

- Log through `Logger`, not `android.util.Log`, so output reaches the persisted sink.
- Reproduce on the `Pixel_Fold` AVD before theorizing: `~/Android/Sdk/emulator/emulator -avd Pixel_Fold -no-window -no-audio -no-snapshot`. Worktrees have no `local.properties`, so `export ANDROID_HOME=$HOME/Android/Sdk` first. Run one class with `bazel test //kmp/src/androidInstrumentedTest/kotlin:kmp_instrumented_tests --config=android-device --test_env=INSTRUMENT_CLASS=<fqcn>`, then `adb emu kill`.
- A screen that reads the DB needs both a JVM Compose test over real SQLDelight (`ui/library/LibraryScreenTest`) and an on-device test on the Android driver (none for the Library yet; the Assets-era `AssetBrowserE2ETest` was retired with the screen).
- Voice: a blank STT transcript must never reach the LLM (`VoiceCaptureViewModel`). There is no on-device LLM pre-warm — `MlKitLlmFormatterProvider.checkEligible()` only queries status — so "Running on-device inference (0 chars input)" in a log means an empty transcript was sent.

## Testing Infrastructure

See `kmp/TESTING_README.md` for the exploratory/performance testing guide (jank detection,
profiling, SLO alerts). Test source sets:
- `commonTest` — shared utilities, and the default home for any test that only touches
  `commonMain` code (pure functions, domain models, parsers) — see kotest guidance below
- `businessTest` — business logic without UI (depends on `commonTest`)
- `jvmTest` — JVM UI + integration tests (uses Roborazzi for screenshot tests; also runs
  everything in `businessTest`)
- `androidUnitTest` — Android local unit tests (Robolectric)
- `iosTest` — iOS-target tests; with `commonTest` they are one Kotlin/Native binary, `//kmp/ios:kmp_tests` (macOS only). `bazel test` cannot run it; CI (`ci-ios.yml`, job `ios-tests`) builds it with `--config=ios-x64` and runs it on a simulator via `scripts/ci/run-ios-tests.sh`. See `docs/adr/ADR-021-ios-bazel-feasibility.md`
- `wasmJsTest` — Web (WASM/JS) tests, only compiled when `-PenableJs=true`

### Wiring and test-hygiene gates (businessTest, run under Bazel)

- `WiringCompletenessTest`: every implementation of a seam interface (`WiringAudit.SEAMS`) must be constructed (`Name(`) in a composition root (`WiringRoots`), or be listed in `kmp/src/businessTest/resources/wiring-allowlist.txt`. **A PR that wires or deletes a listed class deletes its allowlist line** (a constructed class that is still listed fails as stale). Entries expire 90 days after their date, two renewals max; `scripts/ci/reachability-baseline.txt` is the separate name-based scan input (the reachability step of the `Quick checks` CI job) and shrinks in the same PR.
- A new wired seam also adds a `wiring-catalog.txt` line (`Seam  EntryPointTest  effect:<label>`); the entry-point test drives `WiredAppFixture`/`DesktopWiredAppFixture` and calls `ObservableEffect.assert("<label>") { ... }` about runtime state.
- A new screen adds its name to `first-open-screens.txt` and to `FIRST_OPEN_SCREENS` in `androidApp/.../FirstOpenSmokeTest.kt`.
- `TestPlacementAuditTest` / `TestHygieneAuditTest`: a `jvmTest` file importing `androidx.compose.ui.test` needs `// jvmTest-reason: <pixels|desktop-only>`; no new `Thread.sleep`, `GlobalScope`, uncancelled `Dispatchers.IO` scope or real-clock `delay`. Existing offenders are in `test-placement-baseline.txt` / `test-hygiene-baseline.txt`, which may only shrink (a fixed file must be removed from the baseline).
- Sources for these gates are bundled as Bazel resources by `//kmp/src/businessTest/kotlin:wiring_*_as_resources`; a new source set that must be audited needs a `filegroup` there.

### Testing best practices

- **A Compose-behavior test (dialog gating, text/content assertions, click handlers) that doesn't
  need true pixel rendering belongs in `androidUnitTest` (Robolectric, `bazel test
  //kmp/src/androidUnitTest/kotlin:android_unit_tests --config=android`), not `jvmTest`.** Robolectric runs headless — no X11 display, no Xvfb —
  so these tests give real signal on any machine, including one with no display at all. Reserve
  `jvmTest` for what actually needs a real renderer: Roborazzi screenshot tests and
  desktop-platform-specific code. See `NewGraphFlowTest.kt` / `AddGraphAppOwnedTest.kt` for the
  pattern. Always run `scripts/jvm-display-check.sh` (see the command table above)
  before treating a `jvmTest` UI-test failure as real — check display availability, don't guess
  it from the session type.
- **Test pure logic in `commonMain`/`commonTest`, not per-platform.** If a function doesn't
  touch a platform API, it belongs in `commonMain` with its test in `commonTest` — one test
  run covers JVM, Android, iOS, and wasmJs simultaneously instead of four copies drifting
  apart. `HostReconciliation.kt` / `HostReconciliationTest.kt` is the reference example.
- **Prefer property-based tests over enumerating examples** for pure functions with a large or
  structured input space (parsers, classifiers, encoders, anything with an equality/symmetry
  invariant). `kotest-property` is on the classpath in `commonTest` — use `Arb`/`checkAll`
  (wrapped in `runTest { }` from `kotlinx-coroutines-test`) to assert invariants across many
  generated inputs rather than a fixed example table. Keep a handful of example-based `@Test`s
  alongside for the obvious/named cases — property tests are for edge cases you wouldn't think
  to enumerate, not a replacement for readable baseline coverage.
- **`kotest-assertions-core` and `kotest-property` are plain KMP libraries, not the Kotest Spec
  runner.** They're used from ordinary `kotlin.test`-annotated `@Test` functions (no
  `StringSpec`/`FunSpec`, no Kotest plugin, no KSP) — this project deliberately did not
  adopt the Kotest test framework/runner because its wasmJs support is feature-limited
  (annotation-based config doesn't work there) and JUnit5 (`kotlin.test`) already covers every
  target this project builds for.
- **Root-cause failing tests before loosening assertions.** A flaky or failing test is a signal,
  not an obstacle — see the "No fix without root cause" rule; don't add tolerances, retries, or
  `@Ignore` to make a red test green without first stating why it's red.
- **Regression tests for structural invariants** (e.g. the SQLDelight/`MigrationRunner` sync
  check, the `@DirectSqlWrite` write-gating enforcement, the bounded-read audits) belong in
  `businessTest` or `jvmTest` next to the mechanism they guard — see the existing examples
  referenced throughout this file's architecture sections above.

### UI work: look at it on a phone and on the web before calling it done

Reading Compose code is not seeing it. For any change under `ui/` (the sketch editor especially), render it at phone size and **open the PNG** (`Read` shows images) before claiming the layout works, then check the web build. A phone-only bug that desktop never shows has already cost a release: touch targets were sized in screen pixels instead of dp.

- **Phone render (headless, no display, no device).** A Robolectric + Roborazzi test in `androidUnitTest` mounts the real host at a phone size and captures PNGs. The reference is `ui/sketch/v2/PhoneMenuEntryTest.kt`:
  `@RunWith(RobolectricTestRunner::class)`, `@GraphicsMode(GraphicsMode.Mode.NATIVE)`, `@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")`, then `rule.onRoot().captureRoboImage("<name>.png")` after each step (open the menu, switch the tab). **Without `GraphicsMode.NATIVE` the image is a semantic-tree debug dump, not pixels.**
  ```bash
  export ANDROID_HOME=$HOME/Android/Sdk   # worktrees have no local.properties
  scripts/screenshots.sh record android
  # images: kmp/src/androidUnitTest/snapshots/images/*.png
  ```
  **Every captured image is also a reference**, committed under `kmp/src/androidUnitTest/snapshots/images/` and compared on each `bazel test //kmp/src/androidUnitTest/kotlin:android_unit_tests`. A mismatch leaves `<name>_compare.png` in the target's test outputs (the CI artifact `bazel-android-unit-test-logs`). After an intended UI change, or when adding a capture, run `scripts/screenshots.sh record`, open the changed PNGs and commit them. A capture must not depend on the clock, leftover logs or a running animation.
  Register a new class in `AllAndroidUnitTests.kt`; `bazel test` runs only the listed classes; `AllAndroidUnitTestsCompletenessTest` catches a missing one.
- **Touch behaviour needs the emulator.** The headless render shows layout, not hit areas or gestures. Use the `Pixel_Fold` AVD (see "Android debugging"). Tool code must size touch targets in dp: `ToolContext.pxPerDp` carries the density, and hit tolerances come from `ToolContext.hitTolerancePx(touch)`, never a bare pixel constant.
- **Web.** `scripts/serve-web.sh` serves the app on port 8765; open it with the Chrome tools, resize the window to a phone width (about 390 px) and to desktop width, and screenshot both. The browser tests run from `//kmp:web_test_bundle` (above). Desktop: `./dev.sh` (or the `stelekit-ui` skill).
- Check at least: the narrow phone width, a long label or title, the large-font setting, and that every tool and panel is reachable without a keyboard.

### Owner approval of UI/UX: send renders

The owner approves from a phone, without running the app. When a change needs that approval (new layout, competing variants, visible restyle):

1. Copy `kmp/src/androidUnitTest/kotlin/dev/stapler/stelekit/review/LongPageReviewRenderTest.kt`, mount the screen, and capture `<set>__<label>-<description>__<condition>.png` per variant (`A-current`, `B-compact`; for before/after use `A-before`, `B-after`; condition `light`/`dark` when colour matters). Register it in `AllAndroidUnitTests`.
2. `export ANDROID_HOME=$HOME/Android/Sdk; scripts/ui-review.sh <TestClass> [--columns 2]` prints the image paths (needs Pillow). The default is one image per option, which is what the owner can read on a phone; `--columns 2` makes a side-by-side sheet.
3. Open every image yourself, then send each option as its own file in the session (`SendUserFile` when available) and ask for a choice by label. Say what stills cannot show: touch targets, gestures, IME, motion.
4. Record the answer and date where the decision lives (the feature's `project_plans/` doc, else the PR body).

Review sheets are scratch in `~/.cache/stelekit-ui-review/`, never committed: the test captures only under `scripts/ui-review.sh`, so rejected options never become goldens. Once a look is approved and worth guarding, add an ordinary golden capture for that one.

## Release Process

Releases are managed by [Release Please](https://github.com/googleapis/release-please) (`.github/workflows/release.yml`), driven by Conventional Commits on `main`. There is no manual version bump — `version.txt` and `CHANGELOG.md` are only ever edited by the bot.

1. **Every push to `main`** runs the `release-please` job, which opens or updates a single standing PR titled `chore(main): release X.Y.Z` (find it with `gh pr list --search "head:release-please"`). It aggregates every `fix:`/`feat:` commit since the last release into `CHANGELOG.md`, bumps `version.txt`, and computes the next semver bump from the commit types (`fix:` → patch, `feat:` → minor, `!`/`BREAKING CHANGE:` → major).
2. **This PR is docs/config-only** (`version.txt`, `CHANGELOG.md`, `.release-please-manifest.json`) — it never contains source changes, so it does not need the adversarial code-review gate; the source changes it summarizes were already reviewed in their own commits/PRs.
3. **Merging that PR is what cuts the release.** On merge, `release-please` sets `release_created=true` and the same workflow run builds and publishes: Android release APK, Desktop (Linux/Windows/macOS) distributables, a GitHub Release tagged `vX.Y.Z`, the Homebrew formula, and the F-Droid index.
4. **The website redeploys independently of releases.** `.github/workflows/pages.yml` triggers on every push to `main` (not just release merges) and rebuilds/deploys the wasmJs web app via `bazel build //kmp:web_app --define=git_commit=<sha>` — the web build's version string is whatever is currently committed in `version.txt`. This means a plain push to `main` (before any release PR is merged) already ships the latest web app under the previous version number.
5. **To force an immediate release without waiting for a release-please PR merge**, use `workflow_dispatch` on `release.yml` with an explicit `version` input (e.g. `v1.2.3`) — this skips Release Please and builds/publishes immediately: `gh workflow run release.yml -f version=v1.2.3`.
6. **App version at runtime**: committed `version.txt` (local/dev builds and the web deploy), or the release tag via `--define=app_version=X.Y.Z` (Android) / `--version` (desktop packaging, which sets `-Dapp.version`; `DeviceInfo.jvm.kt` reads it); `"dev"` is the fallback. wasmJs has no runtime system-property equivalent, so the version is baked in at compile time into a generated `WASM_APP_VERSION` constant (`//kmp:wasm_version_info`) consumed by `DeviceInfo.js.kt`.

## Key Files

| File | Role |
|------|------|
| `MODULE.bazel`, `kmp/BUILD.bazel` | All dependencies, targets, codegen |
| `kmp/src/commonMain/.../ui/App.kt` | Root Compose composable, screen routing |
| `kmp/src/commonMain/.../ui/AppState.kt` | Global app state model |
| `kmp/src/commonMain/.../db/GraphManager.kt` | Multi-graph lifecycle |
| `kmp/src/commonMain/.../db/GraphLoader.kt` | File import and markdown parsing |
| `kmp/src/commonMain/.../db/GraphWriter.kt` | File export and conflict detection |
| `kmp/src/commonMain/.../model/Models.kt` | Page, Block, Property data classes with built-in validation |
| `kmp/src/commonMain/.../repository/RepositoryFactory.kt` | Backend abstraction |
| `kmp/src/commonMain/.../repository/DbFlowExtensions.kt` | `catchDbError`, `asDbFlowList`, `asDbFlowOrNull` — shared closed-DB guard helpers |
| `kmp/src/jvmMain/.../desktop/Main.kt` | Desktop entry point |
| `kmp/src/commonMain/sqldelight/.../SteleDatabase.sq` | SQLDelight schema |
