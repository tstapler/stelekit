// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

import java.io.File as IoFile
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.time.Duration
import java.text.SimpleDateFormat
import java.util.Date
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService

plugins {
    kotlin("multiplatform")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("com.android.library")
    id("org.jetbrains.compose")
    id("app.cash.sqldelight")
    id("io.github.takahirom.roborazzi") version "1.59.0"
    id("org.jetbrains.kotlinx.benchmark")
    id("io.gitlab.arturbosch.detekt")
    id("jacoco")
}

kotlin {
    jvmToolchain(21)
    applyDefaultHierarchyTemplate()

    compilerOptions {
        freeCompilerArgs.add("-opt-in=kotlin.time.ExperimentalTime")
        // Tests drive virtual time with advanceUntilIdle()/runCurrent(); one opt-in replaces ~150 per-build warnings.
        freeCompilerArgs.add("-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi")
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    // Configure targets
    jvm()

    if (project.findProperty("enableJs") == "true") {
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
        wasmJs {
            browser()
            binaries.executable()
            // Without this an out-of-bounds array access is a wasm trap, which no `catch` can handle;
            // shared parsers rely on IndexOutOfBoundsException as on the JVM.
            compilerOptions.freeCompilerArgs.add("-Xwasm-enable-array-range-checks")
        }
    }

    androidTarget()

    iosX64()
    iosArm64()
    iosSimulatorArm64()

    // ── iOS Foundation Models shim scaffolding (Epic 5, llm-service) ───────────────────────
    // Produces the `kmp.framework` Kotlin/Native output iosApp/ links against (Story 5.1), and
    // wires cinterop bindings for the hand-authored Swift shims under iosApp/ (Stories 5.2/5.4:
    // PingShim — the no-op cinterop smoke test — and FoundationModelsShim — the real Apple
    // Intelligence / FoundationModels wrapper). See iosApp/README.md for the required manual
    // build order: the Xcode shim framework targets must be built via `xcodebuild` BEFORE these
    // cinterop tasks can resolve `PingShim`/`FoundationModelsShim`'s generated Clang modules —
    // this repo's CI cannot run this path today (Gradle #17559 + Kotlin 2.3.x K2/Compose
    // Multiplatform 1.7.x klib incompatibility block `compileKotlinIos*` entirely; see
    // project_plans/llm-service/implementation/plan.md's Epic 5 "corrected CI framing").
    listOf(iosX64(), iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "kmp"
        }

        // Xcode's DerivedData-style output location the iosApp/README.md-documented xcodebuild
        // invocation writes the shim frameworks into, keyed by SDK (device vs. simulator).
        val sdkSuffix = if (iosTarget.name == "iosArm64") "iphoneos" else "iphonesimulator"
        val shimFrameworkSearchPath = "$rootDir/iosApp/build/DerivedData/Build/Products/Debug-$sdkSuffix"

        iosTarget.compilations.getByName("main").cinterops {
            create("PingShim") {
                defFile(project.file("src/nativeInterop/cinterop/PingShim.def"))
                compilerOpts("-F$shimFrameworkSearchPath")
            }
            create("FoundationModelsShim") {
                defFile(project.file("src/nativeInterop/cinterop/FoundationModelsShim.def"))
                compilerOpts("-F$shimFrameworkSearchPath")
            }
        }
    }

    // Configure source sets
    sourceSets {
        val commonMain by getting {
            dependencies {
                // Kotlin Multiplatform Diff — used for conflict hunk display
                implementation("io.github.petertrr:kotlin-multiplatform-diff:1.3.0")

                // Arrow
                implementation("io.arrow-kt:arrow-core:2.2.1.1")
                implementation("io.arrow-kt:arrow-optics:2.2.1.1")
                implementation("io.arrow-kt:arrow-fx-coroutines:2.2.1.1")
                implementation("io.arrow-kt:arrow-resilience:2.2.1.1")

                // Kotlinx libraries
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
                implementation("org.jetbrains:markdown:0.7.3")

                // SQLDelight
                implementation("app.cash.sqldelight:runtime:2.3.2")
                implementation("app.cash.sqldelight:coroutines-extensions:2.3.2")
                implementation("app.cash.sqldelight:async-extensions:2.3.2")

                // Compose Multiplatform — versions managed by org.jetbrains.compose plugin
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.materialIconsExtended)
                implementation(compose.components.resources)

                // Lifecycle
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")

                // Coil 3 — image loading (KMP)
                implementation("io.coil-kt.coil3:coil-compose:3.2.0")
                implementation("io.coil-kt.coil3:coil-network-ktor3:3.2.0")

                // Ktor — HTTP client (required by coil-network-ktor3)
                implementation("io.ktor:ktor-client-core:3.1.3")
                implementation("io.ktor:ktor-client-content-negotiation:3.1.3")
                implementation("io.ktor:ktor-serialization-kotlinx-json:3.1.3")

                // Ksoup — HTML parsing for URL import feature
                implementation("com.fleeksoft.ksoup:ksoup:0.2.6")

                // Okio — cross-platform file I/O for asset management
                implementation("com.squareup.okio:okio:3.17.0")

            }
        }

        val jvmCommonMain by creating {
            dependsOn(commonMain)
            dependencies {
                // OpenTelemetry API — JVM/Android only (not available for wasmJs)
                implementation("io.opentelemetry:opentelemetry-api:1.43.0")
                // ktoml — TOML parsing for .stele-sections manifest (excluded from wasmJs:
                // ktoml generates WASM bytecode that fails wasm-opt validation)
                implementation("com.akuleshov7:ktoml-core:0.7.1")
                // JGit core — both jvmMain and androidMain already depend on this exact artifact
                // independently (for the ssh transport variants, which do differ per-platform);
                // hoisted here too so the shared block-aware-conflict helper
                // (BlockAwareConflict.kt) can live once instead of duplicated per platform.
                implementation("org.eclipse.jgit:org.eclipse.jgit:7.3.0.202506031305-r")
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
                // Okio FakeFileSystem — in-memory file system for asset tests
                implementation("com.squareup.okio:okio-fakefilesystem:3.17.0")
                // kotest assertions + property testing — pure KMP libraries usable from plain
                // kotlin.test @Test functions (no Kotest Spec runner/KSP plugin needed), so they
                // work unchanged on every target including wasmJs. See CLAUDE.md's "Testing
                // Infrastructure" section for usage guidance.
                implementation("io.kotest:kotest-assertions-core:6.2.4")
                implementation("io.kotest:kotest-property:6.2.4")
            }
        }

        val jvmMain by getting {
            dependsOn(jvmCommonMain)
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
                // sqlite-jdbc 3.51.3+ bundled here (verified: 3.51.3.0) — fixes WAL data-race in 3.7.0–3.51.2
                implementation("app.cash.sqldelight:sqlite-driver:2.3.2")

                // MCP server SDK (graph-mcp-server) — transitively pulls Ktor server-core/SSE 3.5.1
                // and kotlinx-io-core 0.9.1, both new to this repo.
                implementation("io.modelcontextprotocol:kotlin-sdk-server:0.15.0")

                // JGit 7.x — Desktop git operations
                implementation("org.eclipse.jgit:org.eclipse.jgit:7.3.0.202506031305-r")
                implementation("org.eclipse.jgit:org.eclipse.jgit.ssh.apache:7.3.0.202506031305-r")
                implementation("org.jetbrains.kotlinx:kotlinx-benchmark-runtime:0.4.13")

                // Ktor engine for JVM (used by coil-network-ktor3)
                implementation("io.ktor:ktor-client-okhttp:3.1.3")

                // OpenTelemetry SDK (JVM/Desktop) — provides span processing and export
                implementation("io.opentelemetry:opentelemetry-sdk:1.43.0")
                implementation("io.opentelemetry:opentelemetry-exporter-logging:1.43.0")

                // BouncyCastle — Argon2id KDF + HKDF-SHA256 for paranoid-mode vault
                implementation("org.bouncycastle:bcprov-jdk18on:1.80")

                // PDFBox — PDF text extraction for asset OCR pipeline
                implementation("org.apache.pdfbox:pdfbox:3.0.4")

                // ONNX Runtime — on-device ML inference for image auto-labeling
                implementation("com.microsoft.onnxruntime:onnxruntime:1.26.0")

                // ZXing — QR encode/decode for camera-qr-export (ADR-001/Story 2.1.2)
                implementation("com.google.zxing:core:3.5.4")

                implementation("com.github.tulskiy:jkeymaster:1.3") // research/build-vs-buy.md: fresher than JNativeHook (June-2025 push)

                // Graph databases for performance evaluation
                // implementation("com.kuzudb:kuzu-jdbc:0.7.0")
                // implementation("org.neo4j.driver:neo4j-java-driver:5.21.0")
                // implementation("org.neo4j:neo4j:5.21.0")

                // GraalJS (community edition — pure-JVM, no separate GraalVM install required)
                // hosts the bundled mermaid.js for headless Desktop diagram rendering. See
                // project_plans/mermaid-diagrams/decisions/ADR-001-mermaid-rendering-strategy.md.
                implementation("org.graalvm.polyglot:polyglot:24.1.1")
                implementation("org.graalvm.polyglot:js-community:24.1.1")

                // Apache Batik — supplies the SVGTextElement.getBBox() text-measurement shim
                // mermaid.js's layout pass needs (headless GraalJS has no native DOM/font API).
                implementation("org.apache.xmlgraphics:batik-bridge:1.18")
                implementation("org.apache.xmlgraphics:batik-anim:1.18")
            }
        }

        val jvmTest by getting {
            dependencies {
                implementation(kotlin("test-junit"))
                implementation(compose.desktop.uiTestJUnit4)
                implementation("io.github.takahirom.roborazzi:roborazzi-compose-desktop:1.59.0")
                // Ktor MockEngine for unit-testing UrlFetcherJvm without real network calls
                implementation("io.ktor:ktor-client-mock:3.1.3")
                // MCP SDK in-memory ChannelTransport for adapter tests (no socket/subprocess)
                implementation("io.modelcontextprotocol:kotlin-sdk-testing:0.15.0")
                // BlockHound — detects blocking calls on coroutine scheduler threads
                implementation("io.projectreactor.tools:blockhound:1.0.9.RELEASE")
                // kotlin-reflect — required at runtime for KFunction.isSuspend/.parameters/.returnType
                // (FrameTransportSignatureTest's reflection-based signature assertions)
                implementation("org.jetbrains.kotlin:kotlin-reflect:2.3.21")

            }
        }

        if (project.findProperty("enableJs") == "true") {
            val wasmJsMain by getting {
                kotlin.srcDir(layout.buildDirectory.dir("generated/version/wasmJsMain/kotlin"))
                dependencies {
                    implementation(npm("@sqlite.org/sqlite-wasm", "3.46.1-build1"))
                    implementation(npm("mermaid", "12.0.0"))
                    // Ktor HTTP engine for wasmJs — required for commonMain HttpClient() construction
                    // (remote LlmFormatterProviders: Claude/OpenAI today, Gemini/generic-OpenAI-compatible
                    // in Epic 3) to link on the web target. Every other source set already declares an
                    // engine (ktor-client-okhttp / ktor-client-darwin); wasmJsMain did not until now.
                    implementation("io.ktor:ktor-client-js:3.1.3")
                }
            }

            val wasmJsTest by getting {
                dependencies {
                    implementation(kotlin("test-wasm-js"))
                    // Ktor MockEngine for unit-testing WasmGitWriteService without real network
                    // calls (pure-Kotlin-multiplatform artifact — already used in jvmTest).
                    implementation("io.ktor:ktor-client-mock:3.1.3")
                }
            }
        }

        val androidMain by getting {
            dependsOn(jvmCommonMain)
            dependencies {
                implementation("androidx.activity:activity-compose:1.9.2")
                implementation("androidx.appcompat:appcompat:1.7.0")
                implementation("androidx.core:core-ktx:1.15.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
                implementation("app.cash.sqldelight:android-driver:2.3.2")
                // Bundled SQLite with FTS5, FTS4, FTS3, JSON1, RTREE compiled in.
                // Guarantees consistent SQLite capabilities regardless of Android OEM build.
                // 3.49.0 is the latest stable tag; update by bumping this version.
                implementation("com.github.requery:sqlite-android:3.49.0")

                // Ktor engine for Android (used by coil-network-ktor3)
                implementation("io.ktor:ktor-client-okhttp:3.1.3")

                // DocumentFile for SAF operations
                implementation("androidx.documentfile:documentfile:1.0.1")

                // Android Compose (Jetpack)
                implementation("androidx.compose.ui:ui:1.10.6")
                implementation("androidx.compose.ui:ui-graphics:1.10.6")
                implementation("androidx.compose.material3:material3:1.4.0")

                // OpenTelemetry SDK (Android)
                implementation("io.opentelemetry:opentelemetry-sdk:1.43.0")
                implementation("io.opentelemetry:opentelemetry-exporter-logging:1.43.0")

                // JankStats — zero-allocation frame jank classification
                implementation("androidx.metrics:metrics-performance:1.0.0-beta02")

                // Encrypted SharedPreferences for API key storage
                implementation("androidx.security:security-crypto:1.1.0-alpha06")

                // ExifInterface — EXIF orientation correction for camera-captured images
                implementation("androidx.exifinterface:exifinterface:1.3.7")

                // PDFBox Android — PDF text extraction for asset OCR pipeline (Android)
                implementation("com.tom-roush:pdfbox-android:2.0.27.0")

                // ZXing — QR encode/decode for camera-qr-export (ADR-001/Story 2.1.2)
                implementation("com.google.zxing:core:3.5.4")

                // ML Kit Image Labeling — on-device image auto-labeling
                implementation("com.google.mlkit:image-labeling:17.0.9")

                // ML Kit Text Recognition — on-device OCR for image assets
                implementation("com.google.mlkit:text-recognition:16.0.1")

                // ARCore Depth API — optional AR depth sensing (Story 8.5)
                // required=false in AndroidManifest so the app installs on non-AR devices.
                implementation("com.google.ar:core:1.46.0")

                // CameraX — live camera capture (Story 9.2)
                implementation("androidx.camera:camera-core:1.4.1")
                implementation("androidx.camera:camera-camera2:1.4.1")
                implementation("androidx.camera:camera-lifecycle:1.4.1")
                // camera-view's PreviewView — QR-receive live camera preview (Bug 2 fix,
                // camera-qr-export Story 3.2.3 AC) and in-app camera viewfinder dialog.
                implementation("androidx.camera:camera-view:1.4.1")
                // ProcessLifecycleOwner — needed by AndroidCameraProvider; camera-lifecycle pulls
                // this transitively but we declare it explicitly to guarantee compile-time resolution.
                implementation("androidx.lifecycle:lifecycle-process:2.9.1")

                // On-device LLM via Gemini Nano (Pixel 9+ and AICore-enabled OEM flagships)
                implementation("com.google.mlkit:genai-prompt:1.0.0-beta2")


                // Jetpack Glance — Compose-based home screen widget API
                // Use 1.1.1 (not 1.1.0) to pick up a protobuf security fix.
                implementation("androidx.glance:glance-appwidget:1.1.1")
                implementation("androidx.glance:glance-material3:1.1.1")

                // WorkManager — periodic background git sync
                implementation("androidx.work:work-runtime-ktx:2.9.1")

                // Kable — Kotlin coroutine BLE for Android (GATT scanning and peripheral management)
                implementation("com.juul.kable:core:0.32.0")

                // USB-OTG serial laser meters (MIT, per LICENSE.txt at tag 3.11.0; dynamic aar, not shaded).
                implementation("com.github.mik3y:usb-serial-for-android:3.11.0")

                // ONNX Runtime — monocular depth inference (Depth Anything V2 ViT-S)
                // Model (~100MB) is downloaded on first use via DepthModelDownloader, not bundled.
                implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")

                // JGit 7.x — Android git operations (matches Bazel-resolved version; desugaring handles Java 11 APIs)
                implementation("org.eclipse.jgit:org.eclipse.jgit:7.3.0.202506031305-r")
                // JGit SSH/JSch integration module (provides JschConfigSessionFactory)
                // Version now matches core (7.3.0.202506031305-r) — no more version skew.
                // Excludes com.jcraft:jsch so the mwiede fork below is the sole jsch on classpath
                implementation("org.eclipse.jgit:org.eclipse.jgit.ssh.jsch:7.3.0.202506031305-r") {
                    exclude(group = "com.jcraft", module = "jsch")
                }
                // mwiede/jsch fork — ED25519/ECDSA/OpenSSH key support for Android SSH
                implementation("com.github.mwiede:jsch:0.2.21")
            }
        }

        val androidUnitTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation("junit:junit:4.13.2")
                implementation("org.robolectric:robolectric:4.16")
                implementation("androidx.test:core:1.6.1")
                implementation("androidx.test.ext:junit:1.2.1")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
                implementation("androidx.arch.core:core-testing:2.2.0")
                // Ktor MockEngine for the cloud stack wiring test (no network)
                implementation("io.ktor:ktor-client-mock:3.1.3")
                implementation("androidx.glance:glance-appwidget-testing:1.1.1")
                // TestListenableWorkerBuilder — drives GitSyncWorker.doWork() through a real
                // WorkManager test harness (git-sync-resilience Story 1.2.3). Same 2.9.1 as
                // work-runtime-ktx above, since work-testing must match the runtime version.
                implementation("androidx.work:work-testing:2.9.1")
                // Roborazzi screenshot testing
                implementation("io.github.takahirom.roborazzi:roborazzi:1.59.0")
                implementation("io.github.takahirom.roborazzi:roborazzi-compose:1.59.0")
                implementation("androidx.compose.ui:ui-test-junit4:1.10.6")
                implementation("androidx.compose.ui:ui-test-manifest:1.10.6")
                // kotlin-reflect — required at runtime for KFunction.isSuspend/.parameters/.returnType
                // (FrameTransportSignatureTest's reflection-based signature assertions, run on this
                // target too since it lives in commonTest)
                implementation("org.jetbrains.kotlin:kotlin-reflect:2.3.21")
            }
        }

        val androidInstrumentedTest by getting {
            // Shared synthetic fixture seeds live in commonTest (pinned by FixtureGraphCountsTest);
            // the instrumented source set does not depend on commonTest, so compile just this directory.
            kotlin.srcDir("src/commonTest/kotlin/dev/stapler/stelekit/fixtures")
            dependencies {
                implementation(kotlin("test"))
                implementation("androidx.benchmark:benchmark-junit4:1.3.4")
                implementation("androidx.test:runner:1.6.2")
                implementation("androidx.test:core:1.6.1")
                implementation("androidx.test.ext:junit:1.2.1")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
                // Compose UI test rules + finders — same version as androidMain's Compose
                implementation("androidx.compose.ui:ui-test-junit4:1.10.6")
                // Provides ComponentActivity in the test APK manifest so createComposeRule() works
                implementation("androidx.compose.ui:ui-test-manifest:1.10.6")
                // Needed to host the Compose activity under test
                implementation("androidx.activity:activity-compose:1.9.2")
            }
        }

        val iosMain by getting {
            dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation("app.cash.sqldelight:native-driver:2.3.2")

                // Ktor engine for iOS (used by coil-network-ktor3)
                implementation("io.ktor:ktor-client-darwin:3.1.3")

                // Kable — Kotlin coroutine BLE for iOS/Apple targets (CoreBluetooth wrapper)
                implementation("com.juul.kable:core:0.32.0")

                // ktoml — TOML parsing for .stele-sections manifest (actual impl for iOS;
                // excluded from commonMain to avoid invalid WASM bytecode on wasmJs target)
                implementation("com.akuleshov7:ktoml-core:0.7.1")
            }
        }

        val iosTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
            }
        }

        // Separate test source set for business logic (no UI dependencies)
        val businessTest by creating {
            dependsOn(commonTest)
        }

        jvmTest.dependsOn(businessTest)

        // Link iOS source sets
        // Access targets defined earlier in the kotlin block
        // targets.filter { it.platformType.name == "native" }.forEach {
        //      it.compilations.getByName("main").defaultSourceSet.dependsOn(iosMain)
        //      it.compilations.getByName("test").defaultSourceSet.dependsOn(iosTest)
        // }
    }
}

