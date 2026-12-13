package dev.stapler.stelekit.util

import platform.Foundation.NSThread
import kotlin.time.TimeSource

private val origin = TimeSource.Monotonic.markNow()

actual object PlatformTime {
    actual fun now(): Long = origin.elapsedNow().inWholeNanoseconds
    actual fun currentThreadName(): String =
        if (NSThread.isMainThread) "main" else NSThread.currentThread.name ?: "background"
}
