// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.application
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import dev.stapler.stelekit.browser.browserExtensionArgs
import dev.stapler.stelekit.browser.browserHostOrigin
import dev.stapler.stelekit.browser.repairBrowserConnections
import dev.stapler.stelekit.browser.runBrowserExtensionCli
import dev.stapler.stelekit.browser.runBrowserHost
import dev.stapler.stelekit.capture.CaptureController
import dev.stapler.stelekit.cli.runSketchCli
import dev.stapler.stelekit.cli.sketchSubcommandArgs
import dev.stapler.stelekit.capture.CapturePopupWindow
import dev.stapler.stelekit.capture.ActiveWriteHooks
import dev.stapler.stelekit.capture.CaptureSocketListener
import dev.stapler.stelekit.capture.CaptureTargetSettings
import dev.stapler.stelekit.capture.ExternalCaptureWriter
import dev.stapler.stelekit.capture.GlobalHotkeyListener
import dev.stapler.stelekit.capture.JKeymasterHotkeyListener
import dev.stapler.stelekit.capture.HeldCaptureNotices
import dev.stapler.stelekit.capture.PendingCapturePoller
import dev.stapler.stelekit.capture.ShareCaptureServices
import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.merge.sweepMergeArtifactsOnDisk
import dev.stapler.stelekit.model.NotificationType
import dev.stapler.stelekit.ui.NotificationManager
import dev.stapler.stelekit.platform.measurement.MeasurementDeviceFactory
import dev.stapler.stelekit.platform.measurement.MeasurementDeviceRegistry
import dev.stapler.stelekit.platform.measurement.ble.NoOpBleScanner
import dev.stapler.stelekit.platform.sensor.NoOpCameraLensCatalog
import dev.stapler.stelekit.platform.sensor.NoOpCameraProvider
import dev.stapler.stelekit.platform.sensor.SensorModule
import dev.stapler.stelekit.platform.measurement.keyboard.KeyboardEmulationDeviceFactory
import dev.stapler.stelekit.domain.UrlFetcherJvm
import dev.stapler.stelekit.service.JvmMediaAttachmentService
import dev.stapler.stelekit.git.JvmGitCloneWorkerLauncher
import dev.stapler.stelekit.git.JvmGitRepository
import dev.stapler.stelekit.ui.StelekitApp
import dev.stapler.stelekit.ui.StelekitAppCaptureDeps
import dev.stapler.stelekit.ui.StelekitAppCoreServices
import dev.stapler.stelekit.ui.StelekitAppDeps
import dev.stapler.stelekit.ui.StelekitAppLifecycleHooks
import dev.stapler.stelekit.ui.SketchStorageDefaults
import dev.stapler.stelekit.ui.StelekitAppPlatformIntegrations
import dev.stapler.stelekit.ui.components.warmMermaidEngine
import dev.stapler.stelekit.ui.theme.setSystemDarkTheme
import dev.stapler.stelekit.platform.PlatformFileSystem
import dev.stapler.stelekit.platform.PlatformSettings
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.error.JvmErrorTracker
import dev.stapler.stelekit.performance.BuildInfo
import dev.stapler.stelekit.performance.DebugBuildConfig
import dev.stapler.stelekit.performance.OtelProvider
import dev.stapler.stelekit.performance.OtelExporterConfig
import dev.stapler.stelekit.performance.OtelLogSink
import dev.stapler.stelekit.performance.OtelSpanRecorder
import io.opentelemetry.api.trace.Tracer
import java.awt.KeyboardFocusManager
import javax.swing.UIManager
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Measurement transports on Desktop: typed/keyboard-wedge entry; BLE and USB have no desktop implementation. */
internal fun defaultMeasurementDeviceFactories(): List<MeasurementDeviceFactory> = listOf(
    KeyboardEmulationDeviceFactory(),
    NoOpBleScanner(),
)

