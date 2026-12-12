package dev.stapler.stelekit.performance

import kotlinx.serialization.Serializable

@Serializable
actual class DeviceInfo actual constructor(
    actual val platform: String,
    actual val osVersion: String,
    actual val deviceModel: String,
    actual val availableRamMb: Long,
    actual val appVersion: String,
    actual val gitCommit: String
)

actual fun getDeviceInfo(): DeviceInfo = DeviceInfo(
    platform = "JVM / Desktop",
    osVersion = System.getProperty("os.version") ?: "unknown",
    deviceModel = System.getProperty("os.arch") ?: "unknown",
    availableRamMb = Runtime.getRuntime().maxMemory() / (1024 * 1024),
    appVersion = System.getProperty("app.version") ?: bundledVersion() ?: "dev",
    gitCommit = System.getProperty("app.gitCommit") ?: "unknown"
)

// version.txt is on the classpath only for `bazel run //kmp:desktop_app` (packaged builds set -Dapp.version).
private fun bundledVersion(): String? =
    DeviceInfo::class.java.getResourceAsStream("/version.txt")?.bufferedReader()?.use { it.readText().trim() }?.ifEmpty { null }
