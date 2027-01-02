// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/** The extension itself, bundled in the app as resources under `/browser-extension/`. */
internal object BrowserExtensionFiles {
    /** Follows from `key` in `browser-extension/manifest.json`, so an unpacked copy has it on every machine. */
    const val EXTENSION_ID = "kjnbigacjpmkgcbbadgjkmcfgiifnoaa"

    /** Every file the browser needs. A resource folder can't be listed, and `BrowserExtensionCliTest` checks this list. */
    val NAMES = listOf(
        "manifest.json", "background.js", "lib/clip.js", "lib/messages.js",
        "help.html", "help.css", "help.js", COMMAND,
        "icons/16.png", "icons/32.png", "icons/48.png", "icons/128.png",
    )

    /** [ownCommand] connects a browser on this computer; the help page shows it instead of one per way of installing. */
    fun copyTo(folder: Path, ownCommand: String) {
        unlink(folder)
        for (name in NAMES - COMMAND) {
            val resource = checkNotNull(javaClass.getResourceAsStream("/browser-extension/$name")) { "$name is missing from this build" }
            writePrivately(folder.resolve(name), resource.use { it.readBytes() })
        }
        writeCommand(folder, ownCommand)
    }

    /** Only the command, in a copy that is there; the browser reads it anew each time the help page opens. */
    fun updateCommand(folder: Path, ownCommand: String) {
        if (Files.isRegularFile(folder.resolve(COMMAND))) writeCommand(folder, ownCommand)
    }

    private fun writeCommand(folder: Path, ownCommand: String) =
        writePrivately(folder.resolve(COMMAND), Json.encodeToString(OwnCommand(ownCommand)).toByteArray())

    /** Deletes what [copyTo] wrote and the folders that are empty then. Anything else in there is somebody's own. */
    fun deleteFrom(folder: Path) {
        unlink(folder)
        for (name in NAMES) Files.deleteIfExists(folder.resolve(name))
        for (sub in NAMES.map { folder.resolve(it).parent }.toSet().sortedByDescending { it.nameCount }) {
            if (Files.isDirectory(sub) && Files.list(sub).use { it.findAny().isEmpty }) Files.delete(sub)
        }
    }

    /** A link that someone made, say to the source code, is ours to remove; the files behind it aren't. */
    private fun unlink(folder: Path) {
        if (Files.isSymbolicLink(folder)) Files.delete(folder)
    }

    private const val COMMAND = "command.json"

    @Serializable
    private class OwnCommand(val command: String)
}

/** For this user's eyes only, like everything under `~/.stelekit`: it says which programs the browser may start. */
private fun writePrivately(file: Path, content: ByteArray, program: Boolean = false) {
    Files.createDirectories(file.parent)
    Files.write(file, content)
    if ("posix" !in file.fileSystem.supportedFileAttributeViews()) return
    Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(if (program) "rwx------" else "rw-------"))
}

/** What Chrome reads to learn which program may be started, and for which extension. */
@Serializable
internal data class NativeHostManifest(
    val name: String,
    val description: String,
    val path: String,
    val type: String,
    @SerialName("allowed_origins") val allowedOrigins: List<String>,
)

/** A Chromium-family browser; [folder] is its data folder under [BrowserConnection.configRoot]. */
internal data class Browser(val name: String, val folder: String)

/** What a connected browser would start. [isThere] is false after SteleKit was moved or removed. */
internal data class Connection(val browser: Browser, val program: Path?, val isThere: Boolean)

/**
 * Registers the `stelekit` launcher as the extension's native messaging host, for this user only. Chrome keeps one
 * folder of host manifests per browser; a browser counts as installed when its data folder exists.
 */
