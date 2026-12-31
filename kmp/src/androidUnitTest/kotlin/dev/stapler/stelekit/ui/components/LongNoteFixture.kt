// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.runtime.Composable
import dev.stapler.stelekit.db.GraphLoader
import dev.stapler.stelekit.db.sidecar.FakeFileSystem
import dev.stapler.stelekit.domain.AhoCorasickMatcher
import dev.stapler.stelekit.llm.PendingLlmSuggestion
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockType
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.repository.DirectRepositoryWrite
import dev.stapler.stelekit.repository.InMemoryBlockRepository
import dev.stapler.stelekit.repository.InMemoryPageRepository
import dev.stapler.stelekit.ui.AppState
import dev.stapler.stelekit.ui.screens.PageView
import dev.stapler.stelekit.ui.screens.PageViewHost
import dev.stapler.stelekit.ui.screens.SearchResultItem
import dev.stapler.stelekit.ui.state.BlockStateManager
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlin.time.Instant

private const val PAGE_ID = "00000000-0000-0000-0000-000000000099"
private val EPOCH = Instant.fromEpochSeconds(0)

internal fun fixtureBlock(
    index: Int,
    content: String,
    level: Int = 0,
    parent: Block? = null,
    type: BlockType = BlockType.Bullet,
    pageUuid: PageUuid = PageUuid(PAGE_ID),
): Block = Block(
    uuid = BlockUuid("00000000-0000-0000-0001-${index.toString().padStart(12, '0')}"),
    pageUuid = pageUuid,
    parentUuid = parent?.uuid,
    content = content,
    level = level,
    position = "a${index.toString().padStart(4, '0')}",
    createdAt = EPOCH,
    updatedAt = EPOCH,
    blockType = type,
)

internal fun fixturePage(
    name: String = "Long note",
    uuid: PageUuid = PageUuid(PAGE_ID),
): Page = Page(uuid = uuid, name = name, createdAt = EPOCH, updatedAt = EPOCH)

/** Synthetic long note: H1-H3, two-to-four-line paragraphs, nesting to level 3, ordered items, a code fence. */
internal fun longNoteBlocks(pageUuid: PageUuid = PageUuid(PAGE_ID)): List<Block> {
    val out = mutableListOf<Block>()
    fun add(content: String, parent: Block? = null, type: BlockType = BlockType.Bullet): Block =
        fixtureBlock(out.size + 1, content, parent?.let { it.level + 1 } ?: 0, parent, type, pageUuid).also { out += it }

    val h1 = add("# Garden plan", type = BlockType.Heading(1))
    add("The north bed gets afternoon shade from the fence, so it suits greens that bolt in full sun.", h1)
    val h2 = add("## Soil", h1, BlockType.Heading(2))
    val test = add("Test results from March show the ground is slightly acidic and short of nitrogen after the winter.", h2)
    add("pH 6.2", test)
    val amend = add("Amendments", test)
    add("Compost, two inches, forked into the top layer before the first planting goes in.", amend)
    add("Lime only where the brassicas will go.", amend)
    val h3 = add("### Order of work", h2, BlockType.Heading(3))
    add("1. Clear the old mulch", h3, BlockType.OrderedListItem(1))
    add("2. Spread the compost and water it in well, then leave it to settle for a full week.", h3, BlockType.OrderedListItem(2))
    add("3. Sow", h3, BlockType.OrderedListItem(3))
    add("```kotlin\nval beds = listOf(\"north\", \"south\")\nbeds.forEach(::water)\n```", h3, BlockType.CodeFence("kotlin"))
    val h2b = add("## Watering", h1, BlockType.Heading(2))
    add("Water early in the morning. Evening watering leaves the leaves wet overnight and invites mildew.", h2b)
    add("Check the drip line weekly", h2b)
    repeat(12) { add("Note ${it + 1}: pick what is ready and record the weight in the journal.", h2b) }
    return out
}

/** A page heading, nesting, wrapped text, a quote, ordered items and a code block, short enough to capture. */
internal fun captureBlocks(pageUuid: PageUuid = PageUuid(PAGE_ID), firstIndex: Int = 1): List<Block> {
    val out = mutableListOf<Block>()
    fun add(content: String, parent: Block? = null, type: BlockType = BlockType.Bullet): Block =
        fixtureBlock(firstIndex + out.size, content, parent?.let { it.level + 1 } ?: 0, parent, type, pageUuid).also { out += it }

    val h1 = add("# Heading one", type = BlockType.Heading(1))
    add("A short line", h1)
    val h2 = add("## Heading two", h1, BlockType.Heading(2))
    val wrapped = add("A paragraph long enough to wrap onto two or three lines on a narrow phone screen.", h2)
    val child = add("Nested at level three", wrapped)
    add("Nested at level four", child)
    add("### Heading three", h1, BlockType.Heading(3))
    add("> A quoted line", h1, BlockType.Blockquote)
    add("1. First ordered item", h1, BlockType.OrderedListItem(1))
    add("```kotlin\nval x = 1\nprintln(x)\n```", h1, BlockType.CodeFence("kotlin"))
    add("Last line", h1)
    return out
}

private class FakePageViewHost : PageViewHost {
    override val suggestionMatcher = MutableStateFlow<AhoCorasickMatcher?>(null)
    override val localPageNames = MutableStateFlow(emptySet<String>())
    override val uiState = MutableStateFlow(AppState())
    override fun proposeLlmSuggestion(suggestion: PendingLlmSuggestion) = Unit
    override fun exportSelectedBlocks(formatId: String) = Unit
    override fun exportPage(formatId: String) = Unit
    override fun showRenameDialog(page: Page) = Unit
    override fun sendSnackbar(message: String) = Unit
    override suspend fun getBlockContent(blockUuid: String): String? = null
    override fun searchPages(query: String): Flow<List<SearchResultItem>> = emptyFlow()
    override fun navigateToAnnotationEditor(imageAnnotationUuid: String, pageUuid: String?) = Unit
}

/** Real repositories and [BlockStateManager] behind a screen, so captures include the page chrome. */
@OptIn(DirectRepositoryWrite::class)
internal class ScreenFixture(pages: List<Page>, blocks: List<Block>) {
    val pageRepository = InMemoryPageRepository()
    val blockRepository = InMemoryBlockRepository()
    private val graphLoader = GraphLoader(FakeFileSystem(), pageRepository, blockRepository)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    val blockStateManager = BlockStateManager(blockRepository, graphLoader, scope)

    init {
        runBlocking {
            pageRepository.savePages(pages)
            blockRepository.saveBlocks(blocks)
        }
    }

    @Composable
    fun Page(page: Page) {
        StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
            androidx.compose.material3.Surface {
                PageView(
                    page = page,
                    blockRepository = blockRepository,
                    pageRepository = pageRepository,
                    blockStateManager = blockStateManager,
                    currentGraphPath = "",
                    onToggleFavorite = {},
                    onRefresh = {},
                    onLinkClick = {},
                    viewModel = FakePageViewHost(),
                )
            }
        }
    }
}
