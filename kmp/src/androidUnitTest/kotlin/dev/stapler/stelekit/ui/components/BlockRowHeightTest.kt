// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockType
import dev.stapler.stelekit.ui.FontScaled
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val DENSITY = 3f

/**
 * Measured Comfortable row pitch (dp) per block type. Robolectric's fonts, so device text heights
 * can differ by a few dp; rows shorter than the 48dp handle do not depend on the font.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class BlockRowHeightTest {
    @get:Rule
    val rule = createComposeRule()

    private var shown by mutableStateOf<List<Block>>(emptyList())
    private var fontScale by mutableStateOf(1f)
    private var selecting by mutableStateOf(false)

    private fun mountList() {
        rule.setContent {
            FontScaled(fontScale, DENSITY) {
                StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                    // Unbounded height, as inside the screens' LazyColumn.
                    Box(Modifier.verticalScroll(rememberScrollState())) {
                        BlockList(
                            blocks = shown,
                            editingBlockUuid = null,
                            isInSelectionMode = selecting,
                            onStartEditing = {},
                            onStopEditing = {},
                            onContentChange = { _, _, _ -> },
                            onLinkClick = {},
                            onNewBlock = {},
                            onSplitBlock = { _, _ -> },
                        )
                    }
                }
            }
        }
    }

    /** Row tops in dp, from the bullet, which every row draws in every mode. */
    private fun bulletTops(): List<Float> =
        rule.onAllNodesWithContentDescription("Select blocks", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.positionInRoot.y / DENSITY }

    private fun pitch(content: String, type: BlockType): Int {
        shown = listOf(fixtureBlock(1, content, type = type), fixtureBlock(2, content, type = type))
        rule.waitForIdle()
        val (first, second) = bulletTops()
        return (second - first).roundToInt()
    }

    private val rowTypes: List<Triple<String, String, BlockType>> = listOf(
        Triple("one line", "one", BlockType.Bullet),
        Triple("two lines", "one\ntwo", BlockType.Bullet),
        Triple("three lines", "one\ntwo\nthree", BlockType.Bullet),
        Triple("h1", "# Heading", BlockType.Heading(1)),
        Triple("h2", "## Heading", BlockType.Heading(2)),
        Triple("h3", "### Heading", BlockType.Heading(3)),
        Triple("code fence", "```kotlin\nval x = 1\n```", BlockType.CodeFence("kotlin")),
        Triple("quote", "> quoted", BlockType.Blockquote),
        Triple("ordered item", "1. item", BlockType.OrderedListItem(1)),
        Triple("thematic break", "---", BlockType.ThematicBreak),
    )

    private fun measureAllTypes(): Map<String, Int> =
        rowTypes.associate { (name, content, type) -> name to pitch(content, type) }

    @Test
    fun blockList_should_KeepMeasuredPitch_When_Comfortable() {
        mountList()

        val atOne = measureAllTypes()
        fontScale = 2f
        val atTwo = measureAllTypes()
        println("PITCH fontScale=1.0 $atOne")
        println("PITCH fontScale=2.0 $atTwo")

        assertEquals(EXPECTED_AT_1, atOne)
        assertEquals(EXPECTED_AT_2, atTwo)
    }

    @Test
    fun blockList_should_RecordSelectionPitchAndTextColumn_When_Comfortable() {
        mountList()
        shown = (1..5).map { fixtureBlock(it, "line $it") }
        rule.waitForIdle()

        fun textLeftAndWidth() = textNodes().first().let {
            (it.positionInRoot.x / DENSITY).roundToInt() to (it.size.width / DENSITY).roundToInt()
        }
        val idle = bulletTops().zipWithNext { a, b -> (b - a).roundToInt() }
        val idleColumn = textLeftAndWidth()
        selecting = true
        rule.waitForIdle()
        val inSelection = bulletTops().zipWithNext { a, b -> (b - a).roundToInt() }
        val selectionColumn = textLeftAndWidth()
        println("PITCH idle=$idle column=$idleColumn selection=$inSelection column=$selectionColumn")

        assertEquals(List(4) { EXPECTED_ONE_LINE }, idle)
        assertEquals(EXPECTED_IDLE_COLUMN, idleColumn)
        assertEquals(List(4) { EXPECTED_SELECTION_PITCH }, inSelection)
        assertEquals(EXPECTED_SELECTION_COLUMN, selectionColumn)
    }

    @Test
    fun materialControls_should_RecordReservedSize_When_PlacedInARow() {
        rule.setContent {
            FontScaled(1f, DENSITY) {
                StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                    androidx.compose.foundation.layout.Column {
                        Row(Modifier.testTag("checkbox")) { Checkbox(checked = false, onCheckedChange = {}) }
                        Row(Modifier.testTag("iconButton")) {
                            IconButton(onClick = {}) { Icon(Icons.Default.DragHandle, null) }
                        }
                    }
                }
            }
        }
        fun height(tag: String) = (rule.onNodeWithTag(tag).fetchSemanticsNode().size.height / DENSITY).roundToInt()
        println("MATERIAL checkbox=${height("checkbox")} iconButton=${height("iconButton")}")

        assertEquals(48, height("checkbox"))
        assertEquals(48, height("iconButton"))
    }

    private fun textNodes(): List<SemanticsNode> =
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()

    private fun SemanticsNode.lineBottoms(): List<Float> {
        val results = mutableListOf<TextLayoutResult>()
        config.getOrElseNullable(SemanticsActions.GetTextLayoutResult) { null }?.action?.invoke(results)
        val layout = results.firstOrNull() ?: return emptyList()
        val top = positionInRoot.y
        return (0 until layout.lineCount).map { (top + layout.getLineBottom(it)) / DENSITY }
    }

    /** Fully visible block text lines, and where the viewport height went, for gates G12 and G17. */
    private fun measureLongNote(label: String, viewportWidth: Int, viewportHeight: Int, toolbar: Int): Int {
        val visibleBottom = viewportHeight - toolbar
        val page = fixturePage()
        val blocks = longNoteBlocks()
        val fixture = ScreenFixture(listOf(page), blocks)
        rule.setContent { FontScaled(1f, DENSITY) { fixture.Page(page) } }
        rule.waitForIdle()

        val rowTops = bulletTops().map { it - BULLET_OFFSET }
        val texts = textNodes().map { it to it.positionInRoot.y / DENSITY }
        var lines = 0
        var text = 0f
        var textPadding = 0f
        var chrome = 0f
        rowTops.zipWithNext().forEachIndexed { index, (top, bottom) ->
            val inRow = texts.filter { (_, y) -> y >= top && y < bottom }
            lines += inRow.sumOf { (node, _) -> node.lineBottoms().count { it <= visibleBottom } }
            if (bottom > visibleBottom) return@forEachIndexed
            val rowText = inRow.sumOf { (node, _) -> (node.size.height / DENSITY).toDouble() }.toFloat()
            val padding = if (blocks[index].blockType is BlockType.CodeFence) CODE_PADDING else TEXT_PADDING
            text += rowText
            textPadding += padding
            chrome += bottom - top - rowText - padding
        }
        val header = rowTops.first()
        println(
            "LONGNOTE $label ${viewportWidth}x$viewportHeight visibleLines=$lines header=${header.roundToInt()} " +
                "text=${text.roundToInt()} textPadding=${textPadding.roundToInt()} " +
                "toolbar=$toolbar rowChrome=${chrome.roundToInt()}",
        )
        fixture.scope.cancel()
        assertTrue(rowTops.size == blocks.size, "expected every block composed, got ${rowTops.size}")
        return lines
    }

    /** Toolbar heights in dp: idle, then with a block being edited. It covers the bottom of the page. */
    private fun toolbarHeights(): Pair<Int, Int> {
        val block = fixtureBlock(1, "one")
        val fixture = ScreenFixture(listOf(fixturePage()), listOf(block))
        rule.setContent {
            FontScaled(1f, DENSITY) {
                StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                    EditorToolbar(
                        blockStateManager = fixture.blockStateManager,
                        capabilities = EditorCapabilities(),
                        searchViewModel = null,
                        isLeftHanded = false,
                        modifier = Modifier.testTag("toolbar"),
                    )
                }
            }
        }
        fun height() = (rule.onNodeWithTag("toolbar").fetchSemanticsNode().size.height / DENSITY).roundToInt()
        val idle = height()
        fixture.blockStateManager.requestEditBlock(block.uuid)
        rule.waitForIdle()
        val editing = height()
        println("TOOLBAR idle=$idle editing=$editing")
        fixture.scope.cancel()
        return idle to editing
    }

    @Test
    fun editorToolbar_should_RecordHeight_When_IdleAndEditing() {
        assertEquals(EXPECTED_TOOLBAR_PHONE, toolbarHeights())
    }

    @Test
    @Config(sdk = [29], qualifiers = "w1280dp-h800dp-xxhdpi")
    fun editorToolbar_should_RecordHeight_When_DesktopSize() {
        assertEquals(EXPECTED_TOOLBAR_DESKTOP, toolbarHeights())
    }

    @Test
    fun longNote_should_RecordLinesAndHeightSplit_When_Comfortable() {
        assertEquals(EXPECTED_PHONE_LINES, measureLongNote("phone", 360, 780, EXPECTED_TOOLBAR_PHONE.first))
    }

    @Test
    @Config(sdk = [29], qualifiers = "w1280dp-h800dp-xxhdpi")
    fun longNote_should_RecordLinesAndHeightSplit_When_ComfortableOnDesktopSize() {
        assertEquals(EXPECTED_DESKTOP_LINES, measureLongNote("desktop", 1280, 800, EXPECTED_TOOLBAR_DESKTOP.first))
    }

    private companion object {
        /** Bullet top below its row's outer top: 2dp row padding and 10dp bullet padding. */
        const val BULLET_OFFSET = 12f
        const val TEXT_PADDING = 8f
        const val CODE_PADDING = 24f

        val EXPECTED_AT_1 = mapOf(
            "one line" to 52,
            "two lines" to 52,
            "three lines" to 72,
            "h1" to 52,
            "h2" to 52,
            "h3" to 52,
            "code fence" to 64,
            "quote" to 52,
            "ordered item" to 52,
            "thematic break" to 52,
        )
        val EXPECTED_AT_2 = mapOf(
            "one line" to 52,
            "two lines" to 87,
            "three lines" to 124,
            "h1" to 58,
            "h2" to 58,
            "h3" to 53,
            "code fence" to 96,
            "quote" to 57,
            "ordered item" to 52,
            "thematic break" to 52,
        )
        const val EXPECTED_ONE_LINE = 52
        val EXPECTED_IDLE_COLUMN = 92 to 268
        /** Today's rows shrink when selection starts (gate G13). */
        const val EXPECTED_SELECTION_PITCH = 32
        val EXPECTED_SELECTION_COLUMN = 58 to 302
        const val EXPECTED_PHONE_LINES = 21
        const val EXPECTED_DESKTOP_LINES = 15
        val EXPECTED_TOOLBAR_PHONE = 56 to 104
        val EXPECTED_TOOLBAR_DESKTOP = 56 to 104
    }
}
