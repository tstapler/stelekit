// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.createShortTempDirectory
import dev.stapler.stelekit.db.DriverFactory
import dev.stapler.stelekit.db.GraphLoader
import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.db.GraphWriter
import dev.stapler.stelekit.db.MoveInProgressFlag
import dev.stapler.stelekit.db.SidecarManager
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.EffectiveNotesPath
import dev.stapler.stelekit.model.GraphId
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.platform.PlatformFileSystem
import dev.stapler.stelekit.repository.GraphBackend
import dev.stapler.stelekit.repository.RepositorySet
import dev.stapler.stelekit.ui.fixtures.InMemorySettings
import dev.stapler.stelekit.util.UuidGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.rules.ExternalResource
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

/**
 * A graph that is open the way the app has it open: real files, the app's loader and writer with their file tracking,
 * and the binding through which captures from other programs reach them. No window.
 */
class OpenGraphFixture private constructor(
    val folder: Path,
    val graphManager: GraphManager,
    val fileSystem: PlatformFileSystem,
    val id: GraphId,
) : AutoCloseable {
    private val path = EffectiveNotesPath(folder.toString())
    private val sidecars = SidecarManager(fileSystem, path)
    val repos: RepositorySet = requireNotNull(graphManager.getActiveRepositorySet())
    val hooks = ActiveWriteHooks()

    /** The id the watcher knows this graph by: one of its own, so a test can pause only the watcher, see [readOutsideChange]. */
    private val pausedWatcher = "watcher of $folder"
    var hasUnsavedTyping = false

    /** Answers to "is the page being edited?" one after the other, and the last from then on, before [hasUnsavedTyping] counts. */
    var typingSeen = ArrayDeque<Boolean>()
    val conflicts = mutableListOf<String>()

    private var running: GraphLoader? = null
    val loader: GraphLoader get() = checkNotNull(running) { "not started" }
    lateinit var writer: GraphWriter
        private set

    /**
     * What the composition does when a graph opens; again for a restart with the same database. [beforeFiles] runs when the
     * journals of the database are on screen and no file was read yet.
     */
    suspend fun start(beforeFiles: suspend () -> Unit = {}) {
        MoveInProgressFlag.setMoveInProgress(pausedWatcher, true)
        running?.dispose()
        val loading = GraphLoader(
            fileSystem, repos.pageRepository, repos.blockRepository, repos.journalService,
            externalWriteActor = repos.writeActor, sidecarManager = sidecars,
            watcherPollIntervalMs = 50, graphId = pausedWatcher,
        )
        running = loading
        writer = GraphWriter(
            fileSystem, repos.writeActor, sidecarManager = sidecars,
            onFileWritten = loading::markFileWrittenByUs,
            onPreWrite = { loading.preMarkFileWrite(it) },
            onClearPendingWrite = { loading.clearFilePendingWrite(it) },
            checkPreWriteConflict = loading::isDiskAheadOfDb,
            onPreWriteConflict = { file, _, _ -> conflicts += file },
        )
        val loaded = CompletableDeferred<Unit>()
        loading.loadGraphProgressive(path, 10, {}, { runBlocking { beforeFiles() } }, { loaded.complete(Unit) })
        withTimeout(20_000) { loaded.await() }
        hooks.register(ActiveWriteBinding(id, writer, fileSystem, path, loading, repos) {
            if (typingSeen.size > 1) typingSeen.removeFirst() else typingSeen.firstOrNull() ?: hasUnsavedTyping
        })
    }

    fun captures(settings: CaptureTargetSettings? = null): ExternalCaptureWriter =
        ExternalCaptureWriter(fileSystem, hooks, folder = newFolder("captures").toString()).apply {
            attachGraphManager(graphManager)
            settings?.let(::attachTargetSettings)
        }

    fun journalFile(day: LocalDate = LocalDate.now(), separator: Char = '_'): Path =
        folder.resolve("journals").resolve("${day.toString().replace('-', separator)}.md")

    fun journal(day: LocalDate = LocalDate.now()): String = Files.readString(journalFile(day))

    /** The bullets' texts as a person reads them: no ids, no nesting. */
    fun journalLines(day: LocalDate = LocalDate.now()): List<String> = journal(day).lines()
        .map { it.trim().removePrefix("- ").trim() }.filterNot { it.isEmpty() || it == "-" || it.startsWith("id:: ") }

    /** Another program changes a file. The time differs as it does in real life; tests are faster than file times. */
    fun changeOutside(file: Path, text: String) {
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        file.toFile().setLastModified(System.currentTimeMillis() + 5_000)
    }

    override fun close() {
        running?.dispose()
        graphManager.shutdown()
    }

    /** The app's watcher looks for changed files, until it has read [file]. */
    suspend fun readOutsideChange(file: Path = journalFile()) {
        MoveInProgressFlag.setMoveInProgress(pausedWatcher, false)
        withTimeout(20_000) {
            while (true) {
                val page = repos.pageRepository.getJournalPages(10, 0).first().getOrNull().orEmpty().firstOrNull { it.filePath == file.toString() }
                if (page != null && loader.isDatabaseCurrent(page, file.toString())) break
                yield()
            }
        }
        MoveInProgressFlag.setMoveInProgress(pausedWatcher, true)
    }

    /** The watcher looks at every file once. It has when it read one, and then another that came after that. */
    suspend fun lookAtEveryFile() {
        for (daysAgo in 20L..21L) {
            val witness = journalFile(LocalDate.now().minusDays(daysAgo))
            changeOutside(witness, "- seen\n")
            readOutsideChange(witness)
        }
    }

    suspend fun journalPage(): Page = repos.journalService.ensureTodayJournal()

    suspend fun blocks(): List<Block> =
        repos.blockRepository.getBlocksForPage(journalPage().uuid).first().getOrNull().orEmpty().sortedBy { it.position }

    companion object {
        fun newFolder(name: String): Path = createShortTempDirectory(name).toRealPath()

        /** [files] are there before the graph is opened for the first time, by path in the graph. */
        suspend fun open(files: Map<String, String> = emptyMap(), backend: GraphBackend = GraphBackend.SQLDELIGHT): OpenGraphFixture {
            val folder = newFolder("open-graph")
            for (sub in listOf("journals", "pages")) Files.createDirectories(folder.resolve(sub))
            for ((name, text) in files) Files.writeString(folder.resolve(name), text)
            val fileSystem = PlatformFileSystem.withRoot(folder.toString())
            val graphManager = GraphManager(InMemorySettings(), DriverFactory(), fileSystem, defaultBackend = backend)
            val id = graphManager.addGraph(folder.toString())
            graphManager.switchGraph(id)
            graphManager.awaitPendingMigration()
            return OpenGraphFixture(folder, graphManager, fileSystem, id).apply { start() }
        }

        fun today(text: String): Map<String, String> = mapOf("journals/${LocalDate.now().toString().replace('-', '_')}.md" to text)
    }
}

/** Opens graphs for a test and closes them after it: each has a watcher that would go on looking at its files. */
class OpenGraphs : ExternalResource() {
    private val opened = mutableListOf<OpenGraphFixture>()

    suspend fun open(files: Map<String, String> = emptyMap(), backend: GraphBackend = GraphBackend.SQLDELIGHT): OpenGraphFixture =
        OpenGraphFixture.open(files, backend).also { opened += it }

    override fun after() = opened.forEach { it.close() }
}

internal fun capture(text: String, id: String = UuidGenerator.generateV7()) = PendingCaptureFile(id, text, capturedAt = "")
