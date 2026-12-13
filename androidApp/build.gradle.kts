// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

val appVersionStr = (findProperty("appVersion") as? String ?: "0.1.0").removePrefix("v")
// Bug fix: shelling out to `git rev-parse` unconditionally made HEAD's SHA a configuration-cache
// input (providers.exec's stdout is a ValueSource Gradle must re-check every build), so every
// local commit invalidated the cache and forced a full reconfigure — for a value that's purely
// cosmetic (an About-screen display string, nothing reads it for correctness). Mirrors the same
// fix applied in kmp/build.gradle.kts's resolveGitCommit(): CI (which can pass -PgitCommit) gets
// the exact SHA; ordinary local/dev builds use a stable "dev" placeholder instead of invoking git.
val gitCommitHash = (findProperty("gitCommit") as? String)
    ?: if (System.getenv("CI") != null) {
        providers.exec {
            commandLine("git", "rev-parse", "--short=8", "HEAD")
            isIgnoreExitValue = true
        }.standardOutput.asText.getOrElse("unknown").trim().ifEmpty { "unknown" }
    } else {
        "dev"
    }
val versionParts = appVersionStr.split(".")
val vMajor = versionParts.getOrNull(0)?.toIntOrNull() ?: 0
val vMinor = versionParts.getOrNull(1)?.toIntOrNull() ?: 0
val vPatch = versionParts.getOrNull(2)?.toIntOrNull() ?: 0
// Encode semver as a monotonically increasing integer F-Droid uses to determine the latest APK.
// Formula: major*1_000_000 + minor*1_000 + patch (supports minor/patch up to 999).
// Coerced to ≥2 so all future APKs outrank every historical APK that was built with versionCode=1.
val computedVersionCode = (vMajor * 1_000_000 + vMinor * 1_000 + vPatch).coerceAtLeast(2)

android {
    namespace = "dev.stapler.stelekit.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.stapler.stelekit"
        minSdk = 26
        targetSdk = 36
        versionCode = computedVersionCode
        versionName = appVersionStr
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resValue("string", "git_commit_hash", gitCommitHash)
    }

    signingConfigs {
        create("release") {
            storeFile = System.getenv("ANDROID_KEYSTORE_PATH")?.let { file(it) }
            storePassword = System.getenv("ANDROID_STORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val releaseSigningConfig = signingConfigs.getByName("release")
            // Only apply signing when keystore env vars are present (i.e. in CI release builds)
            if (releaseSigningConfig.storeFile != null) {
                signingConfig = releaseSigningConfig
            }
        }
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            // Non-debuggable so profiling reflects real-world performance.
            // proguardFiles keeps class names readable in Perfetto traces.
            isDebuggable = false
            proguardFiles("proguard/benchmark-rules.proguard")
            // Tell Gradle to use the :kmp release variant when resolving the benchmark
            // build type — :kmp has no benchmark variant of its own.
            matchingFallbacks += listOf("release")
        }
    }

    packaging {
        resources {
            // Both org.eclipse.jgit and org.eclipse.jgit.ssh.jsch include plugin.properties;
            // exclude it to prevent duplicate-resource merge failure.
            excludes += "plugin.properties"
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        // Required for Robolectric to resolve the merged manifest (debugImplementation's
        // androidx.compose.ui:ui-test-manifest AndroidManifest.xml, which declares the
        // ComponentActivity createComposeRule() launches) — CaptureActivityTest.kt.
        unitTests.isIncludeAndroidResources = true
        // Robolectric downloads android-all jars at test time and has no 429 backoff of its own; repo1.maven.org
        // rate-limits shared CI egress. Google's GCS mirror of Central serves the same artifacts with higher limits.
        unitTests.all {
            it.systemProperty("robolectric.dependency.repo.id", "central-gcs-mirror")
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
        }
    }

    lint {
        // LogDetector causes an OOM (Metaspace) when analyzing AndroidLogSink.kt —
        // this is a known lint tooling bug triggered by certain Kotlin when-expressions.
        disable += setOf("LogConditional", "LongLogTag", "LogTagMismatch")
    }

    compileOptions {
        // JGit 5.13.x in :kmp uses java.time and other Java 8+ APIs — desugaring required here too
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        jvmToolchain(21)
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
    implementation(project(":kmp"))
    implementation("io.arrow-kt:arrow-core:2.2.1.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // CaptureSuggestionChip's leading icons (plan.md Task 3.1.1a) — Icons.Outlined.Link isn't in
    // the core material-icons-core artifact already pulled in transitively by material3.
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")
    implementation("androidx.car.app:app:1.7.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test-junit")) // the tests are shared with Bazel and use kotlin.test
    testImplementation("androidx.car.app:app-testing:1.7.0")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("androidx.test:core:1.6.1")
    // CaptureActivityTest.kt — Robolectric Compose UI tests (createComposeRule) and virtual-time
    // control over the post-save "Done" window's auto-finish timer.
    testImplementation("androidx.compose.ui:ui-test-junit4:1.10.6")
    testImplementation("androidx.compose.ui:ui-test-manifest:1.10.6")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.10.6")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.10.6")

}
