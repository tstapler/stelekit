package dev.stapler.stelekit.ui.components

import dev.stapler.stelekit.ui.density.BlockMetrics
import dev.stapler.stelekit.ui.density.HandleSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.useLongPressForDrag

/**
 * Shared `detectDragGestures`/`detectDragGesturesAfterLongPress` branch — both the reorder
 * drag handle and the lasso-select bullet need the same long-press-vs-immediate split.
 */
private fun Modifier.dragGesture(
    useLongPress: Boolean,
    onDragStart: (Offset) -> Unit,
    onDrag: (PointerInputChange, Offset) -> Unit,
    onDragEnd: () -> Unit,
): Modifier = pointerInput(useLongPress) {
    if (useLongPress) {
        detectDragGesturesAfterLongPress(
            onDragStart = onDragStart, onDrag = onDrag, onDragEnd = onDragEnd, onDragCancel = onDragEnd,
        )
    } else {
        detectDragGestures(
            onDragStart = onDragStart, onDrag = onDrag, onDragEnd = onDragEnd, onDragCancel = onDragEnd,
        )
    }
}

/** WCAG 2.5.8: no control's hit box is smaller than this, in any density. */
private val MIN_TARGET = 24.dp

/**
 * A [MIN_TARGET] square hit box around a smaller control without moving anything: the row still sees
 * [width] x [height], and the square is placed at ([x], [y]) from that slot's corner.
 */
private fun Modifier.hitBox(width: Dp, height: Dp, x: Dp, y: Dp): Modifier = layout { measurable, _ ->
    val side = MIN_TARGET.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(side, side))
    layout(width.roundToPx(), height.roundToPx()) { placeable.placeRelative(x.roundToPx(), y.roundToPx()) }
}

/**
 * The left-side gutter of a block row: drag handle, collapse/expand toggle,
 * bullet point, and optional debug level indicator.
 */
