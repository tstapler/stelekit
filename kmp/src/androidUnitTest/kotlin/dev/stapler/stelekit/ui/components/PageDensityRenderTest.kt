// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import com.github.takahirom.roborazzi.captureRoboImage
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockType
import dev.stapler.stelekit.query.QueryExecutor
import dev.stapler.stelekit.ui.FontScaled
import dev.stapler.stelekit.ui.density.DensityContext
import dev.stapler.stelekit.ui.density.LocalDensityContext
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.density.PointerClass
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

private const val DENSITY = 3f

/** Goldens of each density format: phone, desktop, image/Mermaid/query blocks, large font and RTL. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class PageDensityRenderTest {
    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val page = fixturePage(name = "Density")

    /** TIGHT_ON_POINTER on a touch screen is Comfortable, so only the desktop captures include it. */
    private val phoneFormats =
        listOf(PageDensityFormat.COMFORTABLE, PageDensityFormat.COMPACT, PageDensityFormat.HIDDEN_HANDLE)

    private var context by mutableStateOf(DensityContext(pointerClass = PointerClass.COARSE))

    private fun mount(
        blocks: List<Block>,
        fontScale: Float = 1f,
        direction: LayoutDirection = LayoutDirection.Ltr,
        density: Float = DENSITY,
    ): ScreenFixture {
        val fixture = ScreenFixture(listOf(page), blocks)
        val queries = QueryBlockContext(
            executor = QueryExecutor(fixture.blockRepository, fixture.pageRepository, fixture.blockRepository),
            pageRepository = fixture.pageRepository,
            enabled = true,
        )
        rule.setContent {
            FontScaled(fontScale, density) {
                CompositionLocalProvider(
                    LocalDensityContext provides context,
                    LocalQueryBlockContext provides queries,
                    LocalLayoutDirection provides direction,
                ) { fixture.Page(page) }
            }
        }
        return fixture
    }

    private fun captureEach(
        set: String,
        formats: List<PageDensityFormat>,
        pointer: PointerClass = PointerClass.COARSE,
        check: () -> Unit = {},
    ) {
        for (format in formats) {
            context = DensityContext(format = format, pointerClass = pointer)
            rule.waitForIdle()
            check()
            rule.onRoot().captureRoboImage("density-$set-${format.name.lowercase()}.png")
        }
    }

    @Test
    fun render_should_MatchGolden_When_EachFormatOnPhone() {
        val fixture = mount(captureBlocks())
        captureEach("phone", phoneFormats)
        fixture.scope.cancel()
    }

    @Test
    @Config(sdk = [29], qualifiers = "w1280dp-h800dp-mdpi")
    fun render_should_MatchGolden_When_EachFormatOnDesktop() {
        val fixture = mount(captureBlocks(), density = 1f)
        captureEach("desktop", PageDensityFormat.entries, PointerClass.FINE)
        fixture.scope.cancel()
    }

    /** Mermaid draws in a WebView, which Robolectric cannot paint: its source card is what is captured. */
    @Test
    fun render_should_NotOverlap_When_ImageMermaidAndQueryBlocks() {
        val png = folder.newFile("swatch.png")
        png.outputStream().use { out ->
            Bitmap.createBitmap(300, 120, Bitmap.Config.ARGB_8888)
                .apply { eraseColor(Color.rgb(70, 130, 180)) }
                .compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        var index = 0
        fun block(content: String, type: BlockType = BlockType.Bullet) = fixtureBlock(++index, content, type = type)
        val fixture = mount(
            listOf(
                block("Before the image"),
                block("![swatch](file://${png.absolutePath})"),
                block("```mermaid\ngraph TD\n  A --> B\n```", BlockType.CodeFence("mermaid")),
                block("{{query (task TODO)}}"),
                block("TODO Buy seeds"),
                block("TODO Fix the gate"),
                block("After the query"),
            ),
        )
        rule.waitUntil(LOAD_TIMEOUT_MS) {
            rule.onNodeWithContentDescription("swatch").fetchSemanticsNode().size.height > 0
        }
        rule.waitUntil(LOAD_TIMEOUT_MS) {
            rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .any { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text == "2 results" }
        }
        captureEach("blocks", phoneFormats) {
            val image = rule.onNodeWithContentDescription("swatch").fetchSemanticsNode().boundsInRoot
            val before = rule.onNodeWithText("Before the image", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue(image.top >= before.bottom - 1f, "image $image overlaps $before")
            assertTextNeitherOverlapsNorClips()
        }
        fixture.scope.cancel()
    }

    @Test
    fun render_should_NotClipOrOverlap_When_FontScale2() {
        val fixture = mount(stressBlocks(), fontScale = 2f)
        captureEach("font2", phoneFormats) { assertTextNeitherOverlapsNorClips() }
        fixture.scope.cancel()
    }

    @Test
    fun render_should_NotClipOrOverlap_When_RightToLeft() {
        val fixture = mount(stressBlocks(), direction = LayoutDirection.Rtl)
        captureEach("rtl", phoneFormats) { assertTextNeitherOverlapsNorClips() }
        fixture.scope.cancel()
    }

    /** A wrapped line, a heading, right-to-left text and a chain nested to level 8. */
    private fun stressBlocks(): List<Block> {
        val out = mutableListOf<Block>()
        fun add(content: String, parent: Block? = null, type: BlockType = BlockType.Bullet): Block =
            fixtureBlock(out.size + 1, content, parent?.let { it.level + 1 } ?: 0, parent, type).also { out += it }

        add("## Heading", type = BlockType.Heading(2))
        add("A line long enough to wrap onto more than one row on a phone.")
        add("שלום עולם, זו שורה בעברית")
        var parent = add("level 0")
        for (level in 1..8) parent = add("level $level", parent)
        return out
    }

    private fun assertTextNeitherOverlapsNorClips() {
        val nodes = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
        val boxes = nodes.map { it.boundsInRoot }.filter { !it.isEmpty }
        boxes.forEachIndexed { i, a ->
            boxes.drop(i + 1).forEach { b -> assertTrue(!a.deflate(1f).overlaps(b.deflate(1f)), "$a overlaps $b") }
        }
        nodes.forEach { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val layout = results.firstOrNull() ?: return@forEach
            val bottom = layout.getLineBottom(layout.lineCount - 1)
            assertTrue(bottom <= node.size.height + 1.5f, "clipped: $bottom > ${node.size.height}")
        }
    }

    private companion object {
        const val LOAD_TIMEOUT_MS = 10_000L
    }
}
