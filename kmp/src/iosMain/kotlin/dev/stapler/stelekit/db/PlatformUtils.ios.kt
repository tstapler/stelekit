package dev.stapler.stelekit.db

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager

actual class PlatformUtils actual constructor() {
    // Matches DriverFactory.getDatabaseDirectory().
    actual fun getDatabaseDirectory(): String = "."

    actual fun getDatabasePath(graphId: String?): String {
        val name = if (graphId != null) "$GRAPH_DB_PREFIX$graphId$GRAPH_DB_SUFFIX" else "stelekit.db"
        return "${getDatabaseDirectory()}/$name"
    }

    @OptIn(ExperimentalForeignApi::class)
    actual fun migrateDatabaseFile(oldPath: String, newPath: String): Boolean =
        NSFileManager.defaultManager.moveItemAtPath(oldPath, toPath = newPath, error = null)

    actual fun mcpLauncherCommand(graphId: String): String = ""
}
