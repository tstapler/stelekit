// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

// jvmTest-reason: desktop-only (the real screen over real SQLite through the JDBC driver, fed Compose Desktop's keyboard commands)
package dev.stapler.stelekit.ui.editor

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.EditCommand
import dev.stapler.stelekit.db.DatabaseWriteActor
import dev.stapler.stelekit.db.DriverFactory
import dev.stapler.stelekit.db.GraphLoader
import dev.stapler.stelekit.db.GraphWriter
import dev.stapler.stelekit.db.SteleDatabase
import dev.stapler.stelekit.domain.AhoCorasickMatcher
import dev.stapler.stelekit.llm.PendingLlmSuggestion
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.EffectiveNotesPath
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.outliner.BlockSorter
import dev.stapler.stelekit.platform.FileSystem
import dev.stapler.stelekit.repository.SqlDelightBlockRepository
import dev.stapler.stelekit.repository.SqlDelightPageRepository
import dev.stapler.stelekit.ui.AppState
import dev.stapler.stelekit.repository.JournalService
import dev.stapler.stelekit.ui.screens.JournalsView
import dev.stapler.stelekit.ui.screens.JournalsViewModel
import dev.stapler.stelekit.ui.screens.PageView
import dev.stapler.stelekit.ui.screens.PageViewHost
import dev.stapler.stelekit.ui.screens.SearchResultItem
import dev.stapler.stelekit.ui.state.BlockStateManager
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.assertEquals
import kotlin.time.Clock
import arrow.core.right
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