@Composable
internal fun BlockGutter(
    level: Int,
    isDebugMode: Boolean,
    hasChildren: Boolean,
    isCollapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    isSelected: Boolean = false,
    isInSelectionMode: Boolean = false,
    onToggleSelect: () -> Unit = {},
    blockUuid: String = "",
    onDragStart: (uuid: String, rootY: Float) -> Unit = { _, _ -> },
    onDrag: (rootY: Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onLassoDragStart: (uuid: String) -> Unit = {},
    onLassoDrag: (rootY: Float) -> Unit = {},
    onLassoDragEnd: () -> Unit = {},
    metrics: BlockMetrics = BlockMetrics.Comfortable,
) {
    var isDragging by remember { mutableStateOf(false) }
    var isLassoing by remember { mutableStateOf(false) }
    var isHovered by remember { mutableStateOf(false) }
    val useLongPress = useLongPressForDrag()
    val handle = metrics.handle
    // pointerInput keeps the lambdas it started with; these always call the latest ones.
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnLassoDragStart by rememberUpdatedState(onLassoDragStart)
    val currentOnLassoDrag by rememberUpdatedState(onLassoDrag)
    val currentOnLassoDragEnd by rememberUpdatedState(onLassoDragEnd)

    // Drag Handle or Checkbox (in selection mode).
    // stelekit#238: entering selection mode is a *side effect* of starting a drag
    // (onAutoSelectForDrag, fired from onDragStart when the dragged block wasn't already
    // selected) — isInSelectionMode can flip true while this Box's pointerInput gesture is
    // still active. Swapping to the Checkbox mid-drag would dispose that pointerInput scope,
    // silently cancelling the drag before onDragEnd ever fires. Keep rendering the drag handle
    // for the duration of an active drag regardless of isInSelectionMode.
    if (handle !is HandleSpec.Shown) {
        // No handle: in selection mode the checkbox takes the bullet's slot, below.
    } else if (isInSelectionMode && !isDragging) {
        // Same footprint as the drag handle, so rows do not resize or shift when selection starts.
        Box(
            modifier = Modifier.padding(end = 4.dp).size(handle.width, handle.height),
            contentAlignment = Alignment.Center,
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelect() },
                modifier = Modifier.size(MIN_TARGET)
            )
        }
    } else {
        // In Comfortable the hit area must independently meet the app's 48dp minimum
        // touch target (ux.md criterion 19) — the same "small glyph, large hit box" pattern
        // IconButton uses internally. The gesture detection (pointerInput/detectDragGestures)
        // is attached to this outer 48dp Box, not the 18dp Icon, so the actual draggable
        // region is genuinely 48dp rather than a cosmetic-only padding increase around a
        // small hit area. The contentDescription lives here too so semantics bounds queries
        // (e.g. onNodeWithContentDescription("Drag to move")) measure the real hit area.
        var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Box(
            modifier = Modifier
                // padding is applied OUTSIDE the fixed-size touch target (as external gutter
                // spacing) — it must not be allowed to shrink the hit area itself. size()
                // therefore comes after padding so it forces the exact handle box for
                // everything nested inside it (semantics + both pointerInput gesture detectors).
                .padding(end = 4.dp)
                .size(handle.width, handle.height)
                .semantics { contentDescription = "Drag to move" }
                .onGloballyPositioned { handleCoords = it }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            when (event.type) {
                                PointerEventType.Enter -> isHovered = true
                                PointerEventType.Exit -> isHovered = false
                                else -> {}
                            }
                        }
                    }
                }
                .dragGesture(
                    useLongPress = useLongPress,
                    onDragStart = { startOffset ->
                        isDragging = true
                        isHovered = false
                        currentOnDragStart(blockUuid, (handleCoords?.localToRoot(startOffset) ?: startOffset).y)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        currentOnDrag((handleCoords?.localToRoot(change.position) ?: change.position).y)
                    },
                    onDragEnd = {
                        // The detector also reports a cancel when an idle row's handle is removed
                        // (selection mode starting); that must not end another row's drag.
                        if (isDragging) {
                            isDragging = false
                            currentOnDragEnd()
                        }
                    },
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.DragHandle,
                contentDescription = null,
                modifier = Modifier
                    .size(18.dp)
                    // GAP-012 (Story D.3.1): 0.15 alpha made the handle near-invisible until
                    // hover/drag, hiding an already-implemented, step-count-target-meeting
                    // reorder mechanism from new users (corroborated by
                    // docs/ux/journey-map.md's prior-art finding). 0.45 keeps a visible
                    // "idle" affordance while still brightening further on hover/drag.
                    .graphicsLayer(alpha = if (useLongPress || isHovered || isDragging) 1f else 0.45f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    // The bullet's hit box grows leftwards, so the caret's does too. A 24dp handle has no room to give.
    val caretHitX = if (handle is HandleSpec.Shown && handle.width < 32.dp) (-4).dp else (-8).dp

    // Collapse/expand indicator (caret)
    if (hasChildren) {
        Icon(
            imageVector = if (isCollapsed) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Default.KeyboardArrowDown,
            contentDescription = if (isCollapsed) "Expand" else "Collapse",
            modifier = Modifier
                .zIndex(1f)
                .hitBox(width = 18.dp, height = 18.dp, x = caretHitX, y = 0.dp)
                .clickable { onToggleCollapse() }
                // The glyph stays where it was before the box moved.
                .padding(start = -caretHitX)
                // Unbounded: the icon keeps its size where the padding leaves less than that.
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .size(18.dp)
                .padding(end = 4.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        Spacer(modifier = Modifier.width(18.dp))
        Spacer(modifier = Modifier.width(4.dp))
    }

    // Bullet point. Also the click-and-drag handle for lasso-selecting a
    // contiguous run of blocks: dragging from here across other rows grows the selection to
    // span anchor..pointer, mirroring shift-click's contiguous-range semantics (extendSelectionTo).
    // Deliberately reuses the existing 6dp hit area rather than enlarging it — the drag handle
    // above already owns an expanded 48dp touch target for reorder, and growing the bullet's own
    // box would shift row height/layout and risk the Roborazzi screenshot goldens for no gain on
    // desktop, where this gesture is primarily mouse-driven.
    val bulletEnd = 12.dp
    val bulletHitX = 6.dp + bulletEnd - MIN_TARGET
    var bulletCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // Starting a lasso enters selection mode: keep the bullet, and its gesture, until the pointer is up.
    if (handle == HandleSpec.Hidden && isInSelectionMode && !isLassoing) {
        // As wide as the bullet and its end padding, centred on the first text line: nothing moves.
        Checkbox(
            checked = isSelected,
            onCheckedChange = { onToggleSelect() },
            modifier = Modifier
                .zIndex(1f)
                .padding(top = metrics.textVerticalPadding)
                .hitBox(width = 18.dp, height = 18.dp, x = (-3).dp, y = (-3).dp),
        )
    } else Box(
        modifier = Modifier
            .zIndex(1f)
            .padding(end = bulletEnd, top = metrics.textVerticalPadding + 6.dp)
            // The hit box ends where the content starts: it grows leftwards only.
            .hitBox(width = 6.dp, height = 6.dp, x = bulletHitX, y = (-9).dp)
            .onGloballyPositioned { bulletCoords = it }
            .dragGesture(
                useLongPress = useLongPress,
                onDragStart = { _ ->
                    isLassoing = true
                    currentOnLassoDragStart(blockUuid)
                },
                onDrag = { change, _ ->
                    change.consume()
                    currentOnLassoDrag((bulletCoords?.localToRoot(change.position) ?: change.position).y)
                },
                onDragEnd = {
                    // Idle rows report a cancel when their bullet is swapped out.
                    if (isLassoing) {
                        isLassoing = false
                        currentOnLassoDragEnd()
                    }
                },
            )
            .semantics { contentDescription = "Select blocks" }
            // The dot, drawn where it was before the hit box grew around it.
            .padding(start = -bulletHitX, top = 9.dp)
            .wrapContentSize(Alignment.TopStart)
            .size(6.dp)
            .background(
                color = StelekitTheme.colors.bullet,
                shape = androidx.compose.foundation.shape.CircleShape
            )
    )

    // DEBUG: Show level to diagnose indentation issues
    if (isDebugMode) {
        Text(
            text = "L$level",
            style = MaterialTheme.typography.labelSmall,
            color = androidx.compose.ui.graphics.Color.Red
        )
    }
}
