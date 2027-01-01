// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.git

/**
 * The automatic retry pending after a paused sync (ADR-001 decision 14, ADR-008 decision 6).
 * [tryNumber] counts up from 1 for as long as the pause lasts; "Retry now" never moves it.
 */
data class PausedRetryInfo(val nextRetryAtMs: Long, val tryNumber: Int)
