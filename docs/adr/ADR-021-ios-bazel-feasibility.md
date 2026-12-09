# ADR-021: iOS (Kotlin/Native) under Bazel: do not migrate yet; run a bounded spike

**Date**: 2026-12-09
**Status**: Proposed (research only, no build changes)
**Context**: bazel-full-ci-migration, remaining Gradle-only items

Evidence labels: **VERIFIED** = opened or ran it (source cited). **INFERRED** = reasoned from verified facts. **UNVERIFIED** = needs the spike.

## Context

`MODULE.bazel:4` says iOS stays Gradle-only until rules_kotlin supports Kotlin/Native. Gradle declares `iosX64`, `iosArm64`, `iosSimulatorArm64` with a `kmp` framework and two cinterops (`PingShim`, `FoundationModelsShim`) (`kmp/build.gradle.kts:53-55,67-86`). `iosMain` has 56 `.kt` files; `commonMain` has 1734 (VERIFIED, `find | wc -l`).

**Finding that changes the question (VERIFIED, `.github/workflows/ci-ios.yml`):** the "iOS Framework Link Check" job runs only `./gradlew :kmp:compileKotlinJvm` on `macos-latest`. It never compiles or links any iOS target. Its comments say full iOS compilation is blocked by Gradle #17559 and by a Compose Multiplatform 1.7.x klib vs Kotlin 2.3.x K2 mismatch. The repo now uses Kotlin 2.4.10 and Compose 1.10.3 (`settings.gradle.kts:13,18`), so the CMP half of that comment is probably stale (INFERRED; UNVERIFIED that `compileKotlinIosSimulatorArm64` passes today). So there is no working iOS build to port: any Bazel path would be a first real iOS build, not a migration.

## Facts

