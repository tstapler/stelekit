// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path

private const val USAGE = """Usage: stelekit browser-extension <command>

  install [--host /path/to/stelekit]   connect your browsers and unpack the extension (run again after moving SteleKit)
  status                               show which browsers are connected
  remove                               disconnect your browsers"""

/** `stelekit browser-extension <command>`, or null when the app should start normally. */
internal fun browserExtensionArgs(args: Array<String>): List<String>? =
    if (args.firstOrNull() == "browser-extension") args.drop(1) else null

internal fun runBrowserExtensionCli(args: List<String>): Int {
    val home = Path.of(System.getProperty("user.home"))
    val connection = BrowserConnection.forThisSystem(System.getProperty("os.name"), home, System::getenv)
    if (connection == null) {
        System.err.println("The browser extension doesn't work with SteleKit on Windows yet.")
        return 1
    }
    return BrowserExtensionCli(
        connection = connection,
        dataFolder = home.resolve(".stelekit"),
        launcher = installedLauncher(System.getProperty("jpackage.app-path"), System::getenv),
    ).run(args)
}

internal class BrowserExtensionCli(
    private val connection: BrowserConnection,
    dataFolder: Path,
    private val launcher: Launcher?,
    private val out: PrintStream = System.out,
    private val err: PrintStream = System.err,
) {
    private val extensionFolder = dataFolder.resolve("browser-extension")
    private val hostScript = dataFolder.resolve("browser-host")

    fun run(args: List<String>): Int = when {
        args == listOf("install") -> install(launcher)
        args.size == 3 && args[0] == "install" && args[1] == "--host" -> install(Launcher(Path.of(args[2])))
        args == listOf("status") -> status()
        args == listOf("remove") -> remove()
        else -> fail(USAGE)
    }

    private fun install(launcher: Launcher?): Int {
        val host = launcher?.path
        val problem = when {
            host == null -> "Can't tell where SteleKit is installed. Name it: stelekit browser-extension install --host /path/to/stelekit"
            !host.isAbsolute -> "The browser needs a full path, not $host"
            !Files.isExecutable(host) -> "$host isn't a program that can be started"
            connection.installedBrowsers().isEmpty() -> "Found no Chrome or Chromium browser. Start it once, then run this again."
            else -> null
        }
        if (launcher == null || problem != null) return fail(problem.orEmpty())

        val browsers = connection.connect(launcher.forBrowser(hostScript))
        BrowserExtensionFiles.copyTo(extensionFolder)
        out.println(
            """
            Connected to SteleKit: ${browsers.joinToString { it.name }}

            Now add the extension, once in each browser:
              1. Open chrome://extensions and turn on "Developer mode".
              2. Click "Load unpacked" and choose this folder (it is hidden, so paste the path):
                 $extensionFolder

            Updating? Press the reload arrow on "Save to SteleKit" in chrome://extensions.
            """.trimIndent(),
        )
        return 0
    }

    private fun status(): Int {
        val connected = connection.connected()
        if (connected.isEmpty()) out.println("No browser is connected. Run: stelekit browser-extension install")
        for ((browser, path) in connected) out.println("${browser.name}: starts $path")
        return 0
    }

    private fun remove(): Int {
        val browsers = connection.disconnect()
        Files.deleteIfExists(hostScript)
        out.println(
            if (browsers.isEmpty()) "No browser was connected."
            else "Disconnected: ${browsers.joinToString { it.name }}. Remove \"Save to SteleKit\" in chrome://extensions too.",
        )
        return 0
    }

    private fun fail(message: String): Int {
        err.println(message)
        return 1
    }
}
