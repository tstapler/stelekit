// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.desktop

import dev.stapler.stelekit.capture.OpenGraphs
import dev.stapler.stelekit.createShortTempDirectory
import com.tulskiy.keymaster.common.HotKey
import com.tulskiy.keymaster.common.HotKeyListener
import com.tulskiy.keymaster.common.MediaKey
import com.tulskiy.keymaster.common.Provider
import dev.stapler.stelekit.capture.shareInboxConfigFor
import dev.stapler.stelekit.capture.createShareCaptureServices
import dev.stapler.stelekit.capture.PendingCaptureFile
import dev.stapler.stelekit.capture.CaptureTargetSettings
import dev.stapler.stelekit.capture.CaptureDelivery
import dev.stapler.stelekit.capture.ActiveWriteHooks
import dev.stapler.stelekit.capture.CaptureController
import dev.stapler.stelekit.capture.CapturePopupState
import dev.stapler.stelekit.capture.CaptureResult
import dev.stapler.stelekit.capture.CaptureSocketListener
import dev.stapler.stelekit.capture.ExternalCaptureWriter
import dev.stapler.stelekit.capture.JKeymasterHotkeyListener
import dev.stapler.stelekit.capture.PendingCapturePoller
import dev.stapler.stelekit.capture.PendingCaptureWriter
import dev.stapler.stelekit.capture.SaveState
import dev.stapler.stelekit.db.DriverFactory
import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.platform.PlatformFileSystem
import dev.stapler.stelekit.repository.GraphBackend
import dev.stapler.stelekit.ui.NotificationManager
import dev.stapler.stelekit.ui.fixtures.FakeFileSystem
import dev.stapler.stelekit.ui.fixtures.InMemorySettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import javax.swing.KeyStroke
import org.junit.Rule
import org.junit.Test
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Coverage for the wiring in `Main.kt`'s `application { }` body — the real hotkey → popup →
 * save → journal flow, and the [CaptureSurfaces] fan-out/shutdown seams `main()` calls from
 * `onGraphManagerReady`/`onCloseRequest`. `Main.kt` itself launches a real Compose `Window`,
 * which this sandbox has no display for, so these tests exercise the same real, non-Compose
 * components (`CaptureController`, `JKeymasterHotkeyListener`, `PendingCapturePoller`,
 * `CaptureSocketListener`, `CaptureSurfaces`) `main()` wires together, without ever opening a
 * window — see [dev.stapler.stelekit.capture.CapturePopupWindowTest] for the Compose-rendering
 * side of the popup.
 */
class MainCaptureFlowTest {

    @get:Rule
    val graphs = OpenGraphs()

    /**
     * Fires the registered hotkey synchronously inside `register()`, standing in for a real
     * hotkey press — same subclass-a-real-Provider pattern `JKeymasterHotkeyListenerTest` uses.
     */
    private class AutoFiringFakeProvider : Provider() {
        var stopCalled = false
        var resetCalled = false

        override fun init() = Unit
        override fun reset() { resetCalled = true }
        override fun stop() { stopCalled = true }
        override fun register(keyStroke: KeyStroke, listener: HotKeyListener) {
            listener.onHotKey(HotKey(keyStroke, listener))
        }
        override fun register(mediaKey: MediaKey, listener: HotKeyListener) = Unit
        override fun unregister(keyStroke: KeyStroke) = Unit
        override fun unregister(mediaKey: MediaKey) = Unit
    }

    private class NonVaultFakeFileSystem : FakeFileSystem() {
        override fun fileExists(path: String): Boolean = false
    }

    private suspend fun newActiveSqlDelightGraphManager(): Pair<GraphManager, PlatformFileSystem> {
        val graphManager = GraphManager(
            platformSettings = InMemorySettings(),
            driverFactory = DriverFactory(),
            fileSystem = NonVaultFakeFileSystem(),
            defaultBackend = GraphBackend.SQLDELIGHT,
        )
        val graphPath = createShortTempDirectory("main-capture-flow-test").toString()
        val id = graphManager.addGraph(graphPath)
        graphManager.switchGraph(id)
        graphManager.awaitPendingMigration()
        return graphManager to PlatformFileSystem.withRoot(graphPath)
    }

    @Test
    fun captureFlow_should_AppendBlockToTodaysJournal_When_HotkeyTypeSaveEndToEndFlowRuns() = runBlocking {
        val (graphManager, fileSystem) = newActiveSqlDelightGraphManager()
        val controller = CaptureController(fileSystem)
        controller.attachGraphManager(graphManager)
        val hotkeyListener = JKeymasterHotkeyListener(providerFactory = { AutoFiringFakeProvider() })

        // start() registers the hotkey; the fake provider fires it immediately, so show() has
        // already run by the time start() returns.
        controller.start(hotkeyListener)
        assertIs<CapturePopupState.Shown>(controller.state.value)

        controller.updateText("Buy milk")
        controller.save()

        // Idle and Saving are both transient: stopping at the first non-Idle state raced the async save under load.
        val saved = withTimeout(5_000) {
            controller.state.first {
                it is CapturePopupState.Shown && it.saveState !in setOf(SaveState.Idle, SaveState.Saving)
            }
        }
        assertIs<CapturePopupState.Shown>(saved).let { assertTrue(it.saveState == SaveState.Saved, "expected Saved, got $it") }

        val repoSet = requireNotNull(graphManager.getActiveRepositorySet())
        val journal = repoSet.journalService.ensureTodayJournal()
        val blocks = repoSet.blockRepository.getBlocksForPage(journal.uuid).first().getOrNull().orEmpty()
        assertTrue(blocks.any { it.content == "Buy milk" }, "expected today's journal to contain the typed capture")
    }

