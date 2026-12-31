package dev.stapler.stelekit.ui.components

/**
 * Represents a single page-name suggestion within a specific block on screen.
 * Used by [SuggestionNavigatorPanel] to let users browse and resolve all
 * suggestions on the current screen in one workflow.
 */
data class SuggestionItem(
    val blockUuid: String,
    val canonicalName: String,
    /** Start offset (inclusive) of the match within [blockUuid]'s content string. */
    val contentStart: Int,
    /** End offset (exclusive) of the match within [blockUuid]'s content string. */
    val contentEnd: Int,
    /** The text found there, to recognise that the line has changed since. */
    val matchedText: String,
)

/**
 * Turns the suggestion at [index] into a link, with [content] reading a block's current text and [write] saving it, and
 * returns the suggestions that remain. Those further along the same line move with it: left where they were, the
 * next one would be linked over the wrong words. One whose text is no longer there is dropped, not linked.
 */
internal fun List<SuggestionItem>.linkAt(
    index: Int,
    content: (blockUuid: String) -> String?,
    write: (blockUuid: String, newContent: String) -> Unit,
): List<SuggestionItem> {
    val item = getOrNull(index) ?: return this
    val rest = filterIndexed { i, _ -> i != index }
    val text = content(item.blockUuid) ?: return rest
    if (!text.startsWith(item.matchedText, item.contentStart)) return rest
    val link = "[[${item.canonicalName}]]"
    write(item.blockUuid, text.replaceRange(item.contentStart, item.contentEnd, link))
    val shift = link.length - (item.contentEnd - item.contentStart)
    return rest.map {
        if (it.blockUuid != item.blockUuid || it.contentStart < item.contentEnd) it
        else it.copy(contentStart = it.contentStart + shift, contentEnd = it.contentEnd + shift)
    }
}