fun main(args: Array<String>) {
    // `stelekit sketch <command>`: headless, so it must return before AWT, logging or OTel start.
    sketchSubcommandArgs(args)?.let {
        System.setProperty("java.awt.headless", "true")
        exitProcess(runSketchCli(it))
    }

    // Chrome starts this same binary as the extension's native messaging host. Headless, and stdout is the
    // protocol channel, so it must also return before anything can print.
    browserHostOrigin(args)?.let { exitProcess(runBrowserHost(it)) }
    browserExtensionArgs(args)?.let { exitProcess(runBrowserExtensionCli(it)) }

    // Headless CLI capture mode: try the socket fast path first (delivers immediately if
    // SteleKit is already running), falling back to the pending-capture queue — reusing the
    // same captureId so a lost answer can't double-record — and exit before any Compose/OTel/
    // logging setup runs, so `stelekit --capture-text "..."` stays fast and side-effect-free
    // (no window, no log file, no OpenTelemetry SDK spun up).
    parseCaptureArgs(args)?.let { text ->
        exitProcess(runCaptureTextCli(text))
    }

    defaultMeasurementDeviceFactories().forEach(MeasurementDeviceRegistry::register)
    // Desktop has no live capture (import only); stated here so a future webcam provider replaces this line.
    SensorModule.cameraProvider = NoOpCameraProvider()
    SensorModule.cameraLensCatalog = NoOpCameraLensCatalog()

    // Initialize file logging before anything else
    val fileLogSink = dev.stapler.stelekit.logging.FileLogSink()
    dev.stapler.stelekit.logging.LogManager.addSink(fileLogSink)

    // Desktop builds are always developer builds
    DebugBuildConfig.isDebugBuild = true
    BuildInfo.commitHash = System.getProperty("app.commit", "unknown")
    BuildInfo.appVersion = System.getProperty("app.version", "dev")

    // Initialize OpenTelemetry SDK early so instrumented code can emit spans
    OtelProvider.initialize(OtelExporterConfig(enableStdout = false, enableRingBuffer = true))

    // Enrich log lines with active trace/span IDs for log-trace correlation
    dev.stapler.stelekit.logging.LogManager.addSink(OtelLogSink(fileLogSink))

    // JVM shutdown hook — ensures logs are flushed and OTel is shut down on exit
    Runtime.getRuntime().addShutdownHook(Thread {
        dev.stapler.stelekit.logging.LogManager.flush()
        OtelProvider.shutdown()
    })

    // Initialize error tracking early
    val errorTracker = JvmErrorTracker()
    errorTracker.recordBreadcrumb("Application starting", "SYSTEM")

    val logger = Logger("DesktopMain")
    logger.info("Log file: ${dev.stapler.stelekit.logging.FileLogSink.currentLogPath()}")
    thread(isDaemon = true, name = "browser-connections") { repairBrowserConnections() }
    
    // AWT's default KeyboardFocusManager treats Tab/Shift+Tab as forward/backward focus
    // traversal keys and consumes them before they ever reach a component's key listeners.
    // Compose owns all Tab/Shift+Tab handling itself (BlockEditor's onPreviewKeyEvent), so
    // clearing the default traversal keystrokes lets both reach Compose uninterrupted. This
    // is JVM-wide, so the standalone JFileChooser dialogs (PlatformFileSystem.kt,
    // DesktopFilePicker.kt) explicitly restore their own local Tab/Shift+Tab traversal keys
    // via JFileChooser.restoreDefaultTabTraversal() — otherwise they'd inherit this empty
    // default too and lose Tab navigation between their fields/list/buttons.
    KeyboardFocusManager.getCurrentKeyboardFocusManager()
        .setDefaultFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, emptySet())
    KeyboardFocusManager.getCurrentKeyboardFocusManager()
        .setDefaultFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, emptySet())

    // Reap stale merge staging dirs and expired manifests; best effort, off the UI path.
    Thread {
        try {
            sweepMergeArtifactsOnDisk(dev.stapler.stelekit.db.DriverFactory().getDatabaseDirectory())
        } catch (e: Exception) {
            logger.warn("Merge artifact sweep failed", e)
        }
    }.apply { isDaemon = true }.start()

    application {
        try {
            val defaults = UIManager.getDefaults()
            val isDark = defaults.keys.toList().any { key ->
                key.toString().contains("dark", ignoreCase = true)
            }
            setSystemDarkTheme(isDark)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Failed to detect system theme", e)
            setSystemDarkTheme(false)
        }

        val windowState = rememberWindowState(
            width = 1200.dp,
            height = 800.dp
        )

        val fileSystem = PlatformFileSystem()
        // Set only by `dev.sh` so dev/test launches use an
        // isolated scratch graph instead of the real default graph path — running the dev build
        // against real notes let multiple JVM instances (a real running install + repeated test
        // launches) contend for the same SQLite file, and repeated dev sessions silently bloated
        // its WAL to several GB. Packaged/installed builds never set this property.
        val graphPath = System.getProperty("stelekit.devGraphPath") ?: fileSystem.getDefaultGraphPath()
        val spanRecorder = remember {
            OtelSpanRecorder(OtelProvider.getTracer("compose.navigation") as Tracer)
        }

        // Desktop quick-capture: hotkey popup + cold-start poller + socket fast path, all
        // owned for the whole process lifetime (see CaptureSurfaces below).
        val captureSurfaces = rememberCaptureSurfaces(fileSystem)

        // Idle (no socket) until the user flips the Settings MCP toggle.
        val mcpLifecycle = remember { dev.stapler.stelekit.mcp.McpDesktopLifecycle() }

        // Mermaid cold-start warm-up (ADR-001 Open Items): GraalJS pays bundle eval +
        // mermaid.initialize() on the first render, which can exceed the render watchdog under
        // load. Warming here on a background coroutine means the first user-visible diagram
        // lands on an already-initialized Context. Best-effort by design (see warmMermaidEngine).
        LaunchedEffect(Unit) {
            warmMermaidEngine()
        }

        logger.info("Starting Desktop Application with graph: $graphPath")
        errorTracker.recordBreadcrumb("Graph path resolved: $graphPath", "SYSTEM")

        Window(
            onCloseRequest = {
                logger.info("Application shutting down")
                captureSurfaces.stopAll()
                mcpLifecycle.shutdown()
                dev.stapler.stelekit.logging.LogManager.flush()
                // Closing the main window exits the whole JVM anyway, so these stop() calls are
                // for orderly shutdown (flushing logs, closing the socket file) rather than
                // strictly required — but if background residency (a Tray icon) is ever added
                // in a later phase, capture would keep working after window close. This is an
                // accepted v1 scope cut, not a bug: see
                // project_plans/desktop-quick-capture/decisions/ADR-002-v1-scope-cut-in-process-popup-only.md.
                exitApplication()
            },
            state = windowState,
            title = "SteleKit",
            icon = painterResource("icons/icon.png")
        ) {
            var otelStdoutEnabled by remember { mutableStateOf(false) }

            MenuBar {
                Menu("Developer") {
                    CheckboxItem(
                        text = "OTel Stdout",
                        checked = otelStdoutEnabled,
                        onCheckedChange = { enabled ->
                            otelStdoutEnabled = enabled
                            OtelProvider.shutdown()
                            OtelProvider.initialize(
                                OtelExporterConfig(enableStdout = enabled, enableRingBuffer = true)
                            )
                            logger.info("OTel stdout ${if (enabled) "enabled" else "disabled"}")
                        }
                    )
                }
            }

            val attachmentService = remember { JvmMediaAttachmentService() }
            val gitRepository = remember { JvmGitRepository() }
            // The one gate for this process; every git entry point must share it (WiringRoots).
            val repoOpGate = remember { dev.stapler.stelekit.git.RepoOpGate() }
            // Story 4.1.4: wires Cancel up on Desktop — without this, gitCloneWorkerLauncher stays
            // null and App.kt's onCancelClone silently no-ops. Owns its own CoroutineScope
            // internally (see JvmGitCloneWorkerLauncher's kdoc), so remember-ing it here is safe.
            val gitCloneWorkerLauncher = remember(gitRepository, repoOpGate) { JvmGitCloneWorkerLauncher(gitRepository, repoOpGate) }
            // One registry and one in-process scheduler per window; the scheduler owns its scope, stopped on dispose.
            val settings = remember { dev.stapler.stelekit.platform.PlatformSettings() }
            val taskRegistry = remember { createDesktopTaskRegistry() }
            val taskScheduler = remember(taskRegistry, settings) { createDesktopTaskScheduler(taskRegistry, settings) }
            androidx.compose.runtime.DisposableEffect(taskScheduler) { onDispose { taskScheduler.stop() } }
            val copyHost = remember {
                dev.stapler.stelekit.ui.screens.copy.copyHostConfigFor(
                    dev.stapler.stelekit.db.DriverFactory().getDatabaseDirectory(),
                    dev.stapler.stelekit.merge.DefaultCopyRunHost(),
                    dev.stapler.stelekit.merge.SourcePlatform.Desktop,
                )
            }
            StelekitApp(
                fileSystem = fileSystem,
                graphPath = graphPath,
                deps = StelekitAppDeps(
                    coreServices = StelekitAppCoreServices(
                        urlFetcher = UrlFetcherJvm(),
                        waybackService = dev.stapler.stelekit.domain.KtorWaybackMachineService(UrlFetcherJvm.createDefaultClient()),
                        spanRecorder = spanRecorder,
                    ),
                    platformIntegrations = StelekitAppPlatformIntegrations(
                        backgroundSyncSchedulerFactory = dev.stapler.stelekit.git.BackgroundSyncSchedulerFactory.None,
                        backgroundTaskScheduler = taskScheduler,
                        taskRegistry = taskRegistry,
                        sketchWriterLease = SketchStorageDefaults.writerLease(),
                        browserPersistence = SketchStorageDefaults.browserPersistence(),
                        settings = settings,
                        platformCaps = dev.stapler.stelekit.platform.ml.jvmPlatformCaps(),
                        cryptoEngine = dev.stapler.stelekit.vault.JvmCryptoEngine(),
                        attachmentService = attachmentService,
                        readClipboardHtml = { dev.stapler.stelekit.domain.HtmlClipboardReader.read() },
                        gitRepository = gitRepository,
                        repoOpGate = repoOpGate,
                        gitCloneWorkerLauncher = gitCloneWorkerLauncher,
                    ),
                    lifecycleHooks = StelekitAppLifecycleHooks(
                        onGraphManagerReady = { gm ->
                            captureSurfaces.attachGraphManager(gm)
                            mcpLifecycle.onGraphManagerReady(gm)
                        },
                        onViewModelReady = mcpLifecycle::onViewModelReady,
                        onNotificationManagerReady = { nm ->
                            captureSurfaces.attachNotificationManager(nm)
                        },
                    ),
                    captureDeps = StelekitAppCaptureDeps(
                        hotkeyComboLabel = GlobalHotkeyListener.DEFAULT_COMBO_LABEL,
                        hotkeyRegistrationFailure = captureSurfaces.hotkeyListener.registrationFailure,
                        shareInbox = dev.stapler.stelekit.capture.shareInboxConfigFor(
                            dev.stapler.stelekit.db.DriverFactory().getDatabaseDirectory(),
                        ),
                        onShareServicesReady = captureSurfaces::attachShareServices,
                        onCaptureSettingsReady = captureSurfaces::attachTargetSettings,
                        activeWriteHooks = captureSurfaces.activeWriteHooks,
                        copyHost = copyHost,
                    ),
                ),
            )
        }

        CapturePopupWindow(captureSurfaces.controller)
    }
}