// ── Compose compiler metrics ──────────────────────────────────────────────────
// Generate per-composable recomposition reports when debugging jank caused by
// excessive recomposition. Activate with: ./gradlew :kmp:jvmTest -PrecompositionReport
// Outputs to kmp/build/reports/recomposition/:
//   *-composables.txt  — restart/skip/inline/readonly stats per composable
//   *-composables.csv  — same data in CSV for spreadsheet analysis
//   *-module.json      — module-level summary (skippable vs. restartable counts)
composeCompiler {
    if (project.findProperty("recompositionReport") != null) {
        reportsDestination = layout.buildDirectory.dir("reports/recomposition")
        metricsDestination = layout.buildDirectory.dir("reports/recomposition")
    }
}

// Copy sqlite-wasm runtime files into the wasmJs distribution so the module worker
// can resolve './sqlite3-bundler-friendly.mjs' without a bundler or import map.
// sqlite3-bundler-friendly.mjs locates sqlite3.wasm via import.meta.url (same dir).
// sqlite3-opfs-async-proxy.js is required by installOpfsSAHPoolVfs.
if (project.findProperty("enableJs") == "true") {
    afterEvaluate {
        // Bazel BUILD files live beside the web resources; they must not be shipped (or collide) in the dist.
        tasks.named<ProcessResources>("wasmJsProcessResources") { exclude("**/BUILD.bazel") }
        tasks.named("wasmJsBrowserDistribution") {
            notCompatibleWithConfigurationCache("copies sqlite-wasm files using project.file() and project.copy() APIs")
            doLast {
                val sqliteWasmSrc = file("${rootDir}/build/wasm/node_modules/@sqlite.org/sqlite-wasm/sqlite-wasm/jswasm")
                val distDir = file("${projectDir}/build/dist/wasmJs/productionExecutable")
                copy {
                    from(sqliteWasmSrc) {
                        include("sqlite3-bundler-friendly.mjs", "sqlite3.wasm", "sqlite3-opfs-async-proxy.js")
                    }
                    into(distDir)
                }
            }
        }
    }
}

