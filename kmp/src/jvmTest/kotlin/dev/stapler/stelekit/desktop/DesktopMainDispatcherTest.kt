// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
package dev.stapler.stelekit.desktop

import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The Bazel desktop classpath also carries coroutines-android, whose Main factory cannot start on a JVM. */
class DesktopMainDispatcherTest {
    @Test
    fun mainDispatcherRunsOnTheSwingEventThread() = runBlocking {
        val onEventThread = withTimeout(10_000) {
            withContext(Dispatchers.Main) { SwingUtilities.isEventDispatchThread() }
        }
        assertTrue(onEventThread)
    }
}