/**
 * Bundles the desktop quick-capture background surfaces (hotkey popup controller, cold-start
 * pending-capture poller, Unix-domain-socket fast-path listener) so [main]'s own setup code
 * doesn't drown in per-surface `remember`/`LaunchedEffect` boilerplate — this is purely an
 * organizational grouping, not a new abstraction layer (each field is used directly).
 *
 * `internal` rather than `private` so [MainCaptureFlowTest] (jvmTest) can construct one with
 * real components and exercise [attachGraphManager]/[stopAll] directly — `main()`'s own
 * `application { }`/`Window { }` body isn't independently callable outside a real Compose
 * window, so this class is the seam that lets the wiring be tested headlessly.
 */
internal class CaptureSurfaces(
    val controller: CaptureController,
    val hotkeyListener: JKeymasterHotkeyListener,
    val poller: PendingCapturePoller,
    val socketListener: CaptureSocketListener,
    private val externalCaptures: ExternalCaptureWriter,
    /** The instance [externalCaptures] reads; the app has to fill this same one, or no capture reaches the open graph. */
    val activeWriteHooks: ActiveWriteHooks,
    private val notifications: LateNotifications,
) {
    fun attachGraphManager(gm: GraphManager) {
        controller.attachGraphManager(gm)
        externalCaptures.attachGraphManager(gm)
    }

    fun attachNotificationManager(nm: NotificationManager) {
        controller.attachNotificationManager(nm)
        notifications.manager = nm
    }

    fun attachShareServices(services: ShareCaptureServices) {
        controller.attachShareServices(services)
        externalCaptures.attachClosedGraphRoute(services.directRoute)
    }

    fun attachTargetSettings(settings: CaptureTargetSettings) {
        controller.attachTargetSettings(settings)
        externalCaptures.attachTargetSettings(settings)
    }

    fun stopAll() {
        controller.stop(hotkeyListener)
        socketListener.stop()
        poller.stop()
    }
}