// ── Klib lock for the Bazel wasmJs build ───────────────────────────────────────
// Gradle picks the wasm variants and versions; Bazel downloads exactly what is recorded here.
// Regenerate after a dependency change: ./gradlew :kmp:dumpWasmJsKlibLock -PenableJs=true
if (project.findProperty("enableJs") == "true") {
    tasks.register("dumpWasmJsKlibLock") {
        notCompatibleWithConfigurationCache("resolves configurations at execution time")
        val compile = configurations.named("wasmJsCompileClasspath")
        val runtime = configurations.named("wasmJsRuntimeClasspath")
        val testCompile = configurations.named("wasmJsTestCompileClasspath")
        val testRuntime = configurations.named("wasmJsTestRuntimeClasspath")
        val lockFile = rootProject.file("third_party/kmp_klibs/wasmjs.lock.json")
        // Every npm package the app's code imports, including those klibs ask for (@js-joda/core).
        dependsOn("wasmJsPackageJson")
        val packageJson = rootProject.file("build/wasm/packages/stelekit-kmp/package.json")
        doLast {
            fun resolve(config: NamedDomainObjectProvider<Configuration>) = config.get().incoming.artifacts.artifacts
                .mapNotNull { a ->
                    (a.id.componentIdentifier as? org.gradle.api.artifacts.component.ModuleComponentIdentifier)
                        ?.let { it to a.file }
                }
                // Some publications ship an empty placeholder klib, which the Kotlin plugin leaves off.
                .filter { (_, f) -> f.extension == "klib" && ZipFile(f).use { it.getEntry("default/manifest") != null } }

            // A file's published name can differ from the cached one; the .module metadata maps them.
            // Ask Gradle for it: a restored CI cache need not hold the file, and guessing writes a bad URL.
            fun publishedName(id: org.gradle.api.artifacts.component.ModuleComponentIdentifier, f: IoFile): String {
                val module = configurations
                    .detachedConfiguration(dependencies.create("${id.group}:${id.module}:${id.version}@module"))
                    .apply { isTransitive = false }
                    .singleFile
                val json = groovy.json.JsonSlurper().parse(module) as Map<*, *>
                return (json["variants"] as List<*>)
                    .flatMap { ((it as Map<*, *>)["files"] as? List<*>).orEmpty() }
                    .map { it as Map<*, *> }
                    .firstOrNull { it["name"] == f.name }?.get("url") as String? ?: f.name
            }

            val compileFiles = resolve(compile)
            val runtimeFiles = resolve(runtime)
            val testCompileFiles = resolve(testCompile)
            val testRuntimeFiles = resolve(testRuntime)
            val entries = (compileFiles + runtimeFiles + testCompileFiles + testRuntimeFiles)
                .distinctBy { it.second }.map { (id, f) ->
                val sha = MessageDigest.getInstance("SHA-256").digest(f.readBytes())
                    .joinToString("") { "%02x".format(it) }
                linkedMapOf(
                    "gav" to "${id.group}:${id.module}:${id.version}",
                    "path" to "${id.group.replace('.', '/')}/${id.module}/${id.version}/${publishedName(id, f)}",
                    "sha256" to sha,
                )
            }
            // Order matters to the compiler, so each scope keeps Gradle's.
            fun names(files: List<Pair<org.gradle.api.artifacts.component.ModuleComponentIdentifier, IoFile>>) =
                files.map { (id, _) -> "${id.group}:${id.module}:${id.version}" }
            // The Skiko runtime ships as a jar beside the klib, at the same version.
            val skiko = compileFiles.first { (id, _) -> id.group == "org.jetbrains.skiko" && id.module == "skiko-wasm-js" }.first
            val runtimeJar = configurations
                .detachedConfiguration(dependencies.create("org.jetbrains.skiko:skiko-js-wasm-runtime:${skiko.version}@jar"))
                .apply { isTransitive = false }
                .singleFile
            val skikoRuntime = linkedMapOf(
                "path" to "org/jetbrains/skiko/skiko-js-wasm-runtime/${skiko.version}/skiko-js-wasm-runtime-${skiko.version}.jar",
                "sha256" to MessageDigest.getInstance("SHA-256").digest(runtimeJar.readBytes())
                    .joinToString("") { "%02x".format(it) },
            )
            // third_party/web_bundler/package.json must declare these same versions.
            val npm = ((groovy.json.JsonSlurper().parse(packageJson) as Map<*, *>)["dependencies"] as Map<*, *>)
                .map { (k, v) -> k as String to v as String }.toMap().toSortedMap()

            lockFile.parentFile.mkdirs()
            lockFile.writeText(
                groovy.json.JsonOutput.prettyPrint(
                    groovy.json.JsonOutput.toJson(
                        linkedMapOf(
                            "artifacts" to entries, "compile" to names(compileFiles), "link" to names(runtimeFiles),
                            "test_compile" to names(testCompileFiles), "test_link" to names(testRuntimeFiles),
                            "skiko_runtime" to skikoRuntime, "npm" to npm,
                        )
                    )
                ) + "\n"
            )
            logger.lifecycle("Wrote ${entries.size} klibs (${compileFiles.size} compile, ${runtimeFiles.size} link) to $lockFile")
        }
    }
}

// ── Demo filesystem generator ──────────────────────────────────────────────────
// Reads: kmp/src/commonMain/resources/demo-graph/{pages,journals}/
// Writes: kmp/src/commonMain/kotlin/dev/stapler/stelekit/platform/DemoFileSystem.kt
// Up-to-date: Gradle skips if no .md file in demo-graph changed since last run.

// Single source of truth for the app version: an explicit -PappVersion (CI release builds),
// falling back to the committed version.txt (local/dev builds), falling back to "dev".
fun resolveAppVersion(): String = (findProperty("appVersion") as? String)?.removePrefix("v")
    ?: rootProject.file("version.txt").takeIf { it.exists() }?.readText()?.trim()
    ?: "dev"

// Short commit SHA of the checkout being built, for display alongside the version tag in
// Settings — lets us tell which exact commit a running build (especially the web deploy) is
// actually serving. Falls back to "unknown" outside a git checkout (e.g. a source tarball).
// Purely cosmetic (Settings display only, nothing reads it for correctness), so — unlike
// resolveAppVersion() — it does not need to be a tracked task input at all. Called eagerly at
// configuration time by the two sites below (desktop packaging's jvmArgs, the profiling test
// task's systemProperty) — both DSL properties AGP/Compose Desktop require to be known during
// configuration, so unlike generateWasmVersionInfo's doLast (below) there's no way to defer these
// to execution time.
//
// Bug fix: this used to shell out via providers.exec() unconditionally. providers.exec's stdout
// is a ValueSource, and Gradle's configuration cache must re-invoke any ValueSource used as a
// task input on every build to check whether it changed — so every local commit forced a full
// reconfigure ("output of the external process 'git' has changed"), paid by every local dev
// iteration for a value nothing but a rarely-run packaging/profiling task's display needs. Gated
// on CI the same way resolveAppVersion() gates on -PappVersion: CI gets the exact SHA; ordinary
// local/dev builds use a stable "dev" placeholder and never start the git process at all.
fun resolveGitCommitNow(): String = if (System.getenv("CI") != null) {
    try {
        val proc = ProcessBuilder("git", "rev-parse", "--short=8", "HEAD")
            .directory(rootDir)
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().readText().trim()
        if (proc.waitFor() == 0 && output.isNotEmpty()) output else "unknown"
    } catch (e: Exception) {
        "unknown"
    }
} else {
    "dev"
}

// wasmJs has no JVM system-property equivalent to pass the resolved version at runtime (unlike
// the JVM target — see the "run" task's -Dapp.version below), so it is baked in at compile time
// via a generated Kotlin constant instead. Consumed by DeviceInfo.js.kt.
val generateWasmVersionInfo by tasks.registering {
    group = "build"
    description = "Generates a Kotlin constant with the resolved app version for the wasmJs target."
    val outputDir = layout.buildDirectory.dir("generated/version/wasmJsMain/kotlin")
    val version = resolveAppVersion()
    // Bug fix: calling the script-level resolveGitCommitNow() from inside doLast crashes under
    // the configuration cache ("Cannot invoke Build_gradle.resolveGitCommitNow() because
    // this.this$0 is null") — invoking any build-script member function from a task-action
    // closure requires capturing the enclosing script instance, which the configuration cache
    // deliberately can't serialize/replay. Capturing a plain File as a local here instead is
    // config-cache-safe (simple serializable value, not a script reference), so the git logic
    // below is inlined rather than calling out to the shared helper.
    val projectRootDir = rootDir
    inputs.property("appVersion", version)
    outputs.dir(outputDir)
    doLast {
        val gitCommit = try {
            val proc = ProcessBuilder("git", "rev-parse", "--short=8", "HEAD")
                .directory(projectRootDir)
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText().trim()
            if (proc.waitFor() == 0 && output.isNotEmpty()) output else "unknown"
        } catch (e: Exception) {
            "unknown"
        }
        val outFile = outputDir.get().asFile.resolve("dev/stapler/stelekit/performance/WasmVersionInfo.kt")
        outFile.parentFile.mkdirs()
        outFile.writeText(
            """
            // GENERATED — do not edit. Written by :kmp:generateWasmVersionInfo at build time.
            package dev.stapler.stelekit.performance

            internal const val WASM_APP_VERSION: String = "$version"
            internal const val WASM_GIT_COMMIT: String = "$gitCommit"

            """.trimIndent()
        )
    }
}

val generateDemoFileSystem by tasks.registering {
    val demoGraphDir = layout.projectDirectory.dir(
        "src/commonMain/resources/demo-graph"
    )
    inputs.dir(demoGraphDir).withPathSensitivity(PathSensitivity.RELATIVE)

    val outputFile = layout.projectDirectory.file(
        "src/commonMain/kotlin/dev/stapler/stelekit/platform/DemoFileSystem.kt"
    )
    outputs.file(outputFile)

    doLast {
        val graphDir = demoGraphDir.asFile
        val out = outputFile.asFile

        // Read all .md files from pages/ and journals/, sorted for idempotency.
        // Exclude welcome-journal.md which is handled separately as the runtime template.
        val pageEntries = graphDir.resolve("pages").let { pagesDir ->
            if (pagesDir.isDirectory) pagesDir.walkTopDown()
                .filter { it.isFile && it.extension == "md" }
                .sortedBy { it.name }
                .map { "pages/${it.name}" to it.readText() }
                .toList()
            else emptyList()
        }

        val journalEntries = graphDir.resolve("journals").let { journalsDir ->
            if (journalsDir.isDirectory) journalsDir.walkTopDown()
                .filter { it.isFile && it.extension == "md" }
                .sortedBy { it.name }
                .map { "journals/${it.name}" to it.readText() }
                .toList()
            else emptyList()
        }

        // Read journal template; embedded with placeholders intact for runtime substitution.
        val journalTemplate = graphDir.resolve("welcome-journal.md").readText()

        // Escape $ and """ for safe embedding in Kotlin triple-quoted string literals.
        fun String.escapeForTripleQuotedString(): String =
            this.replace("\$", "\${'$'}")
                .replace("\"\"\"", "\${\"\\\"\\\"\\\"\"}")

        val staticMapEntries = (pageEntries + journalEntries).joinToString("\n") { (key, content) ->
            "        put(\"$key\", \"\"\"\n${content.escapeForTripleQuotedString()}\"\"\".trimIndent())"
        }

        val escapedTemplate = journalTemplate.escapeForTripleQuotedString()

        // Shorthand: triple-quote in Kotlin string literal (cannot nest triple-quoted strings
        // in a triple-quoted string, so build the header/footer via regular strings).
        val tq = "\"\"\""   // triple-quote character sequence

        out.parentFile.mkdirs()
        out.writeText(buildString {
            appendLine("// GENERATED — do not edit. Run :kmp:generateDemoFileSystem to regenerate.")
            appendLine("// Source: kmp/src/commonMain/resources/demo-graph/")
            appendLine("package dev.stapler.stelekit.platform")
            appendLine()
            appendLine("import kotlin.time.Clock")
            appendLine("import kotlinx.datetime.TimeZone")
            appendLine("import kotlinx.datetime.todayIn")
            appendLine()
            appendLine("/**")
            appendLine(" * An in-memory FileSystem implementation for the browser demo.")
            appendLine(" * Provides pre-seeded content so the wasmJs demo loads with meaningful pages")
            appendLine(" * without requiring a real filesystem or SQLite driver.")
            appendLine(" *")
            appendLine(" * This file is generated by the :kmp:generateDemoFileSystem Gradle task.")
            appendLine(" * Do not edit manually — changes will be overwritten on the next build.")
            appendLine(" */")
            appendLine("class DemoFileSystem : FileSystem {")
            appendLine("    private val today = Clock.System.todayIn(TimeZone.currentSystemDefault())")
            appendLine("    private val journalFileName =")
            appendLine("        \"\${today.year}_\${today.monthNumber.toString().padStart(2, '0')}_\${today.dayOfMonth.toString().padStart(2, '0')}.md\"")
            appendLine()
            appendLine("    private val journalTemplate = $tq")
            appendLine(escapedTemplate)
            appendLine("    $tq.trimIndent()")
            appendLine()
            appendLine("    private val overrides = mutableMapOf<String, String>()")
            appendLine()
            appendLine("    private val demoFiles: Map<String, String> = buildMap {")
            appendLine(staticMapEntries)
            appendLine("        // Override with today's journal entry (date-substituted at runtime)")
            appendLine("        put(")
            appendLine("            \"journals/\${journalFileName}\",")
            appendLine("            journalTemplate")
            appendLine("                .replace(\"{DATE}\", \"\${today.year}-\${today.monthNumber.toString().padStart(2, '0')}-\${today.dayOfMonth.toString().padStart(2, '0')}\")")
            appendLine("                .replace(\"{YEAR}\", today.year.toString())")
            appendLine("                .replace(\"{MONTH}\", today.monthNumber.toString().padStart(2, '0'))")
            appendLine("                .replace(\"{DAY}\", today.dayOfMonth.toString().padStart(2, '0'))")
            appendLine("        )")
            appendLine("    }")
            appendLine()
            appendLine("    override fun getDefaultGraphPath(): String = \"/demo\"")
            appendLine("    override fun expandTilde(path: String): String = path")
            appendLine()
            appendLine("    override fun readFile(path: String): String? {")
            appendLine("        return overrides[path] ?: demoFiles[path.removePrefix(\"/demo/\")]")
            appendLine("    }")
            appendLine()
            appendLine("    // Demo mode: writes are persisted in-memory for the session duration.")
            appendLine("    // Content does not survive a page reload, but reads within the same session")
            appendLine("    // reflect edits made via writeFile.")
            appendLine("    override fun writeFile(path: String, content: String): Boolean {")
            appendLine("        overrides[path] = content")
            appendLine("        return true")
            appendLine("    }")
            appendLine()
            appendLine("    override fun listFiles(path: String): List<String> {")
            appendLine("        // Return file NAMES only (not full paths) — callers reconstruct \"\$path/\$name\" themselves.")
            appendLine("        val prefix = path.removePrefix(\"/demo/\").let { if (it.isEmpty()) \"\" else \"\$it/\" }")
            appendLine("        return (demoFiles.keys + overrides.keys.map { it.removePrefix(\"/demo/\") })")
            appendLine("            .filter {")
            appendLine("                if (prefix.isEmpty()) {")
            appendLine("                    // root: return only direct children (no nested paths)")
            appendLine("                    !it.contains('/')")
            appendLine("                } else {")
            appendLine("                    it.startsWith(prefix)")
            appendLine("                }")
            appendLine("            }")
            appendLine("            .map { it.removePrefix(prefix) }")
            appendLine("            .distinct()")
            appendLine("    }")
            appendLine()
            appendLine("    override fun listDirectories(path: String): List<String> {")
            appendLine("        // Return directory NAMES only — callers construct full paths themselves.")
            appendLine("        return if (path == \"/demo\" || path == \"/demo/\") {")
            appendLine("            listOf(\"journals\", \"pages\")")
            appendLine("        } else emptyList()")
            appendLine("    }")
            appendLine()
            appendLine("    override fun fileExists(path: String): Boolean {")
            appendLine("        return overrides.containsKey(path) || demoFiles.containsKey(path.removePrefix(\"/demo/\"))")
            appendLine("    }")
            appendLine()
            appendLine("    // Only return true for directories that actually exist in the demo filesystem.")
            appendLine("    // The previous implementation (`path.startsWith(\"/demo\")`) caused detectGitRoot()")
            appendLine("    // to find a false `/demo/.git` directory and show the git detection banner incorrectly.")
            appendLine("    private val knownDirectories = setOf(\"/demo\", \"/demo/journals\", \"/demo/pages\")")
            appendLine("    override fun directoryExists(path: String): Boolean = path.trimEnd('/') in knownDirectories")
            appendLine()
            appendLine("    override fun createDirectory(path: String): Boolean = true")
            appendLine("    override fun deleteFile(path: String): Boolean = true")
            appendLine("    override fun pickDirectory(): String? = null")
            appendLine("    override suspend fun pickDirectoryAsync(): String? = null")
            appendLine("    override fun getLastModifiedTime(path: String): Long? = null")
            appendLine("}")
        })
        logger.lifecycle("Generated DemoFileSystem.kt with ${pageEntries.size} page(s) and ${journalEntries.size} static journal(s)")
    }
}

