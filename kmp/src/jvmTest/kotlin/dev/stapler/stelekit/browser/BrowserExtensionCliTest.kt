// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Base64
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `stelekit browser-extension install|status|remove` against a temporary home folder. */
class BrowserExtensionCliTest {

    private val home: Path = Files.createTempDirectory("browser-extension-home")
    private val config: Path = home.resolve(".config")
    private val launcher: Path = Files.createTempFile(home, "stelekit", "").also { it.toFile().setExecutable(true) }
    private val folder: Path = home.resolve(".stelekit/browser-extension")
    private val printed = ByteArrayOutputStream()

    private fun run(vararg args: String, launcher: Launcher? = Launcher(this.launcher)): Int {
        printed.reset()
        val connection = assertNotNull(BrowserConnection.forThisSystem("Linux", home) { null })
        val print = PrintStream(printed, true, Charsets.UTF_8)
        return BrowserExtensionCli(connection, home.resolve(".stelekit"), launcher, out = print, err = print).run(args.toList())
    }

    private fun repair(launcher: Path?): List<String> {
        val connection = assertNotNull(BrowserConnection.forThisSystem("Linux", home) { null })
        return BrowserExtensionCli(connection, home.resolve(".stelekit"), launcher?.let(::Launcher)).repair()
    }

    private fun program(name: String): Path = Files.writeString(home.resolve(name), "").also { it.toFile().setExecutable(true) }

    private fun registered(browser: String): String =
        Json.parseToJsonElement(hostManifest(browser).readText()).jsonObject.getValue("path").jsonPrimitive.content

    private fun shownOnTheHelpPage(): String =
        Json.parseToJsonElement(folder.resolve("command.json").readText()).jsonObject.getValue("command").jsonPrimitive.content

    private fun hostManifest(browser: String): Path =
        config.resolve(browser).resolve("NativeMessagingHosts/dev.stapler.stelekit.json")

    @Test
    fun install_connects_only_the_browsers_that_are_there() {
        config.resolve("google-chrome").createDirectories()
        config.resolve("chromium").createDirectories()

        assertEquals(0, run("install"), printed.toString())

        for (browser in listOf("google-chrome", "chromium")) {
            val manifest = Json.parseToJsonElement(hostManifest(browser).readText()).jsonObject
            assertEquals("dev.stapler.stelekit", manifest.getValue("name").jsonPrimitive.content)
            assertEquals("stdio", manifest.getValue("type").jsonPrimitive.content)
            assertEquals(launcher.toString(), manifest.getValue("path").jsonPrimitive.content)
            assertEquals(
                listOf("chrome-extension://${BrowserExtensionFiles.EXTENSION_ID}/"),
                manifest.getValue("allowed_origins").jsonArray.map { it.jsonPrimitive.content },
            )
        }
        assertFalse(config.resolve("vivaldi").exists(), "a browser that isn't installed gets no folder")
        assertTrue("Connected to SteleKit:\n  Google Chrome\n  Chromium\n" in printed.toString() && folder.toString() in printed.toString(), printed.toString())
    }

    @Test
    fun the_unpacked_extension_has_every_file_its_manifest_names_and_the_allowed_id() {
        config.resolve("google-chrome").createDirectories()
        assertEquals(0, run("install"), printed.toString())

        val manifest = Json.parseToJsonElement(folder.resolve("manifest.json").readText()).jsonObject
        val worker = manifest.getValue("background").jsonObject.getValue("service_worker").jsonPrimitive.content
        val icons = manifest.getValue("icons").jsonObject.values.map { it.jsonPrimitive.content }
        val imports = Regex("from \"\\./([^\"]+)\"").findAll(folder.resolve(worker).readText()).map { it.groupValues[1] }
        for (name in listOf(worker, "help.html", "help.css", "help.js") + icons + imports) assertTrue(folder.resolve(name).exists(), name)

        val key = Base64.getDecoder().decode(manifest.getValue("key").jsonPrimitive.content)
        val hash = MessageDigest.getInstance("SHA-256").digest(key).take(16)
        val id = hash.flatMap { b -> listOf(b.toInt() shr 4 and 15, b.toInt() and 15) }.joinToString("") { ('a' + it).toString() }
        assertEquals(BrowserExtensionFiles.EXTENSION_ID, id)
    }