internal class BrowserConnection(
    private val configRoot: Path,
    private val browsers: List<Browser>,
    /** Data folders of browsers in a sandbox that lets them start no other program, by the browser's name. */
    private val sandboxed: Map<Path, String> = emptyMap(),
) {

    fun installedBrowsers(): List<Browser> = browsers.filter { Files.isDirectory(configRoot.resolve(it.folder)) }

    fun sandboxedBrowsers(): List<String> = sandboxed.filterKeys(Files::isDirectory).values.distinct()

    fun connect(launcher: Path, to: List<Browser> = installedBrowsers()): List<Browser> = to.onEach { browser ->
        val manifest = NativeHostManifest(
            name = HOST_NAME,
            description = "Saves pages from the browser to SteleKit",
            path = launcher.toString(),
            type = "stdio",
            allowedOrigins = listOf("chrome-extension://${BrowserExtensionFiles.EXTENSION_ID}/"),
        )
        writePrivately(manifestFile(browser), PRETTY.encodeToString(manifest).toByteArray())
    }

    fun disconnect(): List<Browser> = browsers.filter { Files.deleteIfExists(manifestFile(it)) }

    fun connected(): List<Connection> = browsers.mapNotNull { browser ->
        val file = manifestFile(browser).takeIf(Files::isRegularFile) ?: return@mapNotNull null
        val program = runCatching { Path.of(PRETTY.decodeFromString<NativeHostManifest>(Files.readString(file)).path) }.getOrNull()
        Connection(browser, program, isThere = program != null && Launcher.startedBy(program).let(Files::isExecutable))
    }

    private fun manifestFile(browser: Browser): Path =
        configRoot.resolve(browser.folder).resolve("NativeMessagingHosts").resolve("$HOST_NAME.json")

    companion object {
        const val HOST_NAME = "dev.stapler.stelekit"

        private val PRETTY = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

        private val LINUX = listOf(
            Browser("Google Chrome", "google-chrome"),
            Browser("Google Chrome Beta", "google-chrome-beta"),
            Browser("Google Chrome Dev", "google-chrome-unstable"),
            Browser("Google Chrome Canary", "google-chrome-canary"),
            Browser("Chrome for Testing", "google-chrome-for-testing"),
            Browser("Chromium", "chromium"),
            Browser("Brave", "BraveSoftware/Brave-Browser"),
            Browser("Microsoft Edge", "microsoft-edge"),
            Browser("Vivaldi", "vivaldi"),
        )

        private val MACOS = listOf(
            Browser("Google Chrome", "Google/Chrome"),
            Browser("Google Chrome Beta", "Google/Chrome Beta"),
            Browser("Google Chrome Dev", "Google/Chrome Dev"),
            Browser("Google Chrome Canary", "Google/Chrome Canary"),
            Browser("Chrome for Testing", "Google/Chrome for Testing"),
            Browser("Chromium", "Chromium"),
            Browser("Brave", "BraveSoftware/Brave-Browser"),
            Browser("Microsoft Edge", "Microsoft Edge"),
            Browser("Vivaldi", "Vivaldi"),
        )

        private val SANDBOXED_ON_LINUX = mapOf(
            "snap/chromium" to "Chromium",
            "snap/brave" to "Brave",
            ".var/app/com.google.Chrome" to "Google Chrome",
            ".var/app/org.chromium.Chromium" to "Chromium",
            ".var/app/com.brave.Browser" to "Brave",
            ".var/app/com.microsoft.Edge" to "Microsoft Edge",
            ".var/app/com.vivaldi.Vivaldi" to "Vivaldi",
        )

        /** Null on Windows: hosts are found through the registry there, and the packaged launcher has no stdin or stdout. */
        fun forThisSystem(os: String, home: Path, env: (String) -> String?): BrowserConnection? = when {
            os.startsWith("Windows") -> null
            os.startsWith("Mac") -> BrowserConnection(home.resolve("Library/Application Support"), MACOS)
            else -> BrowserConnection(
                env("XDG_CONFIG_HOME")?.takeIf { it.startsWith("/") }?.let(Path::of) ?: home.resolve(".config"),
                LINUX,
                SANDBOXED_ON_LINUX.mapKeys { (folder, _) -> home.resolve(folder) },
            )
        }
    }
}

