// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

/** What the user points with: [FINE] a mouse, [COARSE] a finger. Fixed for the life of the process. */
enum class PointerClass { FINE, COARSE }

expect fun primaryPointerClass(): PointerClass
