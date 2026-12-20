// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class) // cinterop bindings

package dev.stapler.stelekit.llm

// Story 5.5c: replaces the Epic 1 placeholder (`null`) with the real Foundation Models
// Swift-shim-backed implementation. [IosOnDeviceLlmProvider] itself is always constructible —
// see its doc comment for why iOS unavailability is expressed via checkAvailability() rather
// than a null return here (unlike Android's ML-Kit-init-can-fail case). The `LlmProvider?`
// return type is kept to match the `expect fun` signature in commonMain exactly.
//
// Compiled and linked by ci-ios.yml (//kmp/ios:kmp_klib) but never run on a device; this depends on the
// cinterop-generated `shim.foundationmodels.FoundationModelsShim` binding. See iosApp/README.md.
actual fun platformOnDeviceLlmProvider(): LlmProvider? = IosOnDeviceLlmProvider()
