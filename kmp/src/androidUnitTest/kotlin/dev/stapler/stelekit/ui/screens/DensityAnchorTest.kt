// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.screens

import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.repository.DirectRepositoryWrite
import dev.stapler.stelekit.repository.JournalService
import dev.stapler.stelekit.ui.DensityShell
import dev.stapler.stelekit.ui.MemorySettings
import dev.stapler.stelekit.ui.components.ScreenFixture
import dev.stapler.stelekit.ui.components.fixtureBlock
import dev.stapler.stelekit.ui.components.fixturePage
import dev.stapler.stelekit.ui.density.DensityController
import dev.stapler.stelekit.ui.density.DensityTrigger
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val DENSITY = 3f

/** A block the reader is looking at stays put when the row heights around it change. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class DensityAnchorTest {
    @get:Rule
    val rule = createComposeRule()

    private val controller = DensityController(MemorySettings())
    private val page = fixturePage()
    private val blocks = (1..100).map { fixtureBlock(it, "line $it") }
    private val fixture = ScreenFixture(listOf(page), blocks)

    private fun mount() {
        rule.setContent { DensityShell(controller) { fixture.Page(page) } }
        rule.waitForIdle()
    }

    private fun scrollBy(dp: Float) {
        rule.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dp * DENSITY) }
        rule.waitForIdle()
    }

    /** Text to y in dp, for every composed block text, top first. */
    private fun texts(): List<Pair<String, Float>> =
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .mapNotNull { node ->
                val text = node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
                text?.let { it to node.positionInRoot.y / DENSITY }
            }
            .sortedBy { it.second }

    private fun firstVisible(prefix: String = "line "): Pair<String, Float> =
        texts().first { it.first.startsWith(prefix) && it.second >= 0f }

    private fun yOf(text: String, label: String = ""): Float =
        checkNotNull(texts().firstOrNull { it.first == text }) { "$label: $text left composition; ${texts().take(8)}" }.second

    private fun switchTo(format: PageDensityFormat) {
        controller.requestFormat(format, DensityTrigger.SETTINGS)
        rule.waitForIdle()
    }

    private fun assertStays(anchor: Pair<String, Float>, label: String) {
        val y = yOf(anchor.first, label)
        assertTrue(abs(y - anchor.second) <= 1f, "$label: ${anchor.first} moved ${anchor.second} -> $y")
    }

    private fun assertEveryFormatKeeps(label: String, anchor: () -> Pair<String, Float>) {
        for (format in listOf(PageDensityFormat.COMPACT, PageDensityFormat.HIDDEN_HANDLE, PageDensityFormat.COMFORTABLE)) {
            val before = anchor()
            switchTo(format)
            assertStays(before, "$label $format")
        }
    }

    @Test
    fun formatSwitch_should_KeepFirstVisibleBlock_When_PageScrolled() {
        mount()
        scrollBy(39 * 52f)
        assertTrue(firstVisible().first.removePrefix("line ").toInt() in 35..45, "at ${firstVisible()}")

        assertEveryFormatKeeps("middle") { firstVisible() }
        fixture.scope.cancel()
    }

    @Test
    fun formatSwitch_should_KeepFirstVisibleBlock_When_AtListEnds() {
        mount()
        val top = yOf("line 1")
        switchTo(PageDensityFormat.COMPACT)
        // Unscrolled, the title stays where it is, so the first block moves at most by its own padding.
        assertTrue(yOf("line 1") <= top, "first block moved down: $top -> ${yOf("line 1")}")
        switchTo(PageDensityFormat.COMFORTABLE)
        assertEquals(top, yOf("line 1"))

        // At the end there is nothing below to scroll into view: the list stays at its end, with no gap.
        scrollBy(100 * 52f)
        val lastBefore = yOf("line 100")
        switchTo(PageDensityFormat.COMPACT)
        val lastAfter = yOf("line 100")
        assertTrue(lastAfter in (lastBefore - 1f)..780f, "end: line 100 moved $lastBefore -> $lastAfter")
        val before = firstVisible()
        switchTo(PageDensityFormat.COMFORTABLE)
        assertStays(before, "from the end back to Comfortable")
        fixture.scope.cancel()
    }

    @Test
    fun formatSwitch_should_KeepFirstVisibleBlock_When_JournalsScrolledAcrossDays() {
        val days = listOf(28, 27).map { day ->
            fixturePage(name = "2026-03-$day", uuid = PageUuid("00000000-0000-0000-0000-0000000000$day"))
                .copy(isJournal = true, journalDate = LocalDate(2026, 3, day))
        }
        val entries = days.flatMapIndexed { d, day ->
            (1..30).map { fixtureBlock(d * 100 + it, "day$d entry $it", pageUuid = day.uuid) }
        }
        val journalFixture = ScreenFixture(days, entries)
        val journals = JournalsViewModel(
            JournalService(journalFixture.pageRepository, journalFixture.blockRepository),
            journalFixture.blockStateManager,
            journalFixture.scope,
        )
        rule.setContent {
            DensityShell(controller) {
                StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                    Surface { JournalsView(viewModel = journals, isDebugMode = false, onLinkClick = {}) }
                }
            }
        }
        rule.waitForIdle()
        // Puts the end of the first day and the start of the second on screen.
        scrollBy(28 * 52f)

        assertEveryFormatKeeps("journals") { firstVisible("day") }
        journalFixture.scope.cancel()
        fixture.scope.cancel()
    }

    @OptIn(DirectRepositoryWrite::class)
    @Test
    fun anchor_should_FallBackToNearestBlock_When_AnchorRemovedExternally() {
        mount()
        scrollBy(39 * 52f)
        val visible = texts().filter { it.first.startsWith("line ") && it.second >= 0f }
        val (gone, next) = visible[0] to visible[1]

        // The anchor is captured, then its block disappears before the new rows are laid out.
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            controller.requestFormat(PageDensityFormat.COMPACT, DensityTrigger.SETTINGS)
            runBlocking {
                fixture.blockRepository.deleteBlock(blocks.first { it.content == gone.first }.uuid, deleteChildren = true)
            }
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertStays(next, "fallback")
        fixture.scope.cancel()
    }
}
