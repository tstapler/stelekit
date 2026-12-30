// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.abs

private const val SLOP_PX = 1f

/**
 * Keeps the first visible block's text where it is while row heights change (ADR-003): [capture] before
 * the change, then the anchor row's own layout callback scrolls by however far it moved, before draw.
 * If that block is gone by then, the next one down that was visible stands in.
 *
 * [capture] also rewinds the first item to its top: LazyColumn drops an item that shrinks to less than
 * its scroll offset, and a dropped anchor row would never report where it went.
 */
class DensityAnchor(
    private val scrollBy: (Float) -> Unit,
    private val canScrollBack: () -> Boolean,
    private val rewindFirstItem: () -> Unit,
) {
    private class Row(val coordinates: LayoutCoordinates, val textInsetPx: Float) {
        val textY: Float get() = coordinates.positionInRoot().y + textInsetPx
    }

    private val rows = HashMap<String, Row>()
    private var pinned: List<Pair<String, Float>> = emptyList()
    private var correcting = false

    /** Counts density changes composed; positions reported before the next one are still the old layout. */
    private var composed = 0
    private var capturedAt = 0

    fun onDensityComposed() {
        composed++
    }

    /** The scrolling container. */
    var viewport: LayoutCoordinates? = null

    fun onRowPositioned(uuid: String, coordinates: LayoutCoordinates, textInsetPx: Float) {
        val row = Row(coordinates, textInsetPx)
        rows[uuid] = row
        if (correcting || pinned.isEmpty() || composed == capturedAt) return
        val (target, y) = pinned.firstOrNull { it.first in rows } ?: return
        if (target != uuid) return
        val moved = row.textY - y
        if (abs(moved) < SLOP_PX) return
        correcting = true
        try {
            scrollBy(moved)
        } finally {
            correcting = false
        }
    }

    fun removeRow(uuid: String) {
        rows.remove(uuid)
    }

    fun capture() {
        // At the very top the page title stays put instead: scrolling it away to hold a block reads as a jump.
        if (!canScrollBack()) return
        val top = viewport?.takeIf { it.isAttached }?.positionInRoot()?.y ?: return
        val visible = rows.entries
            .filter { it.value.coordinates.isAttached }
            .map { it.key to it.value.textY }
            .filter { it.second >= top - SLOP_PX }
            .sortedBy { it.second }
        pinned = emptyList()
        // Nothing to hold (e.g. scrolled into one tall last block): rewinding would only jump back.
        if (visible.isEmpty()) return
        rewindFirstItem()
        capturedAt = composed
        pinned = visible
    }

    fun release() {
        pinned = emptyList()
    }
}

@Suppress("CompositionLocalAllowlist") // provided by the two page screens; threading it would widen PageContent and BlockList
val LocalDensityAnchor = compositionLocalOf<DensityAnchor?> { null }

/** The anchor for the screen scrolling with [listState], registered while it is composed. */
@Composable
fun rememberDensityAnchor(listState: LazyListState): DensityAnchor? {
    val controller = LocalDensityController.current ?: return null
    val anchor = remember(listState) {
        DensityAnchor(
            scrollBy = { listState.dispatchRawDelta(it) },
            canScrollBack = { listState.canScrollBackward },
            rewindFirstItem = { listState.dispatchRawDelta(-listState.firstVisibleItemScrollOffset.toFloat()) },
        )
    }
    DisposableEffect(controller, anchor) {
        controller.register(anchor)
        onDispose { controller.unregister(anchor) }
    }
    val context = LocalDensityContext.current
    // In composition, so it lands before this frame lays out the new metrics.
    remember(anchor, context) { anchor.onDensityComposed() }
    LaunchedEffect(context) {
        // Both frames pass after the relayout; a later user scroll must not be "corrected".
        withFrameNanos { }
        withFrameNanos { }
        anchor.release()
    }
    return anchor
}