    @Test
    fun remove_undoes_install() {
        config.resolve("google-chrome").createDirectories()
        run("install")
        run("status")
        assertTrue("Google Chrome: connected" in printed.toString(), printed.toString())

        assertEquals(0, run("remove"))
        assertFalse(hostManifest("google-chrome").exists())
        assertFalse(folder.exists())
        run("status")
        assertTrue("No browser is connected" in printed.toString())
    }

    @Test
    fun install_explains_what_is_missing_and_changes_nothing() {
        assertEquals(1, run("install"))
        assertTrue("Found no Chrome" in printed.toString())

        config.resolve("google-chrome").createDirectories()
        for (attempt in listOf<() -> Int>({ run("install", launcher = null) }, { run("install", "--host", "bin/stelekit") }, { run("install", "--host", "/nowhere") })) {
            assertEquals(1, attempt())
            assertFalse(hostManifest("google-chrome").exists() || folder.exists(), printed.toString())
        }
    }

    @Test
    fun a_command_it_does_not_know_is_named_and_help_is_no_error() {
        val cases = mapOf(
            emptyList<String>() to "Choose a command: install, status or remove.",
            listOf("instal") to "There is no command \"instal\".",
            listOf("install", "x") to "Usage: stelekit browser-extension <command>",
        )
        for ((args, first) in cases) {
            assertEquals(1, run(*args.toTypedArray()))
            assertEquals(first, printed.toString().lines().first())
            assertTrue("--host <path>" in printed.toString())
        }
        assertEquals(0, run("--help"))
        assertTrue(printed.toString().startsWith("Usage:"))
        assertEquals(listOf("status"), browserExtensionArgs(arrayOf("browser-extension", "status")))
        assertNull(browserExtensionArgs(arrayOf("--capture-text", "browser-extension")))
    }

    @Test
    fun the_help_page_gets_the_command_that_works_here() {
        config.resolve("google-chrome").createDirectories()
        val spaced = program("It's here")
        run("install", launcher = Launcher(spaced))

        val command = shownOnTheHelpPage()
        val shown = ProcessBuilder("sh", "-c", "for part in $command; do :; done; set -- $command; printf '%s|' \"$@\"").start()
        assertEquals("$spaced|browser-extension|install|", shown.inputStream.bufferedReader().readText())
        assertEquals("$launcher browser-extension install", Launcher(launcher).installCommand())
    }

    @Test
    fun status_says_when_the_program_is_gone_and_a_start_of_the_app_repairs_it() {
        config.resolve("google-chrome").createDirectories()
        for (unpacksItself in listOf(false, true)) {
            val old = program("SteleKit-1.AppImage")
            run("install", launcher = Launcher(old, unpacksItself))
            assertEquals(emptyList(), repair(launcher), "a connection that works is left alone")
            Files.delete(old)

            run("status")
            assertTrue("Google Chrome: SteleKit isn't where it was. Connect it again:\n  $launcher browser-extension install" in printed.toString(), "$printed")

            assertEquals(emptyList(), repair(null), "a development copy takes over nothing")
            assertEquals(listOf("Google Chrome"), repair(launcher))
            assertEquals(launcher.toString(), registered("google-chrome"))
            assertEquals("$launcher browser-extension install", shownOnTheHelpPage())
            run("status")
            assertTrue("Google Chrome: connected" in printed.toString())
        }
    }

