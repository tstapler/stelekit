// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** The extension itself, bundled in the app as resources under `/browser-extension/`. */
internal object BrowserExtensionFiles {
    /** Follows from `key` in `browser-extension/manifest.json`, so an unpacked copy has it on every machine. */
    const val EXTENSION_ID = "kjnbigacjpmkgcbbadgjkmcfgiifnoaa"

    /** Every file the browser needs. A resource folder can't be listed, and `BrowserExtensionCliTest` checks this list. */
    val NAMES = listOf(
        "manifest.json", "background.js", "lib/clip.js",
        "icons/16.png", "icons/32.png", "icons/48.png", "icons/128.png",
    )

    fun copyTo(folder: Path) {
        for (name in NAMES) {
            val target = folder.resolve(name)
            Files.createDirectories(target.parent)
            val resource = checkNotNull(javaClass.getResourceAsStream("/browser-extension/$name")) { "$name is missing from this build" }
            resource.use { Files.copy(it, target, StandardCopyOption.REPLACE_EXISTING) }
        }
    }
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

/**
 * Registers the `stelekit` launcher as the extension's native messaging host, for this user only. Chrome keeps one
 * folder of host manifests per browser; a browser counts as installed when its data folder exists.
 */
internal class BrowserConnection(private val configRoot: Path, private val browsers: List<Browser>) {

    fun installedBrowsers(): List<Browser> = browsers.filter { Files.isDirectory(configRoot.resolve(it.folder)) }

    fun connect(launcher: Path): List<Browser> = installedBrowsers().onEach { browser ->
        val manifest = NativeHostManifest(
            name = HOST_NAME,
            description = "Saves pages from the browser to SteleKit",
            path = launcher.toString(),
            type = "stdio",
            allowedOrigins = listOf("chrome-extension://${BrowserExtensionFiles.EXTENSION_ID}/"),
        )
        val file = manifestFile(browser)
        Files.createDirectories(file.parent)
        Files.writeString(file, PRETTY.encodeToString(manifest))
    }

    fun disconnect(): List<Browser> = browsers.filter { Files.deleteIfExists(manifestFile(it)) }

    /** The launcher each connected browser would start. */
    fun connected(): Map<Browser, String> = browsers.mapNotNull { browser ->
        val file = manifestFile(browser).takeIf(Files::isRegularFile) ?: return@mapNotNull null
        val path = runCatching { PRETTY.decodeFromString<NativeHostManifest>(Files.readString(file)).path }
        browser to path.getOrDefault("an unreadable file: $file")
    }.toMap()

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
            Browser("Chrome for Testing", "google-chrome-for-testing"),
            Browser("Chromium", "chromium"),
            Browser("Brave", "BraveSoftware/Brave-Browser"),
            Browser("Microsoft Edge", "microsoft-edge"),
            Browser("Vivaldi", "vivaldi"),
        )

        private val MACOS = listOf(
            Browser("Google Chrome", "Google/Chrome"),
            Browser("Chrome for Testing", "Google/ChromeForTesting"),
            Browser("Chromium", "Chromium"),
            Browser("Brave", "BraveSoftware/Brave-Browser"),
            Browser("Microsoft Edge", "Microsoft Edge"),
            Browser("Vivaldi", "Vivaldi"),
        )

        /** Null on Windows: hosts are found through the registry there, and the packaged launcher has no stdin or stdout. */
        fun forThisSystem(os: String, home: Path, env: (String) -> String?): BrowserConnection? = when {
            os.startsWith("Windows") -> null
            os.startsWith("Mac") -> BrowserConnection(home.resolve("Library/Application Support"), MACOS)
            else -> BrowserConnection(env("XDG_CONFIG_HOME")?.takeIf { it.startsWith("/") }?.let(Path::of) ?: home.resolve(".config"), LINUX)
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
        Files.createDirectories(script.parent)
        Files.writeString(
            script,
            """
            #!/bin/sh
            # Written by `stelekit browser-extension install`. Chrome runs this to save a page to SteleKit.
            dir=${'$'}(mktemp -d) || exit 2
            trap 'rm -rf "${'$'}dir"' EXIT
            trap 'exit 130' INT TERM HUP
            TMPDIR="${'$'}dir" APPIMAGE_EXTRACT_AND_RUN=1 $quoted "${'$'}@"
            """.trimIndent() + "\n",
        )
        check(script.toFile().setExecutable(true)) { "Can't make $script a program" }
        return script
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