// Wire generateDemoFileSystem before all-platform compilation (commonMain + per-platform).
// findByName is used instead of named to silently skip targets that are disabled.
afterEvaluate {
    tasks.findByName("compileCommonMainKotlinMetadata")?.dependsOn(generateDemoFileSystem)
    tasks.findByName("compileKotlinJvm")?.dependsOn(generateDemoFileSystem)
    // Match by name rather than enumerating variants — hardcoding Debug/Release missed
    // compileKotlinAndroid entirely (that task doesn't exist for this target; see the
    // fix this comment lives next to), and would go stale again if a build type or
    // product flavor is added later (e.g. compileBenchmarkKotlinAndroid).
    tasks.matching { it.name.startsWith("compile") && it.name.endsWith("KotlinAndroid") }
        .configureEach { dependsOn(generateDemoFileSystem) }
    tasks.findByName("compileKotlinWasmJs")?.dependsOn(generateDemoFileSystem)
    tasks.findByName("compileKotlinWasmJs")?.dependsOn(generateWasmVersionInfo)
}

// Wire generateDemoFileSystem before jvmTest so DemoFileSystemSyncTest can find the file.
tasks.named("jvmTest") {
    dependsOn(generateDemoFileSystem)
}

// ── kotlinx-benchmark configuration ────────────────────────────────────────────
// Run with: ./gradlew jvmBenchmark
// Results land in: kmp/build/reports/benchmarks/
benchmark {
    targets {
        register("jvm")
    }
    configurations {
        named("main") {
            warmups = 3           // JVM warmup iterations (JIT stabilisation)
            iterations = 5        // measurement iterations
            iterationTime = 1     // seconds per iteration
            iterationTimeUnit = "s"
            // Output: ops/s (throughput) and ns/op (average time) per benchmark
        }
    }
}


// Skiko native/JVM version alignment: Compose 1.10.3 uses skiko 0.9.37.4.
// Force the AWT runtime to match in case transitive deps pull in a different version.
configurations.all {
    resolutionStrategy.force(
        "org.jetbrains.skiko:skiko-awt-runtime-linux-x64:0.9.37.4",
        "org.jetbrains.skiko:skiko-awt-runtime-linux-arm64:0.9.37.4",
        "org.jetbrains.skiko:skiko-awt-runtime-macos-x64:0.9.37.4",
        "org.jetbrains.skiko:skiko-awt-runtime-macos-arm64:0.9.37.4",
        "org.jetbrains.skiko:skiko-awt-runtime-windows-x64:0.9.37.4"
    )
}

// Display resolution helpers — work on X11, Wayland, and Wayland+XWayland.
// Needed when $DISPLAY / $WAYLAND_DISPLAY are not forwarded into the Gradle daemon
// (common on Wayland desktops and in SSH sessions without X forwarding).

// Reads the effective UID from /proc (Linux only); null elsewhere.
fun linuxUid(): String? = try {
    IoFile("/proc/self/status").readLines()
        .firstOrNull { it.startsWith("Uid:") }
        ?.split("\\s+".toRegex())?.getOrNull(1)
} catch (_: Exception) { null }

// XDG_RUNTIME_DIR: env var → /proc UID probe → null.
fun resolvedXdgRuntimeDir(): String? =
    System.getenv("XDG_RUNTIME_DIR")?.takeIf { IoFile(it).isDirectory }
        ?: linuxUid()?.let { uid -> "/run/user/$uid".takeIf { IoFile(it).isDirectory } }

// DISPLAY: env var → XWayland lock-file probe → null.
fun resolvedDisplay(): String? {
    System.getenv("DISPLAY")?.takeIf { it.isNotBlank() }?.let { return it }
    val lockPattern = Regex("\\.X\\d+-lock")
    val lockName = IoFile("/tmp").list()?.filter { lockPattern.matches(it) }?.minOrNull()
        ?: return null
    return ":${lockName.removePrefix(".X").removeSuffix("-lock")}"
}

// WAYLAND_DISPLAY: env var → probe wayland-0 socket in XDG_RUNTIME_DIR → null.
fun resolvedWaylandDisplay(): String? {
    System.getenv("WAYLAND_DISPLAY")?.takeIf { it.isNotBlank() }?.let { return it }
    val runtimeDir = resolvedXdgRuntimeDir() ?: return null
    return if (IoFile("$runtimeDir/wayland-0").exists()) "wayland-0" else null
}

// Apply all three to a Test task (call once per task, not per property).
fun Test.configureDisplayEnv() {
    resolvedDisplay()?.let { environment("DISPLAY", it) }
    resolvedWaylandDisplay()?.let { environment("WAYLAND_DISPLAY", it) }
    resolvedXdgRuntimeDir()?.let { environment("XDG_RUNTIME_DIR", it) }
}

// Configure JVM test task for Compose Desktop UI tests
tasks.named<Test>("jvmTest") {
    // Make the canonical SteleDatabase.sq path available so MigrationRunnerSchemaSyncTest
    // can auto-derive the set of expected tables without a manually-maintained list.
    systemProperty(
        "stelekit.sq.file",
        file("src/commonMain/sqldelight/dev/stapler/stelekit/db/SteleDatabase.sq").absolutePath
    )
    // Lets GraphContentDemoFileSystemWiringTest statically verify the effectiveFileSystem
    // wiring in App.kt without mounting the composable (mounting StelekitApp/GraphContent end
    // to end crashes SkikoComposeUiTest with "Unsupported concurrent change during composition"
    // even with no demo graph involved — a pre-existing test-harness limitation, not a bug in
    // App.kt itself).
    systemProperty(
        "stelekit.appkt.file",
        file("src/commonMain/kotlin/dev/stapler/stelekit/ui/App.kt").absolutePath
    )
    // Same rationale as stelekit.appkt.file, widened to the whole ui/ package: GraphContent's
    // call sites have moved across GraphContent*.kt files as the composable has been split up,
    // so GraphContentDemoFileSystemWiringTest scans every file here rather than just App.kt.
    systemProperty(
        "stelekit.ui.dir",
        file("src/commonMain/kotlin/dev/stapler/stelekit/ui").absolutePath
    )

    // Component-gallery story filter (`GALLERY_FILTER=dialogs- ./gradlew ...`). Read through a provider
    // so the configuration cache is invalidated when the variable changes instead of replaying a stale value.
    systemProperty("gallery.filter", providers.environmentVariable("GALLERY_FILTER").orElse("").get())

    // BlockHound is installed programmatically via BlockHoundTestBase.installBlockHound().
    // The -javaagent approach (reactor.blockhound:blockhound) crashes on Java 21+ due to
    // ByteBuddy 1.12 JVMTI incompatibility. ByteBuddy's self-attach is used instead.
    jvmArgs(
        "-Djdk.attach.allowAttachSelf=true",
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
    )
    jvmArgs("-Djava.awt.headless=false")
    configureDisplayEnv()
    // Enable software rendering for CI environments
    environment("LIBGL_ALWAYS_SOFTWARE", System.getenv("LIBGL_ALWAYS_SOFTWARE") ?: "")
    environment("GALLIUM_DRIVER", System.getenv("GALLIUM_DRIVER") ?: "")

    // Show per-test timing and results in the console
    testLogging {
        events("PASSED", "FAILED", "SKIPPED")
        showExceptions = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT
        showCauses = true
        // Report how long each test takes
        showStandardStreams = false
    }
    // Print timing after each test using a listener
    addTestListener(object : org.gradle.api.tasks.testing.TestListener {
        override fun beforeSuite(suite: TestDescriptor) {}
        override fun afterSuite(suite: TestDescriptor, result: TestResult) {}
        override fun beforeTest(desc: TestDescriptor) {}
        override fun afterTest(desc: TestDescriptor, result: TestResult) {
            val ms = result.endTime - result.startTime
            if (ms > 1000) println("  SLOW (${ms}ms) ${desc.className}#${desc.name}")
        }
    })

    // Run non-Roborazzi tests in parallel (screenshot tests require AWT and must serialize)
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
}

// Fast task: unit + integration tests only, excludes screenshot rendering
tasks.register<Test>("jvmTestFast") {
    group = "verification"
    description = "Run all JVM tests except Roborazzi screenshot tests"
    classpath = tasks.named<Test>("jvmTest").get().classpath
    testClassesDirs = tasks.named<Test>("jvmTest").get().testClassesDirs

    systemProperty(
        "stelekit.sq.file",
        file("src/commonMain/sqldelight/dev/stapler/stelekit/db/SteleDatabase.sq").absolutePath
    )
    systemProperty(
        "stelekit.appkt.file",
        file("src/commonMain/kotlin/dev/stapler/stelekit/ui/App.kt").absolutePath
    )
    systemProperty(
        "stelekit.ui.dir",
        file("src/commonMain/kotlin/dev/stapler/stelekit/ui").absolutePath
    )

    jvmArgs(
        "-Djdk.attach.allowAttachSelf=true",
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
    )
    jvmArgs("-Djava.awt.headless=false")
    configureDisplayEnv()
    environment("LIBGL_ALWAYS_SOFTWARE", System.getenv("LIBGL_ALWAYS_SOFTWARE") ?: "")
    environment("GALLIUM_DRIVER", System.getenv("GALLIUM_DRIVER") ?: "")

    exclude("**/*Screenshot*", "**/*Roborazzi*", "**/screenshots/**")
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)

    testLogging {
        events("PASSED", "FAILED", "SKIPPED")
        showExceptions = true
    }
    addTestListener(object : org.gradle.api.tasks.testing.TestListener {
        override fun beforeSuite(suite: TestDescriptor) {}
        override fun afterSuite(suite: TestDescriptor, result: TestResult) {}
        override fun beforeTest(desc: TestDescriptor) {}
        override fun afterTest(desc: TestDescriptor, result: TestResult) {
            val ms = result.endTime - result.startTime
            if (ms > 500) println("  SLOW (${ms}ms) ${desc.className}#${desc.name}")
        }
    })
}

