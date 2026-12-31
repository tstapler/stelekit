// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Decides when a line's text field must take the saved block's text.
 *
 * The field runs ahead of the block while its own edits are being saved, and falls behind when anything else writes
 * the block: an accepted page suggestion, undo, a split, a file reload. Versions cannot tell the two apart, because the
 * editor, the block manager and the database each count for themselves. A field that wrongly believes it is ahead
 * shows old text, and the next keystroke saves that old text over the block. So this goes by the text: the block
 * holding something the field sent is an echo, and anything else is news.
 */
internal class BlockTextSync(content: String, version: Long) {
    private var lastSeen = content

    /** Texts the field sent that the block has not been seen to hold yet, oldest first. */
    private val unconfirmed = ArrayDeque<String>()

    /** At least as high as every version seen or issued here. */
    var version: Long = version
        private set

    fun nextVersion(): Long = ++version

    fun onSent(text: String) {
        unconfirmed.addLast(text)
    }

    /** Records the block as it is now; true when the field, showing [fieldText], must take [content]. */
    fun mustAdopt(content: String, version: Long, fieldText: String): Boolean {
        this.version = maxOf(this.version, version)
        val changed = content != lastSeen
        lastSeen = content
        if (content == fieldText) {
            unconfirmed.clear()
            return false
        }
        val echo = unconfirmed.indexOf(content)
        if (echo >= 0) {
            repeat(echo + 1) { unconfirmed.removeFirst() }
            return false
        }
        // The block has not moved and the field's edits are still on their way to it.
        if (!changed && unconfirmed.isNotEmpty()) return false
        unconfirmed.clear()
        return true
    }
}

/**
 * [content] in place of this value's text, with the selection still around the same words: an end before the change
 * stays, one after it moves along, and one inside it lands at the end of the new part. A cursor right where text was put
 * in goes after that text, as it does when typing.
 */
internal fun TextFieldValue.withContent(content: String): TextFieldValue {
    val prefix = text.commonPrefixWith(content).length
    val suffix = text.substring(prefix).commonSuffixWith(content.substring(prefix)).length
    val putInAtCursor = selection.collapsed && selection.start == prefix && prefix + suffix == text.length
    fun moved(offset: Int) = when {
        offset <= prefix && !putInAtCursor -> offset
        offset >= text.length - suffix -> offset + content.length - text.length
        else -> content.length - suffix
    }
    return TextFieldValue(content, TextRange(moved(selection.start), moved(selection.end)))
}