    @Test
    fun a_start_of_the_app_connects_nothing_that_never_was() {
        config.resolve("google-chrome").createDirectories()
        assertEquals(emptyList(), repair(launcher))
        assertFalse(hostManifest("google-chrome").exists() || folder.exists())
    }

    @Test
    fun a_sandboxed_browser_is_named_also_beside_one_that_can_be_connected() {
        home.resolve("snap/chromium").createDirectories()
        home.resolve(".var/app/com.google.Chrome").createDirectories()
        assertEquals(1, run("install"))
        assertTrue("  Chromium\n  Google Chrome\nUse a browser installed another way." in printed.toString(), "$printed")

        config.resolve("vivaldi").createDirectories()
        assertEquals(0, run("install"))
        assertTrue("  Vivaldi\nCan't be connected" in printed.toString(), "$printed")
    }

    @Test
    fun every_line_fits_80_columns() {
        for (browser in listOf("google-chrome", "vivaldi")) config.resolve(browser).createDirectories()
        home.resolve("snap/chromium").createDirectories()
        val runs = listOf(listOf("install"), listOf("status"), listOf("remove"), listOf("status"), listOf("--help"), listOf("nothing"))
        for (args in runs) {
            run(*args.toTypedArray())
            // A path or a command has a line of its own, and may be longer.
            val long = printed.toString().lines().filter { it.length > 80 && home.toString() !in it }
            assertEquals(emptyList(), long, "$args")
            assertFalse(Regex("[–—]|Stelekit").containsMatchIn(printed.toString()))
        }
    }

    @Test
    fun files_are_for_their_owner_only_and_remove_leaves_what_is_not_ours() {
        config.resolve("google-chrome").createDirectories()
        run("install", launcher = Launcher(launcher, unpacksItself = true))
        val files = BrowserExtensionFiles.NAMES.map(folder::resolve) + listOf(hostManifest("google-chrome"), home.resolve(".stelekit/browser-host"))
        for (file in files) assertTrue(Files.getPosixFilePermissions(file).none { it.name.startsWith("GROUP") || it.name.startsWith("OTHERS") }, "$file")

        folder.resolve("mine.txt").writeText("x")
        run("remove")
        assertEquals(listOf("mine.txt"), Files.list(folder).use { all -> all.map { it.fileName.toString() }.toList() })
    }

    @Test
    fun a_link_to_the_source_code_goes_and_the_code_stays() {
        config.resolve("google-chrome").createDirectories()
        val checkout = home.resolve("checkout").createDirectories()
        checkout.resolve("background.js").writeText("mine")
        for (command in listOf("install", "remove")) {
            run("remove")
            Files.createDirectories(folder.parent)
            Files.createSymbolicLink(folder, checkout)
            assertEquals(0, run(command))
            assertFalse(Files.isSymbolicLink(folder))
            assertEquals("mine", checkout.resolve("background.js").readText())
        }
    }

    @Test
    fun a_folder_it_may_not_write_to_is_named() {
        config.resolve("google-chrome").createDirectories()
        home.resolve(".stelekit").createDirectories()
        folder.writeText("a file where the folder belongs")
        assertEquals(1, run("install"))
        val (first, second) = printed.toString().trim().lines().takeLast(2)
        assertTrue(first.startsWith("Couldn't write to $home/.stelekit/"), "$printed")
        assertEquals("Check that the disk isn't full and that the folder is yours, then run this again.", second)
    }

    @Test
    fun an_appimage_registers_its_own_file_not_its_mount() {
        val env = mapOf("APPDIR" to "/tmp/.mount_Stele1", "APPIMAGE" to "/home/t/SteleKit.AppImage")
        assertEquals(Launcher(Path.of("/home/t/SteleKit.AppImage")), installedLauncher("/tmp/.mount_Stele1/usr/bin/stelekit", env::get))
        // Started from a terminal that is an AppImage itself.
        val inTerminal = env + ("APPIMAGE_EXTRACT_AND_RUN" to "1")
        assertEquals(Launcher(Path.of("/opt/stelekit/bin/stelekit")), installedLauncher("/opt/stelekit/bin/stelekit", inTerminal::get))
        assertNull(installedLauncher(null, env::get))
    }