// ── graph load TTI profiling ────────────────────────────────────────────────
// Runs GraphLoadTimingTest with JFR recording enabled.
// Usage:  ./gradlew :kmp:jvmTestProfile -PgraphPath=/path/to/your/graph
// Output: kmp/build/reports/graph-load.jfr
//         kmp/build/reports/graph-load.collapsed  (CPU collapsed stacks — LLM-friendly, diffable)
//         kmp/build/reports/flamegraph.html        (interactive flamegraph)
tasks.register<Test>("jvmTestProfile") {
    group = "verification"
    description = "Profile graph load TTI with JFR + async-profiler wall-clock. Usage: -PgraphPath=/your/graph"
    // doLast references project.layout and captures rootProject — incompatible with config cache.
    notCompatibleWithConfigurationCache("jvmTestProfile captures project reference for JFR/flamegraph processing")

    classpath = tasks.named<Test>("jvmTest").get().classpath
    testClassesDirs = tasks.named<Test>("jvmTest").get().testClassesDirs

    val graphPath   = (project.findProperty("graphPath")   as? String).orEmpty()
    val benchConfig = (project.findProperty("benchConfig") as? String) ?: "XLARGE"
    val safLatency  = (project.findProperty("safLatency")  as? String) ?: "false"
    systemProperty("STELEKIT_GRAPH_PATH",       graphPath)
    systemProperty("STELEKIT_BENCH_CONFIG",     benchConfig)
    systemProperty("stelekit.benchmark.saf",    safLatency)
    systemProperty("benchmark.output.dir", layout.buildDirectory.dir("reports").get().asFile.absolutePath)

    filter {
        includeTestsMatching("dev.stapler.stelekit.benchmark.GraphLoadTimingTest")
        includeTestsMatching("dev.stapler.stelekit.benchmark.UserSessionBenchmarkTest")
    }

    val jfrFile     = layout.buildDirectory.file("reports/graph-load.jfr").get().asFile
    val wallJfrFile = layout.buildDirectory.file("reports/graph-load-wall.jfr").get().asFile

    // Standard JFR recording: captures allocation events for the alloc flamegraph.
    jvmArgs(
        "-Djava.awt.headless=true",
        "-XX:+FlightRecorder",
        "-XX:StartFlightRecording=filename=${jfrFile.absolutePath},settings=profile,dumponexit=true",
    )

    // Wall-clock profiling via async-profiler agent: sends SIGPROF to ALL threads at a
    // fixed interval (including threads blocked in native IO, sleep, or park), giving a
    // true wall-time picture of where the benchmark spends time. This is the right mode
    // for IO-bound workloads like SQLite where CPU sampling misses blocked native calls.
    //
    // Search order: -PapLib override → CI tarball path → Homebrew macOS → Linux system.
    // Pass -PapLib=/path/to/libasyncProfiler.so to override (also set by scripts/benchmark-local.sh).
    val apLib = ((project.findProperty("apLib") as? String)?.let { IoFile(it) }
        ?: listOf(
            IoFile(rootProject.rootDir, "async-profiler-4.4-linux-x64/lib/libasyncProfiler.so"),
            IoFile("/opt/homebrew/lib/libasyncProfiler.dylib"),
            IoFile("/usr/local/lib/libasyncProfiler.dylib"),
            IoFile("/usr/local/lib/libasyncProfiler.so"),
        ).firstOrNull { it.exists() })
        ?.takeIf { it.exists() }

    if (apLib != null) {
        jvmArgs("-agentpath:${apLib.absolutePath}=start,event=wall,interval=10ms,file=${wallJfrFile.absolutePath}")
    }

    testLogging {
        events("PASSED", "FAILED", "SKIPPED")
        showStandardStreams = true
    }

    doLast {
        val htmlFile = jfrFile.resolveSibling("flamegraph.html")
        println("\n── JFR written to: ${jfrFile.absolutePath}")
        if (apLib != null) println("   Wall JFR:        ${wallJfrFile.absolutePath}")

        // Auto-convert to collapsed stacks + HTML if jfrconv is available.
        val jfrconvPath = listOf("jfrconv", "/opt/homebrew/bin/jfrconv", "/usr/local/bin/jfrconv")
            .firstOrNull { cmd ->
                runCatching { ProcessBuilder("which", cmd).start().waitFor() == 0 }.getOrDefault(false)
            }

        val allocCollapsedFile = jfrFile.resolveSibling("graph-load-alloc.collapsed")
        val cpuCollapsedFile   = jfrFile.resolveSibling("graph-load-cpu.collapsed")
        val wallThreadsFile    = jfrFile.resolveSibling("graph-load-wall-threads.collapsed")
        val cpuThreadsFile     = jfrFile.resolveSibling("graph-load-cpu-threads.collapsed")

        // Helper: filter per-thread collapsed stacks to DefaultDispatcher-worker-* only
        // and strip the "[ThreadName];" prefix so flamegraph.pl gets standard format.
        fun filterToCoroutineThreads(threadsFile: IoFile, out: IoFile, fallback: () -> Unit) {
            val filtered = threadsFile.readLines()
                .filter { it.startsWith("[DefaultDispatcher-worker-") }
                .map { it.substringAfter("];") }
                .filter { it.isNotBlank() }
            if (filtered.isNotEmpty()) out.writeText(filtered.joinToString("\n"))
            else fallback()
            threadsFile.delete()
        }

        fun runCmd(vararg args: String) {
            ProcessBuilder(*args).inheritIO().start().waitFor()
        }

        if (jfrconvPath != null) {
            // Alloc flamegraph from standard JFR (allocation events are unaffected by profiling mode)
            runCmd(jfrconvPath, "--alloc", "-o", "collapsed", "$jfrFile", "$allocCollapsedFile")
            runCmd(jfrconvPath, "--alloc", "$jfrFile", "$htmlFile")

            // CPU/wall flamegraph: prefer wall-clock from async-profiler if available, fall
            // back to JFR CPU samples. Both are filtered to coroutine worker threads.
            if (wallJfrFile.exists()) {
                runCmd(jfrconvPath, "--wall", "--threads", "-o", "collapsed", "$wallJfrFile", "$wallThreadsFile")
                if (wallThreadsFile.exists()) {
                    filterToCoroutineThreads(wallThreadsFile, cpuCollapsedFile) {
                        runCmd(jfrconvPath, "--wall", "-o", "collapsed", "$wallJfrFile", "$cpuCollapsedFile")
                    }
                }
            } else {
                runCmd(jfrconvPath, "--threads", "-o", "collapsed", "$jfrFile", "$cpuThreadsFile")
                if (cpuThreadsFile.exists()) {
                    filterToCoroutineThreads(cpuThreadsFile, cpuCollapsedFile) {
                        cpuThreadsFile.copyTo(cpuCollapsedFile, overwrite = true)
                    }
                }
            }

            val cpuMode = if (wallJfrFile.exists()) "wall-clock, coroutine threads" else "CPU samples, coroutine threads"
            println("   Alloc stacks:    $allocCollapsedFile")
            println("   CPU stacks:      $cpuCollapsedFile ($cpuMode)")
            println("   Flamegraph HTML: $htmlFile")
        } else {
            println("   Install async-profiler for flamegraph conversion: brew install async-profiler")
            println("   Manual alloc: jfrconv --alloc -o collapsed $jfrFile $allocCollapsedFile")
            if (wallJfrFile.exists())
                println("   Manual wall:  jfrconv --wall --threads -o collapsed $wallJfrFile $wallThreadsFile && grep '^\\[DefaultDispatcher-worker-' $wallThreadsFile | sed 's/^\\[[^]]*\\];//' > $cpuCollapsedFile")
        }

        // Generate timestamped benchmark summary JSON
        val reportsDir = layout.buildDirectory.dir("reports").get().asFile
        val scriptFile = IoFile(temporaryDir, "gen_benchmark_summary.py")
        scriptFile.writeText("""
import sys, json, os, subprocess, datetime, collections

root_dir = sys.argv[1]
reports_dir = sys.argv[2]

data = {}
for name in ["benchmark-load", "benchmark-jank"]:
    f = os.path.join(reports_dir, f"{name}.json")
    if os.path.exists(f):
        with open(f) as fh: data.update(json.load(fh))

def parse_collapsed_stacks(filepath, top_n=10):
    frame_counts = collections.Counter()
    total = 0
    with open(filepath) as f:
        for line in f:
            line = line.strip()
            if not line: continue
            parts = line.rsplit(" ", 1)
            if len(parts) == 2:
                stack, count_str = parts
                try: count = int(count_str)
                except ValueError: continue
                leaf = stack.split(";")[-1]
                frame_counts[leaf] += count
                total += count
    result = []
    if total > 0:
        for frame, count in frame_counts.most_common(top_n):
            result.append({"frame": frame, "samples": count, "pct": round(count * 100.0 / total, 1)})
    return result

hotspots = []
alloc_collapsed = os.path.join(reports_dir, "graph-load-alloc.collapsed")
if os.path.exists(alloc_collapsed):
    hotspots = parse_collapsed_stacks(alloc_collapsed)

cpu_hotspots = []
cpu_collapsed_file = os.path.join(reports_dir, "graph-load-cpu.collapsed")
if os.path.exists(cpu_collapsed_file):
    cpu_hotspots = parse_collapsed_stacks(cpu_collapsed_file)

query_stats = []
qs_file = os.path.join(reports_dir, "benchmark-query-stats.json")
if os.path.exists(qs_file):
    try:
        with open(qs_file) as fh: query_stats = json.load(fh)
    except Exception: pass

try:
    sha = subprocess.check_output(["git", "rev-parse", "--short", "HEAD"], cwd=root_dir).decode().strip()
except Exception:
    sha = "unknown"
try:
    branch = subprocess.check_output(["git", "rev-parse", "--abbrev-ref", "HEAD"], cwd=root_dir).decode().strip()
except Exception:
    branch = "unknown"

now = datetime.datetime.now(datetime.timezone.utc)
timestamp = now.strftime("%Y-%m-%d %H:%M:%S UTC")
file_slug = now.strftime("%Y-%m-%d_%Hh%Mm%Ss")

summary = {"timestamp": timestamp, "gitSha": sha, "branch": branch}
summary.update(data)
summary["allocHotspots"] = hotspots
summary["cpuHotspots"] = cpu_hotspots
summary["queryStats"] = query_stats

history_dir = os.path.join(root_dir, "benchmarks", "history")
os.makedirs(history_dir, exist_ok=True)
out_file = os.path.join(history_dir, f"{file_slug}_{sha}.json")
with open(out_file, "w") as f:
    json.dump(summary, f, indent=2)
print(out_file)
""".trimIndent())
        ProcessBuilder("python3", scriptFile.absolutePath, project.rootDir.absolutePath, reportsDir.absolutePath)
            .inheritIO().start().waitFor()
        scriptFile.delete()
    }
}

// ── library stats ("Spotify Wrapped" for your knowledge graph) ─────────────
// Usage: ./gradlew :kmp:graphStats -PgraphPath=/path/to/your/logseq
tasks.register<Test>("graphStats") {
    group = "verification"
    description = "Print library stats. Usage: -PgraphPath=/your/logseq"

    classpath = tasks.named<Test>("jvmTest").get().classpath
    testClassesDirs = tasks.named<Test>("jvmTest").get().testClassesDirs

    val graphPath = (project.findProperty("graphPath") as? String).orEmpty()
    systemProperty("STELEKIT_GRAPH_PATH", graphPath)

    filter {
        includeTestsMatching("dev.stapler.stelekit.stats.LibraryWrappedTest")
    }

    testLogging {
        events("PASSED", "FAILED", "SKIPPED")
        showStandardStreams = true
    }
}