| Fact | Status | Source |
|---|---|---|
| rules_kotlin has no Kotlin/Native rules. Umbrella issue #1682 (open, updated 2026-10-03) holds a prototype (`kt_native_library`, `kt_native_binary`, hermetic klib, sandboxed link with a pre-fetched LLVM/sysroot bundle). Its author calls it a prototype with shortcuts, and the API shape is undecided. Earlier attempts (#567, #1347, #1351, #1466, #1481) did not land. | VERIFIED (`gh issue view 1682`) | https://github.com/bazel-contrib/rules_kotlin/issues/1682 |
| The prototype is on a fork branch (`cgruber/rules_kotlin@kotlin_native`, last commit 2026-06-04); the issue says the macOS link uses the host Xcode SDK. It targets K/N 2.3.21; this repo uses 2.4.10. No iOS framework output or cinterop is mentioned. | VERIFIED branch date (`gh api`); iOS/cinterop absence INFERRED from the issue text | https://github.com/cgruber/rules_kotlin/tree/kotlin_native |
| `kitterion/rules_kotlin_native`: community rules, `kt_native_library` and `kt_native_binary`, bzlmod only, 3 stars, self-described "rough state", pre-declares downloads for K/N 2.0.21 to 2.4.10 (so 2.4.10 is available), Linux and macOS. No framework or cinterop rule listed. | VERIFIED (README via `gh api`) | https://github.com/kitterion/rules_kotlin_native |
| The Kotlin docs say iOS binaries need a macOS host. Linux and Windows can make Apple `.klib`s only when there is no cinterop. This repo has cinterop. | VERIFIED (fetched) | https://kotlinlang.org/docs/native-target-support.html |
| rules_apple (5.4.0, 2026-10-30) provides `apple_static_framework_import`, `apple_static_xcframework`, and iOS app rules. No documented bridge from a K/N-built framework exists, but wrapping a prebuilt `.framework` is the intended import path. | VERIFIED release (`gh api`); bridge claim from search results, UNVERIFIED | https://github.com/bazelbuild/rules_apple |
| Dependency resolution for KMP klib variants is unresolved in rules_jvm_external. The Gradle resolver (#1357) defaults to JVM, and the platform-variant idea is only a proposal. | VERIFIED (#1682 comments) | https://github.com/bazel-contrib/rules_jvm_external/pull/1357 |
| Precedent in this repo: Kotlin/Wasm bypasses rules_kotlin. `third_party/rules_kotlin_wasm/defs.bzl` runs the Kotlin compiler jar (`K2JSCompiler`) as a plain action. Klib inputs are pinned by a lock file produced by a Gradle task (`dumpWasmJsKlibLock`, 116 artifacts in `third_party/kmp_klibs/wasmjs.lock.json`) and fetched by `third_party/kmp_klibs/extensions.bzl`. | VERIFIED (files opened) | `third_party/rules_kotlin_wasm/defs.bzl:1-60`, `third_party/kmp_klibs/extensions.bzl` |

## Options

Cost classes are weighted agent cost (output tokens cost more than input; cached reads least). S = one agent wave, no owner blockers. L = several waves plus a recurring macOS CI cost.

| # | Option | Cost class | Notes |
|---|---|---|---|
| A | Stay on Gradle; fix the CI gap only (make `ci-ios.yml` really run `linkDebugFrameworkIosSimulatorArm64`) | S | No Bazel work. Gives the first real iOS signal. |
| B | Spike: `genrule`/`sh` action on a macOS runner that calls Gradle for the framework and exposes it to Bazel as an import (`apple_static_framework_import` or a plain file target) | S to M | Bazel only orchestrates. No hermeticity or caching gain, so it is cosmetic. |
| C | Wasm-style wrapper: run `konanc` (K/N 2.4.10 distribution) as plain actions: klib compile of commonMain+iosMain, cinterop, framework link. Klibs come from a Gradle-generated lock (`dumpIosKlibLock`), as for wasm | L | Closest to repo precedent. Needs a macOS execution platform. Needs K/N's LLVM/sysroot bundle pre-fetched hermetically (the exact problem #1682 describes) and Xcode SDK on the host. |
| D | Adopt `cgruber` fork or `kitterion` rules for the klib/binary part, plus our lock, plus our cinterop/framework glue | L, high variance | Both lack framework output and cinterop (INFERRED). Fork dependence on an unlanded prototype. |
| E | Wait for rules_kotlin #1682 to land | S now, unbounded wait | Native is phase 1 there, so upstream may arrive before C is worth building (INFERRED). |

## Risks and blockers

1. **macOS host is mandatory** (VERIFIED, Kotlin docs). Bazel runs on `macos-latest` at the 10x minute multiplier noted in `ci-ios.yml`. No Linux-only hermetic path exists because of cinterop.
2. **No current green iOS baseline** (VERIFIED). Without it, a Bazel build cannot be diffed against Gradle output, the method the wasm plan used.
3. **Cinterop to Xcode-built shim frameworks.** The cinterop `.def` files use `-F iosApp/build/DerivedData/...` from a manual `xcodebuild` step (`kmp/build.gradle.kts:70-85`, `iosApp/README.md`). That makes the build order non-hermetic and would need a `rules_apple`/`xcodebuild` step first.
4. **Klib closure.** Compose Multiplatform, Coil, Ktor-darwin, SQLDelight native-driver, Kable, ktoml, arrow, and others must resolve to iOS klib variants (`iosArm64`, `iosSimulatorArm64`; `iosX64` is declared too). Kotlin-version agreement between klibs and the compiler (2.4.10) is UNVERIFIED. Wasm needed a 116-artifact lock; iOS would be similar or larger, times two or three targets.
5. **K/N toolchain download** (LLVM and sysroot, hundreds of MB, downloaded on first run) conflicts with Bazel's hermetic rules; #1682 had to pre-stage it (VERIFIED).
6. **Verification ceiling.** CI can compile and link; it cannot prove runtime behavior (simulator tests need a macOS runner; device behavior needs the owner).
7. **Compose compiler plugin and serialization plugin** must run under K/N as they do under the wasm wrapper (`defs.bzl` `_PLUGINS`): INFERRED to work, UNVERIFIED.

## Decision (recommendation)

1. **Do not migrate iOS to Bazel now.** Cost is class L, value is low (iOS has no real build to speed up or cache, the job needs macOS regardless), and upstream native support is moving (#1682).
2. **Do option A first** (separate change): make `ci-ios.yml` run the real framework link on Kotlin 2.4.10 / CMP 1.10.3, to learn whether it passes. Everything else depends on this result.
3. **Run the spike below** only if A is green and the owner wants Bazel parity. Pick C over D unless #1682 has landed by then, in which case reassess toward E.

## Spike plan (after A is green; each step has a pass/fail gate)

| Step | Work | Gate |
|---|---|---|
| S1 | On a macOS runner, run `konanc` 2.4.10 by hand against Gradle's recorded compiler arguments and klib inputs for `iosSimulatorArm64` (the method of `research/W0-S1-results.md`) | Same klib and framework as Gradle, no Gradle process involved |
| S2 | Add `dumpIosKlibLock` and a `kmp_klibs` iOS repo; build the common+ios klib as a Bazel action with a pre-fetched K/N distribution | `bazel build` of the klib passes with network off after fetch |
| S3 | Cinterop for `PingShim` first (no Foundation Models), then the framework link | Framework exports the same symbols as Gradle (`nm`/header diff) |
| S4 | Wire the shim `xcodebuild` step as a Bazel input (or `rules_apple` target) | Clean checkout builds without a manual step |
| S5 | Parallel CI job on macOS, Gradle job kept; compare outputs | Green for several runs; only then consider removing the Gradle call |

Abort the spike if S1 fails or S2 needs a patched compiler.

## Not verified here

No iOS or Bazel build was run for this ADR (docs only). Whether the Gradle iOS link works today, whether #1682's prototype handles cinterop or frameworks, and the true iOS klib-closure size are all open.
