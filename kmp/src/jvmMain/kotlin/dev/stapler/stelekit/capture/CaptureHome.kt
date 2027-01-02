// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

/**
 * The folder that other programs and the app share for captures. A development copy that keeps its data elsewhere
 * (`stelekit.devDataDir`) has its own, so it can't take captures meant for the real notes.
 */
internal fun captureHome(): String = System.getProperty("stelekit.devDataDir") ?: "${System.getProperty("user.home")}/.stelekit"