/**
 * The real screen wired like the app: [PageView], or [JournalsView] when [journal], over a real [BlockStateManager], write actor, SQLite and
 * [GraphWriter], with only the file system and the view model faked. A test acts through the screen and then
 * asserts on every copy of the text: field or rendered line, manager, database row and Markdown file.
 *
 * Each block's text must be unique on the page, since rows are found by it.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
internal class EditorRig(
    private val rule: ComposeContentTestRule,
    vararg lines: String,
    private val journal: Boolean = false,
) {
    val pageUuid = PageUuid("editor-rig-page")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val driver = DriverFactory().createDriver("jdbc:sqlite::memory:")
    private val database = SteleDatabase(driver)
    val blockRepo = SqlDelightBlockRepository(database, driver)
    val pageRepo = SqlDelightPageRepository(database)
    val actor = DatabaseWriteActor(blockRepo, pageRepo, scope = scope)
    val files = MemoryFileSystem()
    val writer = GraphWriter(files, actor).also { it.startAutoSave(scope) }
    val manager = BlockStateManager(
        blockRepository = blockRepo,
        graphLoader = GraphLoader(files, pageRepo, blockRepo),
        scope = scope,
        graphWriter = writer,
        pageRepository = pageRepo,
        graphPathProvider = { EffectiveNotesPath("/graph") },
        writeActor = actor,
        invalidationSource = actor.blockInvalidations,
        pushSource = actor.blocksPushed,
    )
    val host = Host()
    private val now = Clock.System.now()
    val page = Page(
        uuid = pageUuid,
        name = if (journal) "2026_01_05" else "Rig",
        createdAt = now,
        updatedAt = now,
        isContentLoaded = true,
        isJournal = journal,
        journalDate = if (journal) LocalDate(2026, 1, 5) else null,
    )

    init {
        runBlocking {
            pageRepo.savePage(page)
            lines.forEachIndexed { i, text -> actor.saveBlock(block(i, text)) }
        }
    }

    fun uuid(index: Int) = BlockUuid("editor-rig-block-$index")

    private fun block(index: Int, text: String) = Block(
        uuid = uuid(index), pageUuid = pageUuid, content = text, position = "a$index",
        leftUuid = if (index > 0) uuid(index - 1) else null, createdAt = now, updatedAt = now,
    )

    private val journals by lazy { JournalsViewModel(JournalService(pageRepo, blockRepo), manager, scope) }

    /**
     * Draws the screen once its data is loaded. In a Compose test, state collected from a flow is set on the emitting
     * thread, and a value set in the middle of the first composition can stay undrawn; in the app that is the UI thread.
     */
    fun show() = apply {
        manager.observePage(pageUuid)
        rule.waitUntil(WAIT) {
            manager.blocks.value[pageUuid.value]?.isNotEmpty() == true && (!journal || journals.uiState.value.pages.isNotEmpty())
        }
        rule.setContent {
            // Keeps hold of the connection a phone's keyboard would use, for [keyboard].
            InterceptPlatformTextInput(
                { request, next -> keyboardRequest = request; next.startInputMethod(request) },
            ) {
                MaterialTheme { if (journal) Journals() else SinglePage() }
            }
        }
        rule.waitForIdle()
    }

    @Composable
    private fun SinglePage() = PageView(
        page = page,
        blockRepository = blockRepo,
        pageRepository = pageRepo,
        blockStateManager = manager,
        currentGraphPath = "/graph",
        onToggleFavorite = {},
        onRefresh = {},
        onLinkClick = {},
        viewModel = host,
        writeActor = actor,
    )

    @Composable
    private fun Journals() {
        val matcher by host.suggestionMatcher.collectAsState()
        JournalsView(
            viewModel = journals,
            isDebugMode = false,
            onLinkClick = {},
            onSearchPages = host::searchPages,
            suggestionMatcher = matcher,
        )
    }

    // ---- Acting through the screen ----

    val field: SemanticsNodeInteraction get() = rule.onNode(hasSetTextAction())

    /** Taps the start of the rendered line, as a finger would; keep links out of the first characters. */
    fun tapLine(text: String) {
        waitForLine(text)
        rule.onNodeWithText(text).performTouchInput { click(Offset(2f, 10f)) }
        waitForEditing()
    }

    /** Taps the middle of [word] inside the rendered line, e.g. a highlighted page suggestion. */
    fun tapWord(line: String, word: String) {
        waitForLine(line)
        val node = rule.onNodeWithText(line)
        val layouts = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        val box = layouts.first().getBoundingBox(line.indexOf(word) + word.length / 2)
        node.performTouchInput { click(box.center) }
        rule.waitForIdle()
    }

    /** Suggests linking [name], as the app does for a page of that name, and waits for the underline. */
    fun suggestPage(name: String) {
        host.suggestionMatcher.value = AhoCorasickMatcher(mapOf(name.lowercase() to name))
        rule.waitForIdle()
    }

    fun waitForEditing() {
        rule.waitUntil(WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1 }
        rule.waitForIdle()
    }

    fun type(text: String) {
        // One call per character: each keystroke is its own content write, as on a keyboard.
        text.forEach { field.performTextInput(it.toString()) }
    }

    @Volatile
    private var keyboardRequest: PlatformTextInputMethodRequest? = null

    /** Sends [commands] in one batch, as a phone's keyboard does while it composes, corrects or commits a word. */
    fun keyboard(vararg commands: EditCommand) {
        rule.waitUntil(WAIT) { keyboardRequest != null }
        rule.runOnUiThread { keyboardRequest!!.onEditCommand(commands.toList()) }
        rule.waitForIdle()
    }

    fun select(start: Int, end: Int = start) {
        field.performTextInputSelection(TextRange(start, end))
        rule.waitForIdle()
    }

    fun keys(block: KeyInjectionScope.() -> Unit) { field.performKeyInput(block); rule.waitForIdle() }

    /** Lines change a moment after the edit that changes them. */
    private fun waitForLine(text: String) =
        rule.waitUntil(WAIT) { rule.onAllNodesWithText(text).fetchSemanticsNodes().size == 1 }

    /** Opens a line whose text the finder cannot match, such as a code block drawn in pieces. */
    fun open(index: Int) {
        rule.runOnIdle { manager.requestEditBlock(uuid(index)) }
        waitForEditing()
    }

    fun leaveEditor() {
        rule.runOnIdle { manager.requestEditBlock(null) }
        rule.waitUntil(WAIT) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
    }

    /** Holds every database write back until [release], as a bulk load on a slow phone does. */
    fun holdWrites() {
        gate = CompletableDeferred()
        val held = gate!!
        val entered = CompletableDeferred<Unit>()
        scope.launch { actor.execute(invalidate = false) { entered.complete(Unit); held.await(); Unit.right() } }
        runBlocking { entered.await() }
    }

    /** Waits until [writes] writes stand in line behind the hold, so that the commands before have acted. */
    fun awaitWaiting(writes: Int) = settle { actor.pendingWriteCount == writes + 1 }

    /** Queues a second hold behind what is already waiting, so that [release] lets only the first part through. */
    fun holdAgain(): CompletableDeferred<Unit> {
        val later = CompletableDeferred<Unit>()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            actor.execute(invalidate = false) { later.await(); Unit.right() }
        }
        return later
    }

    fun release() { gate?.complete(Unit); gate = null }

    /** Another writer (a file sync, a reload) replaces line [index] in the database: queued on return, not yet done. */
    fun rewriteElsewhere(index: Int, text: String): Job {
        val old = runBlocking { blockRepo.getBlockByUuid(uuid(index)).first().getOrNull()!! }
        return scope.launch(start = CoroutineStart.UNDISPATCHED) {
            actor.saveBlocks(listOf(old.copy(content = text, version = 0)))
        }
    }

    /** Reads the page from the database again, as a refresh does. */
    fun reread() = runBlocking { manager.loadPageContent(pageUuid).join() }

    /** From now on the database fails every write that deletes a line. */
    fun refuseDeletes() {
        driver.execute(null, "CREATE TRIGGER refuse_deletes BEFORE DELETE ON blocks BEGIN SELECT RAISE(ABORT, 'refused'); END", 0)
    }

    private var gate: CompletableDeferred<Unit>? = null

    // ---- Reading every copy of the text ----

    fun fieldText(): String? =
        field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    fun selection(): TextRange? =
        field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.TextSelectionRange)

    fun memory(): List<String> = manager.blocks.value[pageUuid.value].orEmpty().sortedBy { it.position }.map { it.content }

    fun levels(): List<Int> = manager.blocks.value[pageUuid.value].orEmpty().sortedBy { it.position }.map { it.level }

    /** The lines from top to bottom as the page draws them, each behind its level. */
    fun shape(): List<String> = BlockSorter.sort(manager.blocks.value[pageUuid.value].orEmpty()).map { "${it.level} ${it.content}" }

    fun stored(): List<String> = runBlocking {
        blockRepo.getBlocksForPage(pageUuid).first().getOrNull().orEmpty().sortedBy { it.position }.map { it.content }
    }

    /** The page's Markdown file, after flushing the debounced writers. */
    fun onDisk(): List<String> {
        runBlocking { manager.flush() }
        return files.texts.values.singleOrNull().orEmpty().lines().filter { it.isNotBlank() }
            .map { it.trimStart('\t', ' ').removePrefix("- ").removePrefix("-") }
    }

    /** Waits for the writes to land, then asserts memory, database and file all hold [expected]. */
    fun assertSaved(vararg expected: String) {
        val want = expected.toList()
        settle { actor.pendingWriteCount == 0 && memory() == want && stored() == want }
        assertEquals(want, memory(), "in memory")
        assertEquals(want, stored(), "in the database")
        settle { onDisk() == want }
        assertEquals(want, onDisk(), "in the Markdown file")
    }

    /** [text] in the field, with `|` for the cursor. */
    fun assertFieldAndCursor(text: String) {
        val cursor = TextRange(text.indexOf('|'))
        assertField(text.replace("|", ""))
        settle { selection() == cursor }
        assertEquals(cursor, selection(), "cursor in '${fieldText()}'")
    }

    fun assertField(expected: String) {
        settle { fieldText() == expected }
        assertEquals(expected, fieldText(), "in the text field")
    }

    /** Bounded wait that leaves the failure message to the assertion that follows. */
    fun settle(done: () -> Boolean) {
        try {
            rule.waitUntil(WAIT) { done() }
        } catch (_: ComposeTimeoutException) {
            // The assertion says what is there instead.
        }
        rule.waitForIdle()
    }

    fun close() {
        release()
        actor.close()
        // Whatever still reads the database has to be gone before it closes.
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        driver.close()
    }

    class Host : PageViewHost {
        override val suggestionMatcher = MutableStateFlow<AhoCorasickMatcher?>(null)
        override val localPageNames = MutableStateFlow(emptySet<String>())
        override val uiState = MutableStateFlow(AppState())
        var pages = listOf<Page>()
        override fun proposeLlmSuggestion(suggestion: PendingLlmSuggestion) = Unit
        override fun exportSelectedBlocks(formatId: String) = Unit
        override fun exportPage(formatId: String) = Unit
        override fun showRenameDialog(page: Page) = Unit
        override fun sendSnackbar(message: String) = Unit
        override suspend fun getBlockContent(blockUuid: String): String? = null
        /** The same shape as the app's: "create page" first, unless a page has exactly that name. */
        override fun searchPages(query: String): Flow<List<SearchResultItem>> {
            val found = pages.filter { it.name.contains(query, ignoreCase = true) }
            val create = query.isNotBlank() && found.none { it.name.equals(query, ignoreCase = true) }
            return flowOf(
                (if (create) listOf(SearchResultItem.CreatePageItem(query)) else emptyList()) +
                    found.map { SearchResultItem.PageItem(it) },
            )
        }
        override fun navigateToAnnotationEditor(imageAnnotationUuid: String, pageUuid: String?) = Unit
    }

    class MemoryFileSystem : FileSystem {
        val texts = ConcurrentHashMap<String, String>()
        override fun getDefaultGraphPath() = "/graph"
        override fun expandTilde(path: String) = path
        override fun readFile(path: String): String? = texts[path]
        override fun writeFile(path: String, content: String): Boolean { texts[path] = content; return true }
        override fun listFiles(path: String): List<String> = emptyList()
        override fun listDirectories(path: String): List<String> = emptyList()
        override fun fileExists(path: String) = texts.containsKey(path)
        override fun directoryExists(path: String) = true
        override fun createDirectory(path: String) = true
        override fun deleteFile(path: String): Boolean = texts.remove(path) != null
        override fun pickDirectory(): String? = null
        override fun getLastModifiedTime(path: String): Long? = null
    }

    private companion object {
        const val WAIT = 5_000L
    }
}