    @Test
    fun a_homebrew_install_stays_connected_after_an_update() {
        val mac = "/opt/homebrew/Cellar/stelekit/0.129.0/stelekit.app/Contents/MacOS/stelekit"
        assertEquals(Launcher(Path.of("/opt/homebrew/opt/stelekit/stelekit.app/Contents/MacOS/stelekit")), installedLauncher(mac) { null })

        val linux = mapOf(
            "APPDIR" to "/tmp/appimage_extracted_1",
            "APPIMAGE" to "/home/linuxbrew/.linuxbrew/Cellar/stelekit/0.129.0/libexec/stelekit.AppImage",
            "APPIMAGE_EXTRACT_AND_RUN" to "1",
        )
        assertEquals(
            Launcher(Path.of("/home/linuxbrew/.linuxbrew/opt/stelekit/libexec/stelekit.AppImage"), unpacksItself = true),
            installedLauncher("/tmp/appimage_extracted_1/usr/bin/stelekit", linux::get),
        )
    }

    @Test
    fun an_appimage_that_unpacks_itself_gets_a_temp_folder_of_its_own_per_save() {
        config.resolve("google-chrome").createDirectories()
        val appImage = home.resolve("It's \$HOME.AppImage")
        appImage.writeText("#!/bin/sh\necho \"\$APPIMAGE_EXTRACT_AND_RUN|\$1|\$TMPDIR\"\nread line; echo \"got \$line\"\nexit 3\n")
        appImage.toFile().setExecutable(true)

        assertEquals(0, run("install", launcher = Launcher(appImage, unpacksItself = true)), printed.toString())

        val path = Json.parseToJsonElement(hostManifest("google-chrome").readText()).jsonObject.getValue("path").jsonPrimitive.content
        val folders = List(2) {
            val process = ProcessBuilder(path, "chrome-extension://x/").redirectErrorStream(true).start()
            process.outputStream.use { it.write("a page\n".toByteArray()) }
            val (start, got) = process.inputStream.bufferedReader().readLines()
            assertEquals(3, process.waitFor())
            assertEquals("got a page", got)
            val (unpack, origin, folder) = start.split("|")
            assertEquals("1" to "chrome-extension://x/", unpack to origin)
            assertFalse(Path.of(folder).exists(), "$folder is left behind")
            folder
        }
        assertEquals(2, folders.toSet().size)

        Files.delete(appImage)
        val reply = ProcessBuilder(path, "chrome-extension://x/").start().inputStream.readBytes()
        assertEquals(reply.size - 4, ByteBuffer.wrap(reply).order(ByteOrder.nativeOrder()).getInt())
        assertEquals("""{"status":"failed","reason":"cannot-start"}""", reply.drop(4).toByteArray().decodeToString())

        run("remove")
        assertFalse(Path.of(path).exists())
    }

    @Test
    fun each_system_looks_where_its_browsers_look() {
        assertNull(BrowserConnection.forThisSystem("Windows 11", home) { null })

        val moved = home.resolve("xdg").also { it.resolve("chromium").createDirectories() }
        val linux = BrowserConnection.forThisSystem("Linux", home) { if (it == "XDG_CONFIG_HOME") moved.toString() else null }
        assertEquals(listOf("Chromium"), linux?.installedBrowsers()?.map { it.name })

        home.resolve("Library/Application Support/Google/Chrome").createDirectories()
        home.resolve("Library/Application Support/Google/Chrome for Testing").createDirectories()
        assertEquals(listOf("Google Chrome", "Chrome for Testing"), BrowserConnection.forThisSystem("Mac OS X", home) { null }?.installedBrowsers()?.map { it.name })
    }
}