// Docs that `stelekit sketch skill|format|schema|grid-script` prints; same resource paths as Bazel's //:sketch_cli_docs.
tasks.named<ProcessResources>("jvmProcessResources") {
    from(rootProject.projectDir) {
        include(
            "docs/agents/sketch-from-photo/SKILL.md",
            "docs/agents/sketch-from-photo/grid.py",
            "docs/reference/sketch-format-v2.md",
            "docs/reference/sketch-scene-v2.schema.json",
        )
    }
}

compose.desktop {
    application {
        mainClass = "dev.stapler.stelekit.desktop.MainKt"
        nativeDistributions {
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Dmg, org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi, org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb, org.jetbrains.compose.desktop.application.dsl.TargetFormat.Rpm)
            // Pass -PbuildVariant=dev to produce stelekit-dev.app / stelekit-dev-*.dmg
            // so test builds coexist with the release install.
            val buildVariant = (findProperty("buildVariant") as? String)?.takeIf { it.isNotBlank() }
            packageName = if (buildVariant != null) "stelekit-$buildVariant" else "stelekit"
            // Compose Desktop requires MAJOR > 0. Map 0.x.y → 1.x.y for package metadata;
            // the public version (tag, APK, release title) remains 0.x.y.
            val rawVersion = (findProperty("appVersion") as? String ?: "0.1.0")
            val parts = rawVersion.split(".")
            packageVersion = if ((parts.firstOrNull()?.toIntOrNull() ?: 1) == 0)
                "1.${parts.drop(1).joinToString(".")}" else rawVersion
            jvmArgs("-Dapp.version=$rawVersion")
            jvmArgs("-Dapp.gitCommit=${resolveGitCommitNow()}")
            modules("java.sql")
            macOS {
                iconFile.set(project.file("src/jvmMain/resources/icons/icon.icns"))
                bundleID = if (buildVariant != null) "dev.stapler.stelekit.$buildVariant" else "dev.stapler.stelekit"
            }
            linux {
                iconFile.set(project.file("src/jvmMain/resources/icons/icon.png"))
            }
            windows {
                iconFile.set(project.file("src/jvmMain/resources/icons/icon.png"))
            }
        }
    }
}

// Alias runApp to desktopRun for convenience
tasks.register("runApp") {
    dependsOn("run")
}

// JavaExec tasks (run, runSync) default to the Gradle daemon's own JVM, which tracks
// org.gradle.java.home in the user's ~/.gradle/gradle.properties — not the project's
// jvmToolchain(21). If the daemon JVM is older than 21, the JavaExec fails with
// UnsupportedClassVersionError even though compilation (which always resolves its own
// JDK 21 toolchain) succeeded. Pin both tasks to a real JDK 21 launcher explicitly.
val jdk21Launcher = project.extensions.getByType(JavaToolchainService::class.java)
    .launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) }

// ── SteleKit headless sync CLI ───────────────────────────────────────────────
// Run with: ./gradlew :kmp:runSync -Pargs="--graph /path/to/graph"
tasks.register<JavaExec>("runSync") {
    group = "application"
    description = "Run the SteleKit headless sync CLI"
    classpath = kotlin.jvm().compilations["main"].output.allOutputs +
                kotlin.jvm().compilations["main"].runtimeDependencyFiles
    mainClass.set("dev.stapler.stelekit.cli.SyncMainKt")
    javaLauncher.set(jdk21Launcher)
    val argsStr = project.findProperty("args") as String? ?: ""
    args = argsStr.split(" ").filter { it.isNotBlank() }
    dependsOn("jvmJar")
}

// ── SteleKit headless sketch CLI (agents: render, validate, describe, build v2 sheets) ──
// One-off:  ./gradlew :kmp:runSketchCli -Pargs="describe /abs/path/sheet.v2.json"   (args split on spaces)
// Real use: scripts/sketch-cli <command> ...   (builds once, then runs `java -cp` so quoting and paths are exact)
tasks.register<JavaExec>("runSketchCli") {
    group = "application"
    description = "Run the SteleKit sketch CLI (see docs/reference/sketch-format-v2.md)"
    classpath = kotlin.jvm().compilations["main"].output.allOutputs +
                kotlin.jvm().compilations["main"].runtimeDependencyFiles
    mainClass.set("dev.stapler.stelekit.cli.SketchCliKt")
    javaLauncher.set(jdk21Launcher)
    jvmArgs("-Djava.awt.headless=true", "--add-opens=java.base/java.lang=ALL-UNNAMED")
    val argsStr = project.findProperty("args") as String? ?: ""
    args = argsStr.split(" ").filter { it.isNotBlank() }
    dependsOn("jvmJar")
}

// Writes the runtime classpath that scripts/sketch-cli feeds to `java -cp`.
tasks.register("sketchCliClasspath") {
    group = "application"
    description = "Write kmp/build/sketch-cli/classpath.txt for scripts/sketch-cli"
    val cp = kotlin.jvm().compilations["main"].output.allOutputs + kotlin.jvm().compilations["main"].runtimeDependencyFiles
    val outFile = layout.buildDirectory.file("sketch-cli/classpath.txt")
    inputs.files(cp)
    outputs.file(outFile)
    dependsOn("jvmMainClasses")
    doLast {
        val f = outFile.get().asFile
        f.parentFile.mkdirs()
        f.writeText(cp.files.joinToString(File.pathSeparator) { it.absolutePath })
    }
}

// ── Detekt static analysis ──────────────────────────────────────────────────
detekt {
    config.setFrom(file("config/detekt/detekt.yml"))
    buildUponDefaultConfig = true
    baseline = file("config/detekt/baseline.xml")
    // Analyse all KMP source sets; generated SQLDelight code is excluded via config
    source.setFrom(
        "src/commonMain/kotlin",
        "src/jvmCommonMain/kotlin",
        "src/jvmMain/kotlin",
        "src/androidMain/kotlin",
        "src/iosMain/kotlin",
    )
}

tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach {
    // Detekt analyzes src/commonMain/kotlin directly (not through a compile task), so it needs
    // its own explicit dependency on generateDemoFileSystem — Gradle's task-graph validation
    // flags this as an undeclared implicit dependency otherwise (the generator writes
    // DemoFileSystem.kt into that same source directory; see generateDemoFileSystem's other
    // wiring above for compile tasks and jvmTest).
    dependsOn(generateDemoFileSystem)
    jvmTarget = "21"
    reports {
        html.required.set(true)
        sarif.required.set(true)
        txt.required.set(false)
        xml.required.set(false)
        md.required.set(false)
    }
}

// Load the custom rule set compiled from buildSrc, plus Compose-specific rules
dependencies {
    detektPlugins(files("${rootProject.projectDir}/buildSrc/build/libs/buildSrc.jar"))
    detektPlugins("io.nlopez.compose.rules:detekt:0.4.27")
    // Core library desugaring for Android — required by JGit 5.13.x (java.time, java.util.stream, etc.)
    // Must be at module root level (not inside kotlin { sourceSets { } })
    "coreLibraryDesugaring"("com.android.tools:desugar_jdk_libs:2.1.4")
}

// ── Documentation coverage gate ──────────────────────────────────────────────
// Verifies every Screen has a demo-graph page and a website /docs page.
// DemoGraphCoverageTest + WebsiteDocsCoverageTest + DemoFileSystemSyncTest all
// run inside jvmTest; generateDemoFileSystem is already a dependency of jvmTest
// (wired above) so DemoFileSystemSyncTest always finds the generated file.
tasks.register("checkDocCoverage") {
    group = "verification"
    description = "Assert every Screen has a demo-graph page, website /docs page, " +
        "and that DemoFileSystem.kt is in sync. Subsumes generateDemoFileSystem + jvmTest."
    dependsOn("generateDemoFileSystem", "jvmTest")
}

// ── Local CI check ───────────────────────────────────────────────────────────
// Mirrors the four Gradle jobs in .github/workflows/ci.yml.
// README sync (scripts/generate-readme.sh) must be run separately.
// On headless Linux, wrap with: xvfb-run --auto-servernum ./gradlew ciCheck
//
// Always compiles instrumented test sources for all available platforms so type
// errors in androidTest/ are caught locally without needing a device.
//
// Instrumented tests require a connected device or emulator — opt in explicitly:
//   ./gradlew ciCheck -PciInstrumentedTests
//
// iOS compile tasks require macOS + Xcode and are skipped on Linux.
tasks.register("ciCheck") {
    group = "verification"
    description = "Run all Gradle CI checks locally. Pass -PciInstrumentedTests to also run connectedDebugAndroidTest."
    dependsOn(
        ":kmp:detekt",
        ":kmp:jvmTest",
        ":kmp:testDebugUnitTest",
        ":androidApp:assembleDebug",
        ":kmp:checkDocCoverage",
        // Always compile instrumented test sources — catches type errors without needing a device.
        ":androidApp:compileDebugAndroidTestKotlin",
        // Always compile WASM test sources — catches JVM-only API leaking into commonTest.
        ":kmp:compileTestKotlinWasmJs",
    )
    // Instrumented tests: opt-in via -PciInstrumentedTests (configuration-cache-safe).
    if (project.hasProperty("ciInstrumentedTests")) {
        dependsOn(":androidApp:connectedDebugAndroidTest")
    }
}

