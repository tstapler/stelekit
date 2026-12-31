package dev.stapler.stelekit.ui.components

import dev.stapler.stelekit.ui.density.currentBlockMetrics
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * Renders a fenced code block with optional language label,
 * monospace font, and horizontal scrolling.
 * Tapping the block enters edit mode.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CodeFenceBlock(
    content: String,
    language: String,
    onStartEditing: () -> Unit,
    modifier: Modifier = Modifier,
    isInSelectionMode: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongPressSelect: (() -> Unit)? = null,
) {
    val codeText = remember(content) { extractCodeBody(content) }
    val cardPadding = currentBlockMetrics().cardVerticalPadding

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onLongClick = onLongPressSelect,
                onClick = { if (isInSelectionMode) onToggleSelect() else onStartEditing() },
            )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = cardPadding)
        ) {
            if (language.isNotBlank()) {
                Text(
                    text = language,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Box(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
            ) {
                SelectionContainer {
                    BasicText(
                        text = codeText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        softWrap = false,
                    )
                }
            }
        }
    }
}