/** The app's notices, which exist only some time after the first scan for waiting captures. */
internal class LateNotifications {
    @Volatile
    var manager: NotificationManager? = null

    fun show(text: String) {
        manager?.show(text, NotificationType.WARNING, timeout = null)
    }
}

@Composable
private fun rememberCaptureSurfaces(fileSystem: PlatformFileSystem): CaptureSurfaces {
    val controller = remember(fileSystem) { CaptureController(fileSystem) }
    val hotkeyListener = remember { JKeymasterHotkeyListener() }
    // One writer for everything that arrives from another process. The app hands over its live settings a moment
    // after the graph; until then the saved ones apply, so the first drain already goes to the right graph.
    val activeWriteHooks = remember(fileSystem) { ActiveWriteHooks() }
    val notifications = remember(fileSystem) { LateNotifications() }
    val externalCaptures = remember(fileSystem) {
        ExternalCaptureWriter(fileSystem, activeWriteHooks).apply { attachTargetSettings(CaptureTargetSettings(PlatformSettings())) }
    }
    // Cold-start drain of any pending-capture files left on disk (headless CLI captures, or a
    // capture taken before the graph finished loading), every 5s and once immediately on start.
    val poller = remember(fileSystem) {
        val notices = HeldCaptureNotices(show = notifications::show)
        PendingCapturePoller(externalCaptures, onScanned = { if (notifications.manager != null) notices.update(it) })
    }
    // Unix-domain-socket fast path: a CLI capture delivered while SteleKit is already running
    // skips the poller's up-to-5s latency entirely (see CaptureSocketClient).
    val socketListener = remember(fileSystem) { CaptureSocketListener(externalCaptures) }
    val surfaces = remember(controller, hotkeyListener, poller, socketListener) {
        CaptureSurfaces(controller, hotkeyListener, poller, socketListener, externalCaptures, activeWriteHooks, notifications)
    }
    LaunchedEffect(surfaces) {
        controller.start(hotkeyListener)
        poller.start()
        socketListener.start()
    }
    return surfaces
}