    @Test
    fun onCloseRequest_should_StopHotkeyListenerAndSocketListener_Before_ExitApplication() = runBlocking {
        val (graphManager, fileSystem) = newActiveSqlDelightGraphManager()
        val controller = CaptureController(fileSystem)
        val fakeProvider = AutoFiringFakeProvider()
        val hotkeyListener = JKeymasterHotkeyListener(providerFactory = { fakeProvider })
        controller.start(hotkeyListener) // registers with fakeProvider; also fires show() once

        val socketPath = createShortTempDirectory("main-shutdown-socket").resolve("stelekit.sock").toString()
        val hooks = ActiveWriteHooks()
        val externalCaptures = ExternalCaptureWriter(fileSystem, hooks, createShortTempDirectory("main-lock").toString())
        externalCaptures.attachGraphManager(graphManager)
        val socketListener = CaptureSocketListener(externalCaptures, socketPath)
        socketListener.start()
        assertTrue(java.nio.file.Path.of(socketPath).exists(), "expected the socket listener to have bound")

        val pendingDir = createShortTempDirectory("main-shutdown-pending")
        val poller = PendingCapturePoller(externalCaptures, pendingDir.toString(), pollIntervalMs = 100L)
        poller.start()

        val surfaces = CaptureSurfaces(controller, hotkeyListener, poller, socketListener, externalCaptures, hooks, LateNotifications())

        // main()'s real onCloseRequest calls exactly this before exitApplication() — proving
        // all three real shutdowns happen is the closest headless equivalent to asserting
        // "before exitApplication", since exitApplication() itself is Compose-only and is called
        // strictly after this returns in Main.kt.
        surfaces.stopAll()

        assertTrue(fakeProvider.stopCalled, "expected CaptureController.stop() to unregister the hotkey listener")

        assertFalse(java.nio.file.Path.of(socketPath).exists(), "expected CaptureSocketListener.stop() to delete the socket file")

        // Prove the poller's loop actually terminated, not just that stop() didn't throw: write
        // a new file after stopping and confirm it survives past what would have been the next
        // poll tick.
        PendingCaptureWriter.write(PendingCaptureFile.of("late capture"), pendingDir.toString())
        delay(300)
        assertTrue(
            pendingDir.listDirectoryEntries().any { it.toString().endsWith(".json") },
            "expected the poller's poll loop to have stopped, leaving a post-shutdown file undrained",
        )
    }

    /** Each hand-over in `main()` is one line that compiles away unnoticed, and without it captures only ever wait. */
    @Test
    fun captureSurfaces_should_PassOnEveryPartOfTheApp_When_TheAppHandsThemOver() = runBlocking {
        val graph = graphs.open()
        val controller = CaptureController(graph.fileSystem)
        val hooks = ActiveWriteHooks()
        val folder = createShortTempDirectory("main-attach").toString()
        val externalCaptures = ExternalCaptureWriter(graph.fileSystem, hooks, folder)
        val notifications = LateNotifications()
        val surfaces = CaptureSurfaces(
            controller,
            JKeymasterHotkeyListener(providerFactory = { AutoFiringFakeProvider() }),
            PendingCapturePoller(externalCaptures, folder),
            CaptureSocketListener(externalCaptures, "$folder/stelekit.sock"),
            externalCaptures, hooks, notifications,
        )

        surfaces.attachGraphManager(graph.graphManager)
        controller.show()
        assertTrue(assertIs<CapturePopupState.Shown>(controller.state.value).captureResult !is CaptureResult.NoActiveGraph)

        surfaces.activeWriteHooks.register(requireNotNull(graph.hooks.binding.value))
        assertEquals(CaptureDelivery.Written(), externalCaptures.write(PendingCaptureFile.of("for the open graph")))

        val other = createShortTempDirectory("other-graph").toRealPath().toString()
        graph.fileSystem.registerGraphRoot(other)
        val otherId = graph.graphManager.addGraph(other)
        surfaces.attachTargetSettings(CaptureTargetSettings(InMemorySettings()).apply { defaultGraphId = otherId })
        surfaces.attachShareServices(
            createShareCaptureServices(graph.graphManager, graph.fileSystem, shareInboxConfigFor(folder), hooks),
        )
        assertIs<CaptureDelivery.Written>(externalCaptures.write(PendingCaptureFile.of("for the chosen graph")))
        assertEquals(listOf("for the open graph"), graph.journalLines())

        val manager = NotificationManager()
        surfaces.attachNotificationManager(manager)
        notifications.show("A capture is waiting.")
        assertEquals("A capture is waiting.", manager.activeNotifications.first { it.isNotEmpty() }.single().content)
    }
}
