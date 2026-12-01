package dev.stapler.stelekit.ui.sketch.v2

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** What stays on screen when the canvas is too short for every bottom overlay. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BottomOverlayLayoutTest {
    @get:Rule
    val rule = createComposeRule()

    private var clearance = -1
    private var chips: ChipRowExtent? = null

    private fun mount(canvasHeight: Int) = rule.setContent {
        BottomOverlayLayout(
            chips = { Box(Modifier.size(100.dp, 48.dp).testTag("chips")) },
            endStack = {
                Box(Modifier.size(100.dp, 100.dp).testTag("pad"))
                Box(Modifier.size(100.dp, 48.dp).testTag("cluster"))
            },
            startPad = 0.dp,
            endPad = 0.dp,
            chipsEndPad = 0.dp,
            bottomPad = 8.dp, // as in the editor
            gap = 0.dp,
            onClearance = { height, row -> clearance = height; chips = row },
            modifier = Modifier.size(320.dp, canvasHeight.dp),
        )
    }

    private fun placed(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true)

    @Test
    fun everythingIsPlaced_When_ThereIsRoom() {
        mount(400)
        listOf("chips", "pad", "cluster").forEach { placed(it).assertIsDisplayed() }
    }

    @Test
    fun theClusterAndChipsSurvive_When_OnlyThePadDoesNotFit() {
        mount(120)
        placed("cluster").assertIsDisplayed()
        placed("chips").assertIsDisplayed()
        placed("pad").assertIsNotDisplayed()
    }

    @Test
    fun nothingIsPlacedOrReported_When_TheCanvasIsShorterThanAnyOverlay() {
        mount(30)
        listOf("chips", "pad", "cluster").forEach { placed(it).assertIsNotDisplayed() }
        rule.runOnIdle {
            assertEquals(0, clearance)
            assertEquals(null, chips)
        }
    }
}
