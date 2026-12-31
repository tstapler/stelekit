// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockType
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.ui.components.BlockList
import dev.stapler.stelekit.ui.density.DensityContext
import dev.stapler.stelekit.ui.density.DensityController
import dev.stapler.stelekit.ui.density.DensityTrigger
import dev.stapler.stelekit.ui.density.LocalDensityContext
import dev.stapler.stelekit.ui.density.LocalDensityController
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.density.label
import kotlin.time.Instant

internal const val UNDER_48DP_NOTICE = "Touch targets below 48dp."
internal const val DENSITY_PREVIEW_TAG = "density-preview"

private val PageDensityFormat.effect: String
    get() = when (this) {
        PageDensityFormat.COMFORTABLE -> "Today's spacing"
        PageDensityFormat.COMPACT -> "More blocks per screen; smaller drag targets"
        PageDensityFormat.TIGHT_ON_POINTER -> "Compact with a mouse; touch unchanged"
        PageDensityFormat.HIDDEN_HANDLE -> "Most blocks; no drag handle, reorder with the toolbar arrows"
    }

/** Whether a finger gets targets smaller than 48dp in this format. */
private val PageDensityFormat.hasSmallTouchTargets: Boolean
    get() = this == PageDensityFormat.COMPACT || this == PageDensityFormat.HIDDEN_HANDLE

@Composable
fun DensitySettingsSection(controller: DensityController, modifier: Modifier = Modifier) {
    val prefs = controller.preferences.prefs
    Column(modifier) {
        DensityPreview(prefs.format)
        Column(Modifier.selectableGroup()) {
            PageDensityFormat.entries.forEach { format ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = prefs.format == format,
                            role = Role.RadioButton,
                            onClick = { controller.requestFormat(format, DensityTrigger.SETTINGS) },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = prefs.format == format, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(format.label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            format.effect,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (format.hasSmallTouchTargets) {
                            Text(
                                UNDER_48DP_NOTICE,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun previewBlocks(): List<Block> {
    val page = PageUuid("00000000-0000-0000-0000-0000000000d0")
    val epoch = Instant.fromEpochSeconds(0)
    val uuids = (1..4).map { BlockUuid("00000000-0000-0000-0000-0000000000d$it") }
    fun block(i: Int, content: String, level: Int, type: BlockType = BlockType.Bullet) = Block(
        uuid = uuids[i],
        pageUuid = page,
        parentUuid = if (level == 0) null else uuids[0],
        content = content,
        level = level,
        position = "a$i",
        createdAt = epoch,
        updatedAt = epoch,
        blockType = type,
    )
    return listOf(
        block(0, "## Garden", 0, BlockType.Heading(2)),
        block(1, "Water early in the morning", 1),
        block(2, "A longer note that wraps onto a second line to show how paragraphs read.", 1),
        block(3, "TODO order compost", 1),
    )
}

/** The real block rows at the picked density. It has its own context and takes no edits. */
@Composable
private fun DensityPreview(format: PageDensityFormat) {
    val blocks = remember { previewBlocks() }
    Surface(
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag(DENSITY_PREVIEW_TAG),
    ) {
        CompositionLocalProvider(
            LocalDensityContext provides DensityContext(format = format),
            LocalDensityController provides null,
        ) {
            BlockList(
                blocks = blocks,
                editingBlockUuid = null,
                onStartEditing = {},
                onStopEditing = {},
                onContentChange = { _, _, _ -> },
                onLinkClick = {},
                onNewBlock = {},
                onSplitBlock = { _, _ -> },
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}
