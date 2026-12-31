// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

import dev.stapler.stelekit.platform.webMediaQueryMatches

actual fun primaryPointerClass(): PointerClass =
    if (webMediaQueryMatches("(pointer: coarse)")) PointerClass.COARSE else PointerClass.FINE
