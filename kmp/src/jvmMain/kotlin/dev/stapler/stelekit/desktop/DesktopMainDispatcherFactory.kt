// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
@file:OptIn(InternalCoroutinesApi::class)

package dev.stapler.stelekit.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.internal.MainDispatcherFactory
import kotlinx.coroutines.swing.Swing

/**
 * Makes Swing the desktop `Dispatchers.Main`. Bazel's Maven resolution puts androidx `-android`
 * variants, and with them coroutines-android, on the desktop classpath; its factory outranks
 * Swing's and then fails for lack of `android.os.Looper`.
 */
class DesktopMainDispatcherFactory : MainDispatcherFactory {
    // Below kotlinx-coroutines-test's MAX_VALUE, so Dispatchers.setMain keeps working.
    override val loadPriority: Int = Int.MAX_VALUE - 1

    override fun createDispatcher(allFactories: List<MainDispatcherFactory>): MainCoroutineDispatcher =
        Dispatchers.Swing
}