// ── always-on JFR profiling for desktop run ─────────────────────────────────
// Every `./gradlew :kmp:run` records a JFR session and converts it to collapsed
// stacks (CPU + alloc) via a finalizer task that runs even on Ctrl+C.
//
// Output: kmp/build/profiles/run-<timestamp>.jfr
//         kmp/build/profiles/run-<timestamp>-cpu.collapsed
//         kmp/build/profiles/run-<timestamp>-alloc.collapsed
//
// convertLastProfile can also be invoked manually:
//   ./gradlew :kmp:convertLastProfile
afterEvaluate {
    val profilesDir = layout.buildDirectory.dir("profiles").get().asFile
    // Pointer file written by the run task's doFirst so the finalizer can find
    // the JFR regardless of whether doLast ran.
    val latestJfrPointer = IoFile(profilesDir, "latest.jfr.path")

    val asyncProfilerLib = listOf(
        "/home/linuxbrew/.linuxbrew/lib/libasyncProfiler.so",
        "/usr/local/lib/libasyncProfiler.so",
        "/opt/homebrew/lib/libasyncProfiler.so",
        "/opt/homebrew/lib/libasyncProfiler.dylib",
        // IntelliJ IDEA bundled async-profiler (JetBrains Toolbox install)
        System.getProperty("user.home") + "/.local/share/JetBrains/Toolbox/apps/intellij-idea-ultimate/lib/async-profiler/amd64/libasyncProfiler.so",
        System.getProperty("user.home") + "/.local/share/JetBrains/Toolbox/apps/intellij-idea-ce/lib/async-profiler/amd64/libasyncProfiler.so",
    ).firstOrNull { IoFile(it).exists() }

    // ── conversion finalizer (runs even on Ctrl+C) ───────────────────────────
    val convertLastProfile = tasks.register("convertLastProfile") {
        group = "profiling"
        description = "Convert the most recent JFR profile to collapsed stacks. Runs automatically after :run."
        notCompatibleWithConfigurationCache("runs external jfrconv process and uses project APIs at execution time")
        doLast {
            val jfrconvPath = listOf("jfrconv", "/opt/homebrew/bin/jfrconv", "/usr/local/bin/jfrconv")
                .firstOrNull { cmd -> runCatching { ProcessBuilder("which", cmd).start().waitFor() == 0 }.getOrDefault(false) }
            val jfr = latestJfrPointer.takeIf { it.exists() }
                ?.readText()?.trim()?.let { IoFile(it) }
                ?: (profilesDir.listFiles { f: IoFile -> f.extension == "jfr" }
                    ?.maxByOrNull { it.name })
            if (jfr == null || !jfr.exists()) {
                println("── convertLastProfile: no JFR file found in $profilesDir")
                return@doLast
            }

            println("── JFR saved: ${jfr.absolutePath}  (${jfr.length() / 1024}KB)")

            if (jfrconvPath == null) {
                println("── (Install async-profiler for conversion: brew install async-profiler)")
                return@doLast
            }

            val stem = jfr.nameWithoutExtension
            val cpuCollapsed   = jfr.resolveSibling("$stem-cpu.collapsed")
            val allocCollapsed = jfr.resolveSibling("$stem-alloc.collapsed")

            // --cpu reads profiler.ExecutionSample (async-profiler agent events).
            // If the agent wasn't active the file will be empty — detect and warn.
            ProcessBuilder(jfrconvPath, "--cpu",   "-o", "collapsed", "$jfr", "$cpuCollapsed").inheritIO().start().waitFor()
            if (cpuCollapsed.length() == 0L) {
                cpuCollapsed.delete()
                println("── CPU stacks:   (empty — async-profiler agent was not active)")
            } else {
                println("── CPU stacks:   $cpuCollapsed")
            }

            ProcessBuilder(jfrconvPath, "--alloc", "-o", "collapsed", "$jfr", "$allocCollapsed").inheritIO().start().waitFor()
            if (allocCollapsed.exists() && allocCollapsed.length() > 0) println("── Alloc stacks: $allocCollapsed")

            // Prune: keep the 20 most recent .jfr files and their collapsed siblings.
            val allJfr = (profilesDir.listFiles { f: IoFile -> f.extension == "jfr" } ?: emptyArray())
                .sortedByDescending { it.name }
            allJfr.drop(20).forEach { old ->
                old.delete()
                (profilesDir.listFiles { f: IoFile -> f.name.startsWith(old.nameWithoutExtension) && f != old } ?: emptyArray())
                    .forEach { it.delete() }
            }
        }
    }

    val resolvedAppVersion: String = resolveAppVersion()

    tasks.named<JavaExec>("run") {
        notCompatibleWithConfigurationCache("uses project.findProperty at execution time")
        // finalizedBy runs convertLastProfile even if run fails or is cancelled (Ctrl+C).
        finalizedBy(convertLastProfile)
        // The Compose Desktop plugin already sets `executable` directly (to the Gradle
        // daemon's own java binary) rather than using the lazy `javaLauncher` property, so
        // setting `javaLauncher` here conflicts ("Toolchain from `executable` property does
        // not match toolchain from `javaLauncher` property"). Override `executable` itself
        // with the resolved JDK 21 binary instead.
        setExecutable(jdk21Launcher.get().executablePath.asFile.absolutePath)
        systemProperty("app.version", resolvedAppVersion)
        systemProperty("app.gitCommit", resolveGitCommitNow())

        // Dev/test launches must never point at the real default graph path — running
        // alongside an already-open real install (or repeated dev sessions) lets independent
        // JVM processes contend for the same SQLite file, and silently bloats its WAL over
        // time (observed: 5GB WAL for a 722MB db). Use an isolated scratch copy instead,
        // seeded once from the real graph so dev testing has realistic content.
        val devGraphDir = layout.buildDirectory.dir("devGraph").get().asFile
        systemProperty("stelekit.devGraphPath", devGraphDir.absolutePath)
        // Isolates SQLite db files (DriverFactory.jvmDatabaseDirectory) and the settings/graph-
        // registry prefs file (PlatformSettings) from the real app-data directory — otherwise
        // the persisted "last active graph" there overrides stelekit.devGraphPath above.
        val devDataDir = layout.buildDirectory.dir("devData").get().asFile
        systemProperty("stelekit.devDataDir", devDataDir.absolutePath)

        doFirst {
            if (!devGraphDir.exists()) {
                val realGraphDir = IoFile(System.getProperty("user.home"), "Documents/stelekit")
                if (realGraphDir.exists()) {
                    println("── Seeding dev graph: copying $realGraphDir -> $devGraphDir")
                    try {
                        realGraphDir.copyRecursively(devGraphDir)
                    } catch (e: Exception) {
                        // A partial copy would otherwise sit at devGraphDir forever — the
                        // !devGraphDir.exists() guard above means it's never retried on a later
                        // run. Delete the partial copy so the next `run` invocation re-seeds.
                        devGraphDir.deleteRecursively()
                        throw GradleException(
                            "Failed to seed dev graph from $realGraphDir to $devGraphDir. " +
                                "Deleted the partial copy — rerun the task to retry.",
                            e,
                        )
                    }
                } else {
                    devGraphDir.mkdirs()
                }
            }

            val ts = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(Date())
            val jfr = IoFile(profilesDir, "run-$ts.jfr").also { it.parentFile.mkdirs() }

            // Write pointer file before the JVM starts so the finalizer can find
            // the JFR path even if the process is killed before doLast.
            latestJfrPointer.writeText(jfr.absolutePath)

            val jfrArgs = mutableListOf(
                "-XX:+FlightRecorder",
                // disk=true writes repository chunks continuously — data survives SIGKILL.
                "-XX:StartFlightRecording=filename=${jfr.absolutePath},settings=profile,disk=true,dumponexit=true",
            )
            if (asyncProfilerLib != null) {
                // wall-clock sampling captures all threads regardless of CPU state,
                // exposing DB waits, IO blocks, and lock contention that cpu-mode misses.
                // jfrsync injects profiler.ExecutionSample into the JFR stream so
                // jfrconv --cpu reads the wall samples alongside JFR built-in events.
                jfrArgs += "-agentpath:$asyncProfilerLib=start,event=wall,jfrsync=profile"
                println("── async-profiler wall-clock agent active")
            } else {
                println("── async-profiler not found; CPU profile will be empty (install: brew install async-profiler)")
            }
            jvmArgs(jfrArgs)
            println("── JFR profiling active → ${jfr.absolutePath}")

            if (project.findProperty("fpsOverlay") != null) {
                jvmArgs("-Dskiko.fps.enabled=true")
                println("── Skia FPS overlay active (pass -PfpsOverlay to enable)")
            }
        }
    }
}

sqldelight {
    databases {
        create("SteleDatabase") {
            packageName.set("dev.stapler.stelekit.db")
            generateAsync.set(true)
            srcDirs("src/commonMain/sqldelight")
        }
        create("TelemetryDatabase") {
            packageName.set("dev.stapler.stelekit.db")
            generateAsync.set(true)
            srcDirs("src/commonMain/sqldelightTelemetry")
        }
    }
}


android {
    compileSdk = 36
    namespace = "dev.stapler.stelekit"

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        // coreLibraryDesugar enables Java 8+ API compatibility for JGit 5.13.x on older Android APIs
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric downloads android-all jars at test time and has no 429 backoff of its own; repo1.maven.org
        // rate-limits shared CI egress. Google's GCS mirror of Central serves the same artifacts with higher limits.
        unitTests.all {
            it.systemProperty("robolectric.dependency.repo.id", "central-gcs-mirror")
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
        }
    }

    packaging {
        resources {
            // Both org.eclipse.jgit and org.eclipse.jgit.ssh.jsch include plugin.properties;
            // exclude it to prevent duplicate-resource merge failure in test APKs.
            excludes += "plugin.properties"
        }
    }

    lint {
        // LogDetector causes an OOM (Metaspace) when analyzing AndroidLogSink.kt —
        // this is a known lint tooling bug triggered by certain Kotlin when-expressions.
        disable += setOf("LogConditional", "LongLogTag", "LogTagMismatch")
    }
}

// ── Jacoco Code Coverage Configuration ──────────────────────────────────────────
jacoco {
    toolVersion = "0.8.12"
}

tasks.register<JacocoReport>("jacocoTestReport") {
    dependsOn("jvmTest")
    reports {
        xml.required.set(true)
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/html"))
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/jacoco.xml"))
    }
    val classesTree = fileTree("${layout.buildDirectory.get()}/classes/kotlin/jvm/main")
    sourceDirectories.setFrom(files("src/commonMain/kotlin", "src/jvmCommonMain/kotlin", "src/jvmMain/kotlin"))
    classDirectories.setFrom(files(classesTree))
    executionData.setFrom(fileTree(layout.buildDirectory.get()).include("jacoco/jvmTest.exec", "outputs/unit_test_code_coverage/**/*.exec"))
}

// ── Change-scoped quality gates: incremental coverage + mutation ─────────────
// Keyed off files changed vs diffCoverage.base (default origin/main). Run
// `./gradlew :kmp:diffCoverage -PdiffCoverage.selectTests` to run only the tests tied to changed
// code (a test is tied if it names a changed type, shares its package, or is `<Stem>*Test`).
// Properties: diffCoverage.base, diffCoverage.threshold (80), mutate.threshold (80),
// mutate.classes / mutate.tests (override derivation), mutate.maxClasses (40).
// Why selection: the canonical suite runs under Bazel (no JaCoCo) and full Gradle jvmTest has
// OOM/hang history on 2-core runners (release.yml `test-kmp-jvm`). Android/iOS/wasm-only source
// has no JVM bytecode, so diff-cover does not gate it (androidMain is the exception: Robolectric
// tests are measured via jacocoAndroidTestReport).
val diffBase = providers.gradleProperty("diffCoverage.base").orElse("origin/main")
val diffThreshold = providers.gradleProperty("diffCoverage.threshold").orElse("80")
val selectChangedTests = providers.gradleProperty("diffCoverage.selectTests").isPresent

// Fails closed: a failed git call must not look like "nothing changed", which would pass the gate.
private fun gitLines(vararg args: String): List<String> {
    val errFile = IoFile.createTempFile("git-stderr", ".txt")
    try {
        val proc = ProcessBuilder("git", *args).directory(rootProject.projectDir)
            .redirectError(errFile).start()
        val out = proc.inputStream.bufferedReader().readLines()
        val exit = proc.waitFor()
        if (exit != 0) {
            throw GradleException("git ${args.joinToString(" ")} failed ($exit): ${errFile.readText().trim()}")
        }
        return out.filter { it.isNotBlank() }
    } finally {
        errFile.delete()
    }
}

// Repo-relative paths changed vs the merge-base: committed, staged, unstaged and untracked.
val changedFiles: List<String> by lazy {
    val base = gitLines("merge-base", "HEAD", diffBase.get()).firstOrNull()
        ?: throw GradleException("no merge-base between HEAD and ${diffBase.get()}")
    (gitLines("diff", "--name-only", "--diff-filter=ACMR", base) +
        gitLines("ls-files", "--others", "--exclude-standard")).distinct()
}

private val mainSrcRegex = Regex("""^kmp/src/(commonMain|jvmCommonMain|jvmMain|androidMain)/kotlin/(.+)\.kt$""")
private val testSrcRegex = Regex("""^kmp/src/(commonTest|businessTest|jvmTest|androidUnitTest)/kotlin/(.+)\.kt$""")

/** `package.FileStem` for a Kotlin file, using its `package` line (file stem ~ main class name). */
private fun qualifiedStem(path: String): String? {
    val f = rootProject.file(path)
    if (!f.isFile) return null
    val pkg = f.useLines { lines ->
        lines.firstOrNull { it.startsWith("package ") }?.removePrefix("package ")?.trim()
    } ?: return null
    return "$pkg.${f.nameWithoutExtension}"
}

private fun testSourceFiles(sets: List<String>): List<IoFile> =
    sets.flatMap { set -> fileTree("src/$set/kotlin").matching { include("**/*.kt") }.files }

private fun relativeToRoot(f: IoFile): String = f.relativeTo(rootProject.projectDir).invariantSeparatorsPath

/**
 * Matches a test source to the changed main classes when it names one (`\bStem\b`), lives in the
 * same package, or is called `<Stem>*Test`. Name-only matching misses files with no top-level
 * type (MarkdownMerge.kt holds functions only), hence the package rule.
 */
private class TestRelevance(mainClasses: List<String>) {
    private val stems = mainClasses.map { it.substringAfterLast('.') }.toSet()
    private val packages = mainClasses.map { it.substringBeforeLast('.') }.toSet()
    private val word = if (stems.isEmpty()) null
        else Regex("""\b(${stems.joinToString("|") { Regex.escape(it) }})\b""")

    fun matches(testFile: IoFile, testPackage: String?): Boolean =
        testPackage in packages ||
            stems.any { testFile.nameWithoutExtension.startsWith(it) && testFile.nameWithoutExtension.endsWith("Test") } ||
            (word != null && word.containsMatchIn(testFile.readText()))
}

