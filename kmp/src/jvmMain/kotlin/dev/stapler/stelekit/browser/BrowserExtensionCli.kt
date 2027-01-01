// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import dev.stapler.stelekit.logging.Logger
import java.io.IOException
import java.io.PrintStream
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path

private const val USAGE = """Usage: stelekit browser-extension <command>

Save pages, links and selected text from your browser to SteleKit.

  install         Connect your browsers and unpack the extension.
                  Run it again after you move or update SteleKit.
  status          Show which browsers are connected.
  remove          Disconnect your browsers and delete the unpacked extension.

  --host <path>   With install: the full path of the SteleKit program.
  --help          Show this text."""

/** `stelekit browser-extension <command>`, or null when the app should start normally. */
internal fun browserExtensionArgs(args: Array<String>): List<String>? =
    if (args.firstOrNull() == "browser-extension") args.drop(1) else null

internal fun runBrowserExtensionCli(args: List<String>): Int {
    val cli = browserExtensionCli()
    if (cli == null) {
        System.err.println("The browser extension doesn't work on Windows yet.")
        return 1
    }
    return cli.run(args)
}

/**
 * At the start of the app: a browser that was connected to a SteleKit that is no longer where it was (an AppImage has its
 * version in its name) is connected to this one. It touches nothing if no browser was ever connected, and a development
 * copy never takes over the installed app's connection.
 */
internal fun repairBrowserConnections() {
    if (System.getProperty("stelekit.devDataDir") != null) return
    try {
        val repaired = browserExtensionCli()?.repair().orEmpty()
        if (repaired.isNotEmpty()) Logger("BrowserConnection").info("Connected again after SteleKit moved: $repaired")
    } catch (e: IOException) {
        Logger("BrowserConnection").warn("Could not check the browsers' connection: ${e::class.simpleName}")
    }
}

/** Null on Windows. */
private fun browserExtensionCli(): BrowserExtensionCli? {
    val home = Path.of(System.getProperty("user.home"))
    val os = System.getProperty("os.name")
    val connection = BrowserConnection.forThisSystem(os, home, System::getenv) ?: return null
    return BrowserExtensionCli(
        connection = connection,
        dataFolder = home.resolve(".stelekit"),
        launcher = installedLauncher(System.getProperty("jpackage.app-path"), System::getenv),
        isMac = os.startsWith("Mac"),
    )
}

/** Every text here is settled in `project_plans/web-clipper/design/ux.md`, section 5. */
internal class BrowserExtensionCli(
    private val connection: BrowserConnection,
    dataFolder: Path,
    private val launcher: Launcher?,
    private val isMac: Boolean = false,
    private val out: PrintStream = System.out,
    private val err: PrintStream = System.err,
) {
    private val extensionFolder = dataFolder.resolve("browser-extension")
    private val hostScript = dataFolder.resolve("browser-host")

    fun run(args: List<String>): Int = try {
        runCommand(args)
    } catch (e: IOException) {
        fail("Couldn't write to ${(e as? FileSystemException)?.file ?: extensionFolder}.", "Check that the disk isn't full and that the folder is yours, then run this again.")
    }

    private fun runCommand(args: List<String>): Int = when {
        args == listOf("install") -> install(launcher)
        args.size == 3 && args[0] == "install" && args[1] == "--host" -> install(Launcher(Path.of(args[2])))
        args == listOf("status") -> status()
        args == listOf("remove") -> remove()
        args == listOf("--help") || args == listOf("-h") || args == listOf("help") -> 0.also { out.println(USAGE) }
        args.isEmpty() -> fail("Choose a command: install, status or remove.", "", USAGE)
        args[0] in setOf("install", "status", "remove") -> fail(USAGE)
        else -> fail("There is no command \"${args[0]}\".", "", USAGE)
    }

    fun repair(): List<String> {
        val program = launcher?.path?.takeIf(Files::isExecutable) ?: return emptyList()
        val moved = connection.connected().filterNot { it.isThere || it.program == program }.map { it.browser }
        if (moved.isNotEmpty()) {
            connection.connect(launcher.forBrowser(hostScript), moved)
            BrowserExtensionFiles.updateCommand(extensionFolder, launcher.installCommand())
        }
        return moved.map { it.name }
    }

    private fun install(launcher: Launcher?): Int {
        val path = launcher?.path ?: return fail(
            "Can't tell where SteleKit is installed. Add its full path:",
            "  stelekit browser-extension install --host /path/to/stelekit",
        )
        if (!path.isAbsolute) return fail("\"$path\" isn't a full path. Start it with a slash.")
        if (!Files.isRegularFile(path) || !Files.isExecutable(path)) return fail("\"$path\" isn't a program that can be started.")
        val sandboxed = connection.sandboxedBrowsers()
        if (connection.installedBrowsers().isEmpty()) {
            if (sandboxed.isEmpty()) {
                return fail("Found no Chrome, Chromium, Brave, Edge or Vivaldi.", "Start your browser once, then run this again.")
            }
            return fail(CANNOT_CONNECT, sandboxed.joinToString("\n") { "  $it" }, "Use a browser installed another way.")
        }

        val connected = connection.connect(launcher.forBrowser(hostScript))
        BrowserExtensionFiles.copyTo(extensionFolder, launcher.installCommand())
        print("Connected to SteleKit:", connected.map { it.name })
        if (sandboxed.isNotEmpty()) print(CANNOT_CONNECT, sandboxed)
        val load = if (isMac) {
            "Click \"Load unpacked\", press Cmd+Shift+G, paste this folder, press Enter:"
        } else {
            "Click \"Load unpacked\", press Ctrl+L, paste this folder and press Enter:"
        }
        out.println(
            """

            Now add the extension, once in each browser:
              1. Open chrome://extensions
              2. Turn on "Developer mode". Leave it on, or the extension stops working.
              3. $load
                 $extensionFolder
              4. Try it: right-click a page and choose "Save page to SteleKit".

            Updating? Press the reload arrow on "Save to SteleKit" in chrome://extensions.
            """.trimIndent(),
        )
        return 0
    }

    private fun status(): Int {
        val connections = connection.connected()
        if (connections.isEmpty()) {
            out.println("No browser is connected. To connect one, run:\n  ${installCommand()}")
            return 0
        }
        for (connection in connections) {
            val state = if (connection.isThere) "connected" else "SteleKit isn't where it was. Connect it again:\n  ${installCommand()}"
            out.println("${connection.browser.name}: $state")
        }
        out.println("This doesn't show whether the extension is added. See chrome://extensions.")
        return 0
    }

    private fun remove(): Int {
        val browsers = connection.disconnect()
        Files.deleteIfExists(hostScript)
        BrowserExtensionFiles.deleteFrom(extensionFolder)
        if (browsers.isEmpty()) {
            out.println("No browser was connected.")
            return 0
        }
        print("Disconnected from SteleKit:", browsers.map { it.name })
        out.println("The extension's files are deleted. Your notes are unchanged.")
        out.println("To finish, press \"Remove\" on \"Save to SteleKit\" in chrome://extensions.")
        return 0
    }

    private fun installCommand(): String = launcher?.installCommand() ?: "stelekit browser-extension install"

    private fun print(heading: String, names: List<String>) {
        out.println(heading)
        for (name in names) out.println("  $name")
    }

    private fun fail(vararg lines: String): Int {
        for (line in lines) err.println(line)
        return 1
    }

    private companion object {
        const val CANNOT_CONNECT = "Can't be connected (a Snap or Flatpak browser isn't allowed to start SteleKit):"
    }
}
