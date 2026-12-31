// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A page-density choice. Font size and line height do not vary with it, only spacing. */
enum class PageDensityFormat { COMFORTABLE, COMPACT, TIGHT_ON_POINTER, HIDDEN_HANDLE }

/** Not derived from text focus. */
enum class InteractionMode { READING, EDITING }

/** [FOCUSED] is the one row that holds text focus. */
enum class RowActivity { IDLE, FOCUSED }

/** The drag handle's hit box. */
sealed interface HandleSpec {
    data object Hidden : HandleSpec
    data class Shown(val width: Dp, val height: Dp) : HandleSpec
}

/** Spacing around the block list: page margins, journal day separators and the references panel. */
data class PageChrome(
    val pageTopPadding: Dp,
    val headerGap: Dp,
    val referencesGap: Dp,
    val referencesDividerGap: Dp,
    val journalDayGap: Dp,
    val journalDividerPadding: Dp,
    val dateHeaderTopPadding: Dp,
    val dateHeaderBottomPadding: Dp,
    /** The tap-to-add area under the last block. */
    val tailHeight: Dp,
    val referenceSectionPadding: Dp,
    val referenceCardPadding: Dp,
    val referenceCardContentPadding: Dp,
    val referenceRowPadding: Dp,
)

/** Every spacing and target size that varies with page density. */
data class BlockMetrics(
    val handle: HandleSpec,
    val rowVerticalPadding: Dp,
    val rowMinHeight: Dp,
    val textVerticalPadding: Dp,
    val headingTopPadding: Dp,
    val headingBottomPadding: Dp,
    val indentStep: Dp,
    val pageHorizontalPadding: Dp,
    val quoteVerticalPadding: Dp,
    val ruleVerticalPadding: Dp,
    /** Inside code fence and Mermaid cards. */
    val cardVerticalPadding: Dp,
    val imageVerticalPadding: Dp,
    val queryBodyVerticalPadding: Dp,
    /** Least height of the "drop as child" zone of a row. */
    val childDropZoneFloor: Dp,
    val chrome: PageChrome,
) {
    /** Indent guide x within its level: just right of the handle's centre. */
    val indentGuideOffset: Dp
        get() = when (handle) {
            is HandleSpec.Shown -> handle.width / 2 + 6.dp
            HandleSpec.Hidden -> 6.dp
        }

    /** How far above the pointer the drag ghost is drawn. */
    val dragGhostOffset: Dp
        get() = when (handle) {
            is HandleSpec.Shown -> handle.height / 2
            HandleSpec.Hidden -> 16.dp
        }

    companion object {
        /** The layout with no density choice made. */
        val Comfortable = BlockMetrics(
            handle = HandleSpec.Shown(48.dp, 48.dp),
            rowVerticalPadding = 2.dp,
            rowMinHeight = 0.dp,
            textVerticalPadding = 4.dp,
            headingTopPadding = 4.dp,
            headingBottomPadding = 4.dp,
            indentStep = 24.dp,
            pageHorizontalPadding = 24.dp,
            quoteVerticalPadding = 4.dp,
            ruleVerticalPadding = 8.dp,
            cardVerticalPadding = 12.dp,
            imageVerticalPadding = 4.dp,
            queryBodyVerticalPadding = 6.dp,
            childDropZoneFloor = 12.dp,
            chrome = PageChrome(
                pageTopPadding = 16.dp,
                headerGap = 16.dp,
                referencesGap = 24.dp,
                referencesDividerGap = 8.dp,
                journalDayGap = 24.dp,
                journalDividerPadding = 16.dp,
                dateHeaderTopPadding = 8.dp,
                dateHeaderBottomPadding = 16.dp,
                tailHeight = 48.dp,
                referenceSectionPadding = 8.dp,
                referenceCardPadding = 4.dp,
                referenceCardContentPadding = 12.dp,
                referenceRowPadding = 4.dp,
            ),
        )
    }
}
