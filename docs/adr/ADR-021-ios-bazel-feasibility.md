# ADR-021: iOS (Kotlin/Native) under Bazel

**Date**: 2026-12-09
**Status**: Accepted with results (2026-12-11). The owner chose full Bazel builds, so option D was built without option A first; it supersedes the recommendation below.
**Context**: bazel-full-ci-migration, remaining Gradle-only items

Evidence labels: **VERIFIED** = opened or ran it (source cited). **INFERRED** = reasoned from verified facts. **UNVERIFIED** = needs the spike.

## Results (2026-12-11)

`//kmp/ios` builds the iOS targets Gradle declares (`--config=ios-sim`, `ios-device`, `ios-x64`) with option D, `kitterion/rules_kotlin_native` pinned by commit and sha256, and `.github/workflows/ci-ios.yml` runs all three instead of the Gradle JVM compile, then builds `iosApp` against each with `xcodebuild` (unsigned). The table below is the first, simulator-only run.

| Stage | Target | Result |
|---|---|---|
| Swift shims and cinterop | `//kmp/ios:PingShim_cinterop`, `:FoundationModelsShim_cinterop` | Passes |
| `commonMain` + `iosMain` klib | `//kmp/ios:kmp_klib` | Passes |
| Static framework link | `//kmp/ios:kmp_framework` | Passes, 38 min on a cold cache |

