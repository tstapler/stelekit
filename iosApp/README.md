# iosApp — SteleKit iOS scaffold (Epic 5: iOS on-device provider)

This directory is the repo's **first-ever iOS Xcode project scaffolding**
(`project_plans/llm-service/implementation/plan.md`, Epic 5, Story 5.1). Before this, zero
`.xcodeproj`/`.xcworkspace`/`Podfile`/`iosApp/`/`.swift` files existed anywhere in the repo.

CI builds the app unsigned for the device and both simulator architectures
(`.github/workflows/ci-ios.yml`). **Nobody has run it**: no simulator launch, no device. See
"Manual verification gates" below.

## What's here

- `iosApp.xcodeproj/` — one Xcode project, three targets:
  - **iosApp** (app) — Story 5.1's bare scaffold. A SwiftUI placeholder screen
    (`ContentView.swift`) that makes one call into `kmp.framework`; it does not host the Compose UI.
    Links `kmp.framework` statically and embeds `PingShim.framework` and
    `FoundationModelsShim.framework`.
  - **PingShim** (framework) — Story 5.2's cinterop smoke-test shim. Zero `FoundationModels`
    dependency; exposes a single `ping() -> Int32` that should return `42`. Exists to prove the
    Kotlin↔cinterop↔Swift bridge mechanism itself works in this codebase, decoupled from the
    separately-risky `FoundationModels` API surface.
  - **FoundationModelsShim** (framework) — Story 5.3's real shim, wrapping Apple's
    `FoundationModels` framework (iOS 26+/macOS 26+, Apple Intelligence's on-device model)
    behind an `@objc`-compatible completion-handler API.
- `PingShim/PingShim.swift`, `FoundationModelsShim/FoundationModelsShim.swift` — the shim
  sources. See file-level doc comments for exact manual-verification steps/gates.
- `kmp/src/nativeInterop/cinterop/PingShim.def`,
  `kmp/src/nativeInterop/cinterop/FoundationModelsShim.def` — the Kotlin/Native cinterop `.def`
  files (Stories 5.2/5.4), built by `//kmp/ios`.
- `build-kmp.sh` — the Xcode build phase that runs Bazel.

## Build and run

Needs a Mac with Xcode 26 and [bazelisk](https://github.com/bazelbuild/bazelisk)
(`brew install bazelisk`). A cold framework link takes 40 minutes or more and a 10 GB heap.

```bash
open iosApp/iosApp.xcodeproj
```

Select the `iosApp` target, pick a simulator or device, and Run. For a device, set your own team
under Signing & Capabilities (`DEVELOPMENT_TEAM` is blank on purpose).

Without opening Xcode, unsigned (what CI does):

```bash
xcodebuild -project iosApp/iosApp.xcodeproj -target iosApp -configuration Debug \
  -sdk iphonesimulator ARCHS=arm64 CODE_SIGNING_ALLOWED=NO build
# device:          -sdk iphoneos ARCHS=arm64
# Intel simulator: -sdk iphonesimulator ARCHS=x86_64
```

Pass one architecture: a build for "Any iOS Simulator Device" asks for two and fails.

## How the app gets `kmp.framework`

The "Build kmp.framework with Bazel" phase runs `build-kmp.sh` before compiling Swift. It:

1. maps the SDK and architecture to a Bazel config, and `Release` to `-c opt`;
2. builds `//kmp/ios:kmp_xcode_framework` and copies it to `iosApp/build/kmp/<sdk>/`, which is on
   the target's framework search path;
3. unpacks the Compose resources into `iosApp.app/compose-resources/`, where Compose
   Multiplatform's iOS resource reader looks.

| Xcode SDK, arch | Bazel config | Kotlin/Native target |
|---|---|---|
| `iphonesimulator`, arm64 | `--config=ios-sim` | `iosSimulatorArm64` |
| `iphoneos`, arm64 | `--config=ios-device` | `iosArm64` |
| `iphonesimulator`, x86_64 | `--config=ios-x64` | `iosX64` |

The framework alone: `bazel build --config=ios-sim //kmp/ios:kmp_xcode_framework`.

The framework is static, so the app links its system dependencies itself: see `OTHER_LDFLAGS` on
the `iosApp` target. Add to it when `iosMain` starts using another Apple framework.

Bazel builds its own copy of the two shims for cinterop; the app links the copies Xcode builds from
the same Swift sources.

### Not available under Bazel yet

- **iOS tests on a device.** `kmp/src/iosTest` and `commonTest` are built as `//kmp/ios:kmp_tests` and run on an Intel simulator in CI
  (`scripts/ci/run-ios-tests.sh`); `bazel test` cannot run the binary, and arm64 simulators and devices are not exercised.
- **Kotlin debug info.** `Debug` builds with `-c fastbuild`, so there are no Kotlin breakpoints or
  assertions. `KMP_BAZEL_FLAGS=-c dbg` adds them; it has never been tried.
- **`Release`.** The `-c opt` path and archiving have never been built.

## Manual verification gates (CI does not run the app — see `validation.md`)

| Gate | What to verify | Status |
|---|---|---|
| Task 5.1c | Bare Xcode project builds and shows the placeholder screen | Builds in CI; screen **not checked** |
| Task 5.2c | `PingShim().ping()` cinterop binding, called from Kotlin, returns exactly `42` — **hard gate, do not proceed to real FoundationModels work until this passes** | **Not performed** |
| Task 5.3c | `FoundationModelsShim.checkAvailability`/`format` exercised on macOS 26+/Apple-Intelligence-eligible hardware for at least one `.available` and one `.unavailable` case | **Not performed** |
| Task 5.4c | Real `.def`/cinterop binding compiles and generates recognizable Kotlin signatures for `FoundationModelsShim`'s two methods | Compiles in CI (`iosMain` calls both) |
| Task 5.5e | Full Kotlin→cinterop→Swift shim→FoundationModels path exercised end-to-end | **Not performed** |

Record actual results (Xcode version, macOS version, device/simulator, observed values) directly
in the doc comments of `PingShim.swift` / `FoundationModelsShim.swift` and in this table once
performed, per Story 5.2/5.3's explicit "document the verification steps taken" requirement.

## Known unverified assumptions

- **`FoundationModels` behavior.** The shim compiles against the SDK, but the availability and
  error mappings have never run on a device with Apple Intelligence.
