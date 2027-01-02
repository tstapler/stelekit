// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockType
import dev.stapler.stelekit.ui.FontScaled
import dev.stapler.stelekit.ui.LocalWindowSizeClass
import dev.stapler.stelekit.ui.WindowSizeClass
import dev.stapler.stelekit.ui.density.DensityContext
import dev.stapler.stelekit.ui.density.LocalDensityContext
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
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

/** A block's text must stay where it was when the block turns into its editor. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class ViewEditParityTest {
    @get:Rule
    val rule = createComposeRule()

    private var shown by mutableStateOf<List<Block>>(emptyList())
    private var editing by mutableStateOf<String?>(null)
    private var density by mutableStateOf(DensityContext())

    private val metricSets = listOf(DensityContext(), DensityContext(format = PageDensityFormat.HIDDEN_HANDLE))

    private fun mount() {
        rule.setContent {
            FontScaled(1f, DENSITY) {
                StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                    Box(Modifier.verticalScroll(rememberScrollState())) {
                        CompositionLocalProvider(
                            LocalDensityContext provides density,
                            LocalWindowSizeClass provides WindowSizeClass.COMPACT,
                        ) {
                            BlockList(
                                blocks = shown,
                                editingBlockUuid = editing,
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
    }

    private data class Placed(val left: Float, val top: Float, val fontSize: Float)

    private fun SemanticsNode.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.first()
    }

    private fun SemanticsNode.fontSize(): Float = textLayout().layoutInput.style.fontSize.value

    /** Where the block's text is drawn as a viewer and then as an editor. */
    private fun viewThenEdit(block: Block, viewText: String): Pair<Placed, Placed> {
        shown = listOf(block)
        editing = null
        rule.waitForIdle()
        val view = rule.onNodeWithText(viewText, useUnmergedTree = true).fetchSemanticsNode()
        // A quote's indent is inside its text, so measure from its first character. Not getLineLeft:
        // Android's layout leaves the indent out of it.
        val left = view.positionInRoot.x + view.textLayout().getHorizontalPosition(0, usePrimaryDirection = true)
        val viewed = Placed(left / DENSITY, view.positionInRoot.y / DENSITY, view.fontSize())

        editing = block.uuid.value
        rule.waitForIdle()
        val origin = rule.onNodeWithTag(BLOCK_EDITOR_TEXT_TAG, useUnmergedTree = true).fetchSemanticsNode().positionInRoot
        val field = rule.onNodeWithText(block.content, useUnmergedTree = true).fetchSemanticsNode()
        return viewed to Placed(origin.x / DENSITY, origin.y / DENSITY, field.fontSize())
    }

    private fun assertSamePlace(label: String, placed: Pair<Placed, Placed>) {
        val (view, edit) = placed
        assertTrue(abs(view.left - edit.left) <= 1f && abs(view.top - edit.top) <= 1f, "$label view=$view edit=$edit")
    }

    @Test
    fun blockText_should_NotMove_When_EnteringEdit() {
        mount()
        val cases = listOf(
            Triple("# Plan", BlockType.Heading(1), 22f),
            Triple("## Plan", BlockType.Heading(2), 20f),
            Triple("### Plan", BlockType.Heading(3), 18f),
            Triple("Plan", BlockType.Bullet, 14f),
        )
        // Phone heading sizes.
        cases.forEachIndexed { i, (content, type, size) ->
            for (context in metricSets) {
                density = context
                val placed = viewThenEdit(fixtureBlock(i + 1, content, type = type), "Plan")
                assertSamePlace("$content ${context.format}", placed)
                assertEquals(size, placed.second.fontSize, "$content editor font size")
            }
        }
    }

    @Test
    fun codeAndQuoteEditors_should_KeepLeftEdgeAndPadding_When_RawTextRewraps() {
        mount()
        val cases = listOf(
            Triple("```\nval x = 1\n```", BlockType.CodeFence(""), "val x = 1"),
            Triple("> quoted", BlockType.Blockquote, "quoted"),
            Triple("> quoted\n> twice", BlockType.Blockquote, "quoted\ntwice"),
        )
        cases.forEachIndexed { i, (content, type, viewText) ->
            for (context in metricSets) {
                density = context
                assertSamePlace("$content ${context.format}", viewThenEdit(fixtureBlock(10 + i, content, type = type), viewText))
            }
        }
    }
}