VERIFIED, [run 48776762269](https://github.com/tstapler/stelekit/actions/runs/48776762269): the framework binary is 267 MB, `lipo` reports `arm64`, its load commands say `platform 7` (iOS simulator), and `kmp.h` exports `IosOnDeviceLlmProvider` from `iosMain`.

Dependency klibs are pinned per target in `third_party/kmp_klibs/ios_*.lock.json`, written by `resolve_lock.py` from `ios.deps.json`. The first simulator lock came from a Gradle task, and the resolver reproduced it byte for byte.

What it took:

| Failure | Fix |
|---|---|
| `Error in fail: This rule has been removed from Bazel` in `nlohmann_json`, a `rules_swift` dependency | override to `3.12.0.bcr.1` |
| cinterop: `It seems that library is using clang modules` | `-fmodules` |
| cinterop with `-fmodules`: intermittent `NullPointerException` | a module cache per action (it stopped; the cause is INFERRED) |
| `NoClassDefFoundError: com/intellij/psi/PsiElement` | the embeddable Compose and serialization plugins |
| `OutOfMemoryError: Java heap space` linking with 5 GB on the 7 GB arm64 runner ([run 48764390235](https://github.com/tstapler/stelekit/actions/runs/48764390235)) | `macos-26-intel` (14 GB) with a 10 GB heap |

`iosMain` had never been compiled, so it also needed API fixes and missing `actual` declarations. Several of those are stubs.

### Not covered

- Nothing runs: the app is never launched. A green job means the code compiles and links.
- `kmp/src/iosTest` and `commonTest` build as `//kmp/ios:kmp_tests` (`kt_native_test`, one module with the main sources because the ruleset has no friend option). `bazel test` cannot run the `.kexe`, so the `ios-tests` job in `ci-ios.yml` builds it with `--config=ios-x64` and runs it with `scripts/ci/run-ios-tests.sh` (`xcrun simctl spawn`). `kotlin.test` ships in the Kotlin/Native stdlib; the other test klibs are the `test_artifacts` of the iOS locks. Only the Intel simulator runs; the status of the first runs is in the PR that added it (#845).
- Only debug-less `fastbuild` is built. `-c dbg` (Kotlin debug info, assertions) and `-c opt` (`Release`, archiving) are untried.
- The framework is static, and was not compared with a Gradle build.
- Compose resource files are copied into the app bundle by `iosApp/build-kmp.sh`, not carried by the framework. Nothing has read them at run time.
- Stubs: `GitManager` returns not supported; `PlatformFileOpener` and `PlatformBottomBar` do nothing; `ResourceLoader` returns null.
- The database directory reported as `"."` is not where `NativeSqliteDriver` stores databases, so changing a graph's path would not move its database (INFERRED from the code).
- The Keychain store ignores the `SecItemAdd` status.
- The three Gradle-only benchmark files (`kmp/modules_manifest.bzl`) are no longer compiled on pull requests.

The sections below are the research as written on 2026-12-09, before any iOS build.

## Context

`MODULE.bazel:4` says iOS stays Gradle-only until rules_kotlin supports Kotlin/Native. Gradle declares `iosX64`, `iosArm64`, `iosSimulatorArm64` with a `kmp` framework and two cinterops (`PingShim`, `FoundationModelsShim`) (`kmp/build.gradle.kts:53-55,67-86`). `iosMain` has 54 `.kt` files; `commonMain` has 1734 (VERIFIED, `find | wc -l`).

**Finding that changes the question (VERIFIED, `.github/workflows/ci-ios.yml`):** the "iOS Framework Link Check" job runs only `./gradlew :kmp:compileKotlinJvm` on `macos-latest`. It never compiles or links any iOS target. Its comments say full iOS compilation is blocked by Gradle #17559 and by a Compose Multiplatform 1.7.x klib vs Kotlin 2.3.x K2 mismatch. The repo now uses Kotlin 2.4.10 and Compose 1.10.3 (`settings.gradle.kts:13,18`), so the CMP half of that comment is probably stale (INFERRED; UNVERIFIED that `compileKotlinIosSimulatorArm64` passes today). So there is no working iOS build to port: any Bazel path would be a first real iOS build, not a migration.

## Facts

| Fact | Status | Source |
|---|---|---|
| rules_kotlin has no Kotlin/Native rules. Umbrella issue #1682 (open, updated 2026-10-03) holds a prototype (`kt_native_library`, `kt_native_binary`, hermetic klib, sandboxed link with a pre-fetched LLVM/sysroot bundle). Its author calls it a prototype with shortcuts, and the API shape is undecided. Of the earlier threads, #567 (roadmap), #1466 (roadmap outline) and #1481 (Build Tools API plan) are still open; PRs #1347 (JavaScript re-enable) and #1351 (native toolchain) were closed unmerged. | VERIFIED (`gh issue view 1682`, `gh api` per issue) | https://github.com/bazel-contrib/rules_kotlin/issues/1682 |
| The prototype is on a fork branch (`cgruber/rules_kotlin@kotlin_native`, last commit 2026-06-04); the macOS link uses the host Xcode SDK. It targets K/N 2.3.21; this repo uses 2.4.10. cinterop is planned (phase P4, a `kt_native_cinterop` rule, not built) and Apple frameworks/xcframeworks come "later" (P3). | VERIFIED branch date (`gh api`) and issue body, sections 2, 4b and 5 | https://github.com/cgruber/rules_kotlin/tree/kotlin_native |
| `kitterion/rules_kotlin_native`: community rules, bzlmod only, 3 stars, self-described "rough state". The README documents `kt_native_library`, `kt_native_binary`, `kt_native_import` (prebuilt klib), `kt_native_cinterop` (`.def` plus `cc_library`/`swift_library`/`objc_library` deps) and `kt_native_static_framework` (an Apple framework that Swift or ObjC rules can depend on). It pins K/N 2.0.21 to 2.4.10 downloads, including iOS targets on a macOS arm64 host, and builds with Bazel 9.2.0 against rules_kotlin 2.4.0. It has no iOS example. | VERIFIED (README, `.bazelversion`, `MODULE.bazel`, `versions.bzl` at `b2557c4` via `gh api`); nothing was built | https://github.com/kitterion/rules_kotlin_native |
| The Kotlin docs say iOS binaries need a macOS host. Linux and Windows can make Apple `.klib`s only when there is no cinterop. This repo has cinterop. | VERIFIED (fetched) | https://kotlinlang.org/docs/native-target-support.html |
| rules_apple (5.4.0, 2026-10-30) provides importers for prebuilt binaries (`apple_static_framework_import` for a `.framework`, `apple_static_xcframework_import` for an `.xcframework`) and iOS app rules; `apple_static_xcframework` builds an xcframework rather than importing one. No documented bridge from a K/N-built framework exists. | VERIFIED rule names (`apple/apple.bzl` via `gh api`); bridge claim UNVERIFIED | https://github.com/bazelbuild/rules_apple |
| Dependency resolution for K/N klib variants is not ready in rules_jvm_external. The Gradle resolver (#1357, merged 2025-06-23) has "basic support for KMP artifacts" and defaults to the JVM variant; #1682 says it can select platform variants, while its author's comment there describes requesting extra platforms and importing klibs as unfinished work. | VERIFIED (#1357 description, #1682 body and comments); not tried | https://github.com/bazel-contrib/rules_jvm_external/pull/1357 |
| Precedent in this repo: Kotlin/Wasm bypasses rules_kotlin. `third_party/rules_kotlin_wasm/defs.bzl` runs the Kotlin compiler jar (`K2JSCompiler`) as a plain action. Klib inputs are pinned by a lock file produced by a Gradle task (`dumpWasmJsKlibLock`, 116 artifacts in `third_party/kmp_klibs/wasmjs.lock.json`) and fetched by `third_party/kmp_klibs/extensions.bzl`. | VERIFIED (files opened) | `third_party/rules_kotlin_wasm/defs.bzl:1-60`, `third_party/kmp_klibs/extensions.bzl` |

## Options

Cost classes are weighted agent cost (output tokens cost more than input; cached reads least). S = one agent wave, no owner blockers. M = a few waves. L = several waves plus a recurring macOS CI cost.

| # | Option | Cost class | Notes |
|---|---|---|---|
| A | Stay on Gradle; fix the CI gap only (make `ci-ios.yml` really run `linkDebugFrameworkIosSimulatorArm64`) | S to M | No Bazel work. Gives the first real iOS signal. Needs two things first: a way past Gradle #17559 (still open), which `ci-ios.yml` and `iosApp/README.md` say blocks `compileKotlinIos*`, and an `xcodebuild` step that builds the `PingShim` and `FoundationModelsShim` frameworks before cinterop runs. |
| B | Spike: `genrule`/`sh` action on a macOS runner that calls Gradle for the framework and exposes it to Bazel as an import (`apple_dynamic_framework_import`, since the framework is dynamic, or a plain file target) | S to M | Bazel only orchestrates. No hermeticity or caching gain, so it is cosmetic. |
| C | Wasm-style wrapper: run `konanc` (K/N 2.4.10 distribution) as plain actions: klib compile of commonMain+iosMain, cinterop, framework link. Klibs come from a Gradle-generated lock (`dumpIosKlibLock`), as for wasm | L | Closest to repo precedent. Needs a macOS execution platform. Needs K/N's LLVM/sysroot bundle pre-fetched hermetically (the exact problem #1682 describes) and Xcode SDK on the host. |
| D | Adopt `kitterion` rules (library, cinterop, static framework, klib import), plus our klib lock | M to L, high variance | Covers most of what C would write, and `kt_native_cinterop` takes `swift_library` deps, so the shims might not need `xcodebuild` (INFERRED). Small, rough-state project; static frameworks only, while Gradle's `binaries.framework` here is dynamic by default; compatibility with this repo's Bazel 9.3.3, patched rules_kotlin and Compose plugin is UNVERIFIED. The `cgruber` fork is the weaker base: no cinterop or framework rule yet. |
| E | Wait for rules_kotlin #1682 to land | S now, unbounded wait | Native is phase 1 there, so upstream may arrive before C is worth building (INFERRED). |

## Risks and blockers

1. **macOS host is mandatory** (VERIFIED, Kotlin docs). Bazel runs on `macos-latest` at the 10x minute multiplier noted in `ci-ios.yml`. Linux cannot link Apple binaries, and cinterop rules out building even the klibs there.
2. **No current green iOS baseline** (VERIFIED). Without it, a Bazel build cannot be diffed against Gradle output, the method the wasm plan used.
3. **Cinterop to Xcode-built shim frameworks.** `kmp/build.gradle.kts:75-84` passes `-F` search paths under `iosApp/build/DerivedData/` to both cinterops (the `.def` files carry no path), and a manual `xcodebuild` step has to fill them (`iosApp/README.md`). That makes the build order non-hermetic and would need a `rules_swift`/`rules_apple` target or an `xcodebuild` step first.
4. **Klib closure.** Compose Multiplatform, Coil, Ktor-darwin, SQLDelight native-driver, Kable, ktoml, arrow, and others must resolve to iOS klib variants (`iosArm64`, `iosSimulatorArm64`; `iosX64` is declared too). Kotlin-version agreement between klibs and the compiler (2.4.10) is UNVERIFIED. Wasm needed a 116-artifact lock; iOS would be similar or larger, times two or three targets.
5. **K/N toolchain download** (LLVM and sysroot, hundreds of MB, downloaded on first run) conflicts with Bazel's hermetic rules; #1682 had to pre-stage it (VERIFIED).
6. **Verification ceiling.** CI can compile and link; it cannot prove runtime behavior (simulator tests need a macOS runner; device behavior needs the owner).
7. **Compose compiler plugin and serialization plugin** must run under K/N as they do under the wasm wrapper (`defs.bzl` `_PLUGINS`): INFERRED to work, UNVERIFIED.

## Decision (recommendation)

1. **Do not migrate iOS to Bazel now.** Cost is class M to L, value is low (iOS has no real build to speed up or cache, the job needs macOS regardless), and upstream native support is moving (#1682).
2. **Do option A first** (separate change): make `ci-ios.yml` run the real framework link on Kotlin 2.4.10 / CMP 1.10.3, to learn whether it passes. Everything else depends on this result.
3. **Run the spike below** only if A is green and the owner wants Bazel parity. Try D first, because it already has cinterop and framework rules; fall back to C (reusing D's pinned K/N download tables) if D cannot build this repo's klibs. If #1682 has landed by then, reassess toward E.

## Spike plan (after A is green; each step has a pass/fail gate)

| Step | Work | Gate |
|---|---|---|
| S1 | On a macOS runner, run `konanc` 2.4.10 by hand against Gradle's recorded compiler arguments and klib inputs for `iosSimulatorArm64` (the method of `project_plans/rules-kotlin-wasm-kmp/research/W0-S1-results.md`) | Same klib and framework as Gradle, no Gradle process involved |
| S2 | Build both shim frameworks as Bazel inputs (`swift_library`, else wrap the `xcodebuild` step) and run `kt_native_cinterop` on them, `PingShim` first | Both cinterop klibs build from a clean checkout with no manual step |
| S3 | Add `dumpIosKlibLock` and a `kmp_klibs` iOS repo; build the common+ios klib with `kt_native_library` and `kt_native_import` against the S2 klibs (`iosMain` imports `shim.foundationmodels`) | `bazel build` of the klib passes with network off after fetch |
| S4 | Link with `kt_native_static_framework`, comparing against a Gradle build set to `isStatic = true` | Framework exports the same symbols as Gradle (`nm`/header diff) |
| S5 | Parallel CI job on macOS, Gradle job kept; compare outputs | Green for several runs; only then consider removing the Gradle call |

Abort the spike if S1 fails or S3 needs a patched compiler. If only D's rules fail at S2 to S4, redo that step as C.

## Not verified here

No iOS or Bazel build was run for this ADR (docs only). Whether the Gradle iOS link works today, whether `kitterion`'s rules build any part of this repo, and the true iOS klib-closure size are all open.
