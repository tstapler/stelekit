// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.review

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.ui.components.PageContent
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.time.Instant

/**
 * Owner-review renders of a long page: `scripts/ui-review.sh LongPageReviewRenderTest`.
 * In a normal test run it only mounts each variant; nothing is captured or compared, so there are no goldens.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class LongPageReviewRenderTest {
    @get:Rule
    val rule = createComposeRule()

    /** [id] is `<label>-<description>`; the label is what the owner answers with. */
    private data class Variant(val id: String, val fontScale: Float)

    private data class Shot(val variant: Variant, val theme: StelekitThemeMode)

    private val variants = listOf(Variant("A-current", 1f), Variant("B-large-font", 1.3f))

    private val lines = listOf(
        0 to "Kitchen renovation",
        1 to "Measure the north wall before ordering cabinets",
        1 to "Ask the electrician about a second circuit for the island, and whether the panel has room",
        2 to "Quote due Friday",
        0 to "Materials",
        1 to "Maple fronts",
        1 to "Quartz counter, 3 cm",
        1 to "Brass pulls",
        0 to "Open questions",
        1 to "Does the window trim need to change if the counter is raised?",
    )

    private val blocks: List<Block> = buildList {
        val parents = mutableMapOf<Int, BlockUuid>()
        List(3) { lines }.flatten().forEachIndexed { i, (level, text) ->
            val uuid = BlockUuid("00000000-0000-0000-0000-${(i + 1).toString().padStart(12, '0')}")
            parents[level] = uuid
            add(
                Block(
                    uuid = uuid,
                    pageUuid = PageUuid("00000000-0000-0000-0000-000000000999"),
                    parentUuid = parents[level - 1],
                    content = text,
                    level = level,
                    position = "a${i.toString().padStart(3, '0')}",
                    createdAt = Instant.fromEpochSeconds(0),
                    updatedAt = Instant.fromEpochSeconds(0),
                )
            )
        }
    }

    @Test
    fun longPage() {
        var shot by mutableStateOf(Shot(variants.first(), StelekitThemeMode.LIGHT))
        rule.setContent { key(shot) { Page(shot) } }

        for (theme in listOf(StelekitThemeMode.LIGHT, StelekitThemeMode.DARK)) {
            for (variant in variants) {
                shot = Shot(variant, theme)
                rule.waitForIdle()
                rule.onAllNodesWithText("Kitchen renovation", useUnmergedTree = true).onFirst().assertExists()
                capture("longpage__${variant.id}__${theme.name.lowercase()}.png")
            }
        }
    }

    private fun capture(name: String) {
        if (System.getProperty("stelekit.ui.review") == "true") rule.onRoot().captureRoboImage(name)
    }

    @Composable
    private fun Page(shot: Shot) {
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density, shot.variant.fontScale)) {
            StelekitTheme(shot.theme) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                        Text("Kitchen", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 16.dp))
                        PageContent(
                            blocks = blocks,
                            isLoading = false,
                            editingBlockUuid = null,
                            editingCursorIndex = null,
                            onAddBlockToPage = {},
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
