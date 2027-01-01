// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.dp

private val Dense = BlockMetrics.Comfortable.copy(
    handle = HandleSpec.Shown(32.dp, 32.dp),
    rowVerticalPadding = 0.dp,
    headingTopPadding = 8.dp,
    headingBottomPadding = 2.dp,
    indentStep = 20.dp,
    pageHorizontalPadding = 16.dp,
    quoteVerticalPadding = 2.dp,
    ruleVerticalPadding = 2.dp,
    cardVerticalPadding = 2.dp,
    imageVerticalPadding = 2.dp,
    queryBodyVerticalPadding = 2.dp,
    childDropZoneFloor = 8.dp,
    chrome = PageChrome(
        pageTopPadding = 8.dp,
        headerGap = 8.dp,
        referencesGap = 12.dp,
        referencesDividerGap = 4.dp,
        journalDayGap = 8.dp,
        journalDividerPadding = 8.dp,
        dateHeaderTopPadding = 4.dp,
        dateHeaderBottomPadding = 8.dp,
        tailHeight = 32.dp,
        referenceSectionPadding = 4.dp,
        referenceCardPadding = 2.dp,
        referenceCardContentPadding = 8.dp,
        referenceRowPadding = 2.dp,
    ),
)
private val TightPointer = Dense.copy(handle = HandleSpec.Shown(24.dp, 24.dp))
private val NoHandle = Dense.copy(handle = HandleSpec.Hidden)

private val RelaxedRowMinHeight = 48.dp

/** The only place metrics are chosen. */
fun resolveMetrics(
    format: PageDensityFormat,
    pointerClass: PointerClass,
    mode: InteractionMode,
    activity: RowActivity,
    relaxWhileEditing: Boolean,
): BlockMetrics {
    if (mode == InteractionMode.EDITING) return BlockMetrics.Comfortable
    val resting = when (format) {
        PageDensityFormat.COMFORTABLE -> BlockMetrics.Comfortable
        PageDensityFormat.COMPACT -> Dense
        PageDensityFormat.TIGHT_ON_POINTER -> when (pointerClass) {
            PointerClass.FINE -> TightPointer
            PointerClass.COARSE -> BlockMetrics.Comfortable
        }
        PageDensityFormat.HIDDEN_HANDLE -> NoHandle
    }
    val relaxes = relaxWhileEditing && activity == RowActivity.FOCUSED && resting != BlockMetrics.Comfortable
    return if (relaxes) resting.copy(rowMinHeight = RelaxedRowMinHeight) else resting
}

/** What a page composable needs to resolve its metrics. */
data class DensityContext(
    val format: PageDensityFormat = PageDensityFormat.COMFORTABLE,
    val pointerClass: PointerClass = primaryPointerClass(),
    val mode: InteractionMode = InteractionMode.READING,
    val relaxWhileEditing: Boolean = true,
) {
    fun metrics(activity: RowActivity = RowActivity.IDLE): BlockMetrics =
        resolveMetrics(format, pointerClass, mode, activity, relaxWhileEditing)
}

@Suppress("CompositionLocalAllowlist") // every page, block and reference composable reads it; threading it would touch every signature
val LocalDensityContext = compositionLocalOf { DensityContext() }

@Composable
internal fun currentBlockMetrics(): BlockMetrics = LocalDensityContext.current.metrics()