/** The program a browser starts; [unpacksItself] when it is an AppImage that runs from a copy in the temp folder. */
internal data class Launcher(val path: Path, val unpacksItself: Boolean = false) {

    /**
     * What to register with the browser. An AppImage that unpacks itself needs a script of its own, written to [script]:
     * every start shares one folder per version and deletes it at the end, so saving a page would delete the files the
     * open app runs from. The browser doesn't pass on the variable that asks for unpacking either.
     */
    fun forBrowser(script: Path): Path {
        if (!unpacksItself) return path
        val quoted = "'" + path.toString().replace("'", "'\\''") + "'"
        val text =
            """
            #!/bin/sh
            # Written by `stelekit browser-extension install`. Chrome runs this to save a page to SteleKit.
            [ -x $quoted ] || { printf '$CANNOT_START'; exit 1; }
            dir=${'$'}(mktemp -d) || exit 2
            trap 'rm -rf "${'$'}dir"' EXIT
            trap 'exit 130' INT TERM HUP
            TMPDIR="${'$'}dir" APPIMAGE_EXTRACT_AND_RUN=1 $quoted "${'$'}@"
            """.trimIndent() + "\n"
        writePrivately(script, text.toByteArray(), program = true)
        return script
    }

    /** What to type to connect a browser to this program. One that unpacks itself gets a folder of its own, as above. */
    fun installCommand(): String {
        val quoted = path.toString().let { if (PLAIN_PATH.matches(it)) it else "'" + it.replace("'", "'\\''") + "'" }
        val start = if (unpacksItself) "TMPDIR=$(mktemp -d) APPIMAGE_EXTRACT_AND_RUN=1 $quoted" else quoted
        return "$start browser-extension install"
    }

    companion object {
        /** The reply of [BrowserHost] for when there is no program to give it: its length in four bytes, then the JSON. */
        private val CANNOT_START = Json.encodeToString(BrowserClipReply.failed("cannot-start")).let { json ->
            ByteBuffer.allocate(Int.SIZE_BYTES).order(ByteOrder.nativeOrder()).putInt(json.length).array()
                .joinToString("") { "\\%03o".format(it) } + json
        }

        private val PLAIN_PATH = Regex("[\\w./+@%:,-]+")
        private val STARTED_BY_SCRIPT = Regex("APPIMAGE_EXTRACT_AND_RUN=1 '(.*)' \"\\$@\"")

        /** The program behind [registered]: itself, or the one that the script from [forBrowser] starts. */
        fun startedBy(registered: Path): Path {
            val isScript = Files.isRegularFile(registered) && Files.size(registered) < MAX_SCRIPT_BYTES
            val script = if (isScript) Files.readString(registered, Charsets.ISO_8859_1) else return registered
            val program = STARTED_BY_SCRIPT.find(script)?.groupValues?.get(1) ?: return registered
            return Path.of(String(program.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8).replace("'\\''", "'"))
        }

        private const val MAX_SCRIPT_BYTES = 4096
    }
}

/**
 * The installed launcher, or null when this process wasn't started by one (`bazel run`).
 *
 * An AppImage runs from a folder that is made afresh each time, so its own file is used; the variable alone isn't trusted,
 * because a terminal that is itself an AppImage passes its own on. Homebrew keeps every version in its own folder, so its
 * link to the current one is used, and an update doesn't disconnect the browsers.
 */
internal fun installedLauncher(appPath: String?, env: (String) -> String?): Launcher? {
    if (appPath == null) return null
    val mount = env("APPDIR")
    val appImage = env("APPIMAGE")?.takeIf {
        mount != null && appPath.startsWith(mount.trimEnd(File.separatorChar) + File.separatorChar)
    }
    val path = (appImage ?: appPath).replace(HOMEBREW_VERSION, "/opt/$1/")
    return Launcher(Path.of(path).toAbsolutePath(), unpacksItself = appImage != null && !env("APPIMAGE_EXTRACT_AND_RUN").isNullOrEmpty())
}

private val HOMEBREW_VERSION = Regex("/Cellar/([^/]+)/[^/]+/")
