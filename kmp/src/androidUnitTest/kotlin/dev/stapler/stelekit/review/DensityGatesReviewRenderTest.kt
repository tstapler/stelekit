// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockType
import dev.stapler.stelekit.ui.LocalWindowSizeClass
import dev.stapler.stelekit.ui.WindowSizeClass
import dev.stapler.stelekit.ui.components.BlockList
import dev.stapler.stelekit.ui.components.BlockViewer
import dev.stapler.stelekit.ui.components.fixtureBlock
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Before/after renders for the two page-density changes to today's look (gates G13 and G14):
 * `scripts/ui-review.sh DensityGatesReviewRenderTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class DensityGatesReviewRenderTest {
    @get:Rule
    val rule = createComposeRule()

    private data class Shot(
        val set: String,
        val variant: String,
        val content: @Composable () -> Unit,
    )

    private val page: List<Block> = listOf(
        fixtureBlock(1, "# Garden plan", type = BlockType.Heading(1)),
        fixtureBlock(2, "The north bed gets afternoon shade from the fence, so it suits greens."),
        fixtureBlock(3, "> Water early, never at night.", type = BlockType.Blockquote),
        fixtureBlock(4, "Check the drip line weekly"),
    )

    private val list: List<Block> = listOf(
        "Measure the north wall before ordering cabinets",
        "Ask the electrician about a second circuit for the island, and whether the panel has room",
        "Quote due Friday",
        "Maple fronts",
        "Quartz counter, 3 cm",
        "Brass pulls",
    ).mapIndexed { i, text -> fixtureBlock(100 + i, text) }

    @Test
    fun densityGates() {
        val shots = editorShots("g14-heading", focused = 0) + editorShots("g14-quote", focused = 2) + selectionShots()
        var shot by mutableStateOf(shots.first())
        rule.setContent { key(shot.set, shot.variant) { Frame(shot.content) } }

        for (next in shots) {
            shot = next
            rule.waitForIdle()
            rule.onAllNodesWithText(if (next.set == "g13-selection") "Quote due" else "drip line", substring = true, useUnmergedTree = true)
                .onFirst().assertExists()
            capture("${next.set}__${next.variant}__light.png")
        }
    }

    /**
     * Before G14 the editor used body text and a 4dp inset for every block type, which is exactly how
     * a plain bullet is still edited: so "before" edits the same content typed as a bullet.
     */
    private fun editorShots(set: String, focused: Int): List<Shot> {
        val uuid = page[focused].uuid.value
        val asBefore = page.mapIndexed { i, b -> if (i == focused) b.copy(blockType = BlockType.Bullet) else b }
        return listOf(
            Shot(set, "A-not-editing") { Blocks(page) },
            Shot(set, "B-editing-before") { Blocks(asBefore, editing = uuid) },
            Shot(set, "C-editing-after") { Blocks(page, editing = uuid) },
        )
    }

    private fun selectionShots(): List<Shot> {
        val selected = setOf(1, 2)
        val uuids = selected.map { list[it].uuid.value }.toSet()
        return listOf(
            Shot("g13-selection", "A-not-selecting") { Blocks(list) },
            Shot("g13-selection", "B-selecting-before") { OldSelectionRows(selected) },
            Shot("g13-selection", "C-selecting-after") { Blocks(list, selected = uuids) },
        )
    }

    @Composable
    private fun Blocks(blocks: List<Block>, editing: String? = null, selected: Set<String> = emptySet()) {
        BlockList(
            blocks = blocks,
            editingBlockUuid = editing,
            selectedBlockUuids = selected,
            isInSelectionMode = selected.isNotEmpty(),
            onStartEditing = {},
            onStopEditing = {},
            onContentChange = { _, _, _ -> },
            onLinkClick = {},
            onNewBlock = {},
            onSplitBlock = { _, _ -> },
        )
    }

    /** The selection rows as they were before G13: an 18dp checkbox where the 48dp handle had been. */
    @Composable
    private fun OldSelectionRows(selected: Set<Int>) {
        Column {
            list.forEachIndexed { i, block ->
                val highlight = if (i in selected) {
                    Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                } else Modifier
                Box(Modifier.fillMaxWidth().then(highlight)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                        Checkbox(checked = i in selected, onCheckedChange = {}, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(22.dp))
                        Box(
                            Modifier.padding(end = 12.dp, top = 10.dp).size(6.dp)
                                .background(StelekitTheme.colors.bullet, CircleShape),
                        )
                        BlockViewer(
                            content = block.content,
                            textColor = MaterialTheme.colorScheme.onBackground,
                            resolvedRefs = emptyMap(),
                            linkColor = MaterialTheme.colorScheme.primary,
                            onLinkClick = {},
                            onStartEditing = {},
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun Frame(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalWindowSizeClass provides WindowSizeClass.COMPACT) {
            StelekitTheme(StelekitThemeMode.LIGHT) {
                Surface(Modifier.fillMaxSize()) {
                    // Scrolling, as on the real screens: block rows expect unbounded height.
                    Box(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)) {
                        content()
                    }
                }
            }
        }
    }

    private fun capture(name: String) {
        if (System.getProperty("stelekit.ui.review") == "true") rule.onRoot().captureRoboImage(name)
    }
}