// androidMain is included so a change there selects its Robolectric (androidUnitTest) tests; the
// Android JaCoCo report below is what measures it.
val changedMainClasses: List<String> by lazy {
    changedFiles.filter { mainSrcRegex.matches(it) }.mapNotNull { qualifiedStem(it) }
}

// PIT mutates JVM bytecode only, so androidMain classes are never mutation targets.
val changedJvmMainClasses: List<String> by lazy {
    changedFiles.filter { mainSrcRegex.matches(it) && !it.startsWith("kmp/src/androidMain/") }
        .mapNotNull { qualifiedStem(it) }
}

// Test classes that are changed themselves, or related to a changed main type (see TestRelevance).
val changedTestClasses: List<String> by lazy {
    val changedTests = changedFiles.filter { testSrcRegex.matches(it) }.toSet()
    if (changedMainClasses.isEmpty() && changedTests.isEmpty()) return@lazy emptyList()
    val relevance = TestRelevance(changedMainClasses)
    testSourceFiles(listOf("commonTest", "businessTest", "jvmTest", "androidUnitTest"))
        .mapNotNull { f ->
            val qualified = qualifiedStem(relativeToRoot(f)) ?: return@mapNotNull null
            qualified.takeIf {
                relativeToRoot(f) in changedTests || relevance.matches(f, qualified.substringBeforeLast('.'))
            }
        }
        .filter { it.substringAfterLast('.').endsWith("Test") }
        .distinct()
}

// PIT runs the JVM test pool only, so mutating a class whose tests live solely in androidUnitTest
// (Robolectric) scores it 0% on a pool that never exercises it. Those classes are still gated by
// diffCoverage; only mutation targets are narrowed to classes some JVM test relates to.
val mutationTargetClasses: List<String> by lazy {
    val jvmTests = testSourceFiles(listOf("commonTest", "businessTest", "jvmTest"))
        .map { it to qualifiedStem(relativeToRoot(it))?.substringBeforeLast('.') }
    changedJvmMainClasses.filter { main ->
        val relevance = TestRelevance(listOf(main))
        jvmTests.any { (file, pkg) -> relevance.matches(file, pkg) }
    }
}

/** Restricts a Test task to [selected] classes; an empty list pins a no-op pattern, not the whole suite. */
private fun Test.runOnlySelected(selected: List<String>) {
    filter {
        isFailOnNoMatchingTests = false
        selected.forEach { includeTestsMatching("$it*") }
        if (selected.isEmpty()) includeTestsMatching("dev.stapler.stelekit.__no_changed_tests__")
    }
}

if (selectChangedTests) {
    // Resolved eagerly into locals so the Test task closure captures plain values, not the script.
    val selected = changedTestClasses
    val mainCount = changedMainClasses.size
    val baseRef = diffBase.get()
    tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach { runOnlySelected(selected) }
    tasks.named<Test>("jvmTest") {
        doFirst {
            logger.lifecycle(
                "diffCoverage: ${selected.size} test class(es) selected for $mainCount " +
                    "changed main class(es) vs $baseRef: $selected"
            )
        }
        runOnlySelected(selected)
    }
}

// ScenePainterPixelTest renders offscreen ImageBitmaps, which on Android need Robolectric native graphics;
// commonTest cannot carry @RunWith, so Android runs the same fixture via ScenePainterAndroidTest (androidUnitTest).
tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
    filter { excludeTestsMatching("dev.stapler.stelekit.sketch.v2.ScenePainterPixelTest") }
    filter { excludeTestsMatching("dev.stapler.stelekit.ui.sketch.v2.StripIconDrawTest") }
}

// AllAndroidUnitTests lists every class for Bazel; Gradle discovers them itself and would run each twice.
tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
    exclude("dev/stapler/stelekit/AllAndroidUnitTests.class")
}

// Android captures use bare file names; this keeps them in build/outputs/roborazzi. Desktop tests pass full paths,
// so the setting must not reach jvmTest. Only Bazel compares against the committed references.
tasks.withType<Test>().matching { it.name.startsWith("test") && it.name.endsWith("UnitTest") }.configureEach {
    systemProperty("roborazzi.record.filePathStrategy", "relativePathFromRoborazziContextOutputDirectory")
}

// Robolectric loads app classes through its own classloader; without these the JaCoCo agent
// records nothing for them. Screens whose tests live in androidUnitTest are only measurable this way.
tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
    extensions.configure<JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
}

// Android unit-test coverage is a separate report: the android-compiled commonMain classes differ
// from the JVM ones, so JaCoCo cannot bundle both. diff-cover unions the two XML files.
tasks.register<JacocoReport>("jacocoAndroidTestReport") {
    dependsOn("testDebugUnitTest")
    reports {
        xml.required.set(true)
        html.required.set(false)
        xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/jacoco-android.xml"))
    }
    classDirectories.setFrom(
        fileTree("${layout.buildDirectory.get()}/tmp/kotlin-classes/debug") {
            exclude("**/R.class", "**/R$*.class", "**/BuildConfig.*")
        }
    )
    sourceDirectories.setFrom(files("src/commonMain/kotlin", "src/androidMain/kotlin"))
    executionData.setFrom(fileTree(layout.buildDirectory.get()).include("jacoco/testDebugUnitTest.exec"))
}

val diffCoverageDir = layout.buildDirectory.dir("reports/diff-coverage")
tasks.register<Exec>("diffCoverage") {
    group = "verification"
    description = "Fail if changed executable lines (vs diffCoverage.base) are covered below diffCoverage.threshold %."
    dependsOn("jacocoTestReport", "jacocoAndroidTestReport")
    // Reads script-level git state at execution time; not worth plumbing through the cache.
    notCompatibleWithConfigurationCache("diffCoverage derives its inputs from git state")
    // With test selection on and no changed main classes, no test runs, so there is no JaCoCo data
    // to report and nothing to gate (docs-only and test-only PRs).
    val nothingToGate = selectChangedTests && changedMainClasses.isEmpty()
    onlyIf { !nothingToGate }
    workingDir = rootProject.projectDir
    val xml =layout.buildDirectory.file("reports/jacoco/jacoco.xml")
    val outDir = diffCoverageDir
    doFirst {
        outDir.get().asFile.mkdirs()
        val report = xml.get().asFile
        val androidReport = layout.buildDirectory.file("reports/jacoco/jacoco-android.xml").get().asFile
        // An Android-only diff can select no JVM tests, so only the Android report exists; either one is enough.
        val reports = listOfNotNull(report.takeIf { it.isFile }, androidReport.takeIf { it.isFile })
        check(reports.isNotEmpty()) { "No JaCoCo XML at $report or $androidReport — run jvmTest or testDebugUnitTest first" }
        val roots = listOf("commonMain", "jvmCommonMain", "jvmMain", "androidMain").map { "kmp/src/$it/kotlin" }
        commandLine(
            listOf(
                "uvx", "--from", "diff-cover==10.6.0", "diff-cover") + reports.map { it.absolutePath } + listOf(
                "--compare-branch", diffBase.get(),
                "--fail-under", diffThreshold.get(),
                "--include-untracked",
                "--include", "kmp/src/*Main/kotlin/**/*.kt",
                "--format", "markdown:${outDir.get().file("diff-coverage.md").asFile.absolutePath}," +
                    "html:${outDir.get().file("index.html").asFile.absolutePath}",
                "--src-roots",
            ) + roots
        )
    }
}

// ── Mutation testing (PIT) ───────────────────────────────────────────────────
// Line coverage says a line ran; mutation score says a test would notice if it were wrong.
// Target classes default to the main classes changed vs diffCoverage.base (see above); override
// with -Pmutate.classes='dev.stapler.stelekit.git.*'. Report: kmp/build/reports/pitest/index.html.
// Kotlin bytecode yields some equivalent/noise mutants (inline functions, null-check intrinsics)
// — read survivors, don't chase 100%.
val pitest: Configuration by configurations.creating
dependencies {
    pitest("org.pitest:pitest-command-line:1.17.4")
}

tasks.register<JavaExec>("mutationTest") {
    group = "verification"
    description = "Run PIT mutation testing against the classes changed vs diffCoverage.base and report the score."
    dependsOn("jvmTestClasses")
    notCompatibleWithConfigurationCache("mutationTest derives its targets from git state")
    val testCompilation = kotlin.jvm().compilations["test"]
    val runtimeClasspath = files(testCompilation.output.allOutputs, testCompilation.runtimeDependencyFiles)
    val targetClasses = providers.gradleProperty("mutate.classes").orElse(
        provider { mutationTargetClasses.joinToString(",") { "$it*" } }
    )
    val targetTests = providers.gradleProperty("mutate.tests").orElse(
        provider { changedTestClasses.joinToString(",") { "$it*" } }
    )
    val maxClasses = providers.gradleProperty("mutate.maxClasses").map { it.toInt() }.orElse(40)
    val sourceRoots = files("src/commonMain/kotlin", "src/jvmCommonMain/kotlin", "src/jvmMain/kotlin")
    val reportDir = layout.buildDirectory.dir("reports/pitest")
    val threshold = providers.gradleProperty("mutate.threshold").orElse("80")
    timeout.set(Duration.ofMinutes(providers.gradleProperty("mutate.timeoutMinutes").orElse("25").get().toLong()))
    onlyIf {
        val n = targetClasses.get().split(",").count { it.isNotBlank() }
        when {
            n == 0 -> { logger.lifecycle("mutationTest: no changed main classes vs ${diffBase.get()}; skipping"); false }
            targetTests.get().isBlank() -> { logger.lifecycle("mutationTest: no tests reference the changed classes; skipping"); false }
            n > maxClasses.get() -> { logger.lifecycle("mutationTest: $n changed classes exceeds mutate.maxClasses=${maxClasses.get()}; skipping"); false }
            else -> true
        }
    }
    classpath = pitest
    mainClass.set("org.pitest.mutationtest.commandline.MutationCoverageReport")
    javaLauncher.set(jdk21Launcher)
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "--reportDir", reportDir.get().asFile.absolutePath,
            "--targetClasses", targetClasses.get(),
            // Tests live in the same packages as the code under test; never mutate the tests.
            "--excludedClasses", "*Test,*Test$*,*TestFixtures*,*.testsupport.*,*ComposableSingletons*",
            "--targetTests", targetTests.get(),
            "--sourceDirs", sourceRoots.files.filter { it.exists() }.joinToString(",") { it.absolutePath },
            "--classPath", runtimeClasspath.files.filter { it.exists() }.joinToString(",") { it.absolutePath },
            "--outputFormats", "HTML,XML",
            "--timestampedReports", "false",
            "--threads", providers.gradleProperty("mutate.threads").orElse("4").get(),
            // Mutants that hang a coroutine/test are the dominant cost: kill them fast instead of
            // waiting PIT's default 4s + 25% per timed-out mutant, and cap per-class mutant count.
            "--timeoutConst", providers.gradleProperty("mutate.timeoutConstMs").orElse("2000").get(),
            "--timeoutFactor", "1.25",
            "--maxMutationsPerClass", providers.gradleProperty("mutate.maxMutationsPerClass").orElse("150").get(),
            "--mutationThreshold", threshold.get(),
            "--failWhenNoMutations", "false",
            // PIT forks its own JVM, so the source-path properties jvmTest sets (read by
            // MigrationRunnerSchemaSyncTest and GraphContentDemoFileSystemWiringTest) must be repeated here.
            "--jvmArgs", listOf(
                "-Xmx2g",
                "-Dstelekit.sq.file=${file("src/commonMain/sqldelight/dev/stapler/stelekit/db/SteleDatabase.sq").absolutePath}",
                "-Dstelekit.appkt.file=${file("src/commonMain/kotlin/dev/stapler/stelekit/ui/App.kt").absolutePath}",
                "-Dstelekit.ui.dir=${file("src/commonMain/kotlin/dev/stapler/stelekit/ui").absolutePath}",
            ).joinToString(","),
        )
    })
}

// One command for "did we lint, cover, and mutation-test what this change touched?"
tasks.register("qualityCheck") {
    group = "verification"
    description = "detekt + incremental coverage + mutation score for the files changed vs diffCoverage.base."
    dependsOn(":kmp:detekt", "diffCoverage", "mutationTest")
}
