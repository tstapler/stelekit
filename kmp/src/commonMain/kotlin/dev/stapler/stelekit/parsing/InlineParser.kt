package dev.stapler.stelekit.parsing

import dev.stapler.stelekit.parsing.ast.*
import dev.stapler.stelekit.parsing.lexer.*

class InlineParser(private val source: CharSequence) {
    private val lexer = Lexer(source)
    private var currentToken = lexer.nextToken()

    // A failed `[` fails the same way on every retry; without this, nested ones are exponential.
    private val failedLinkStarts = mutableSetOf<Int>()
    private val failedSpanStarts = mutableSetOf<Int>()

    // Where the last search for a `>` or for a label's `](...)` was in vain. One that starts in there ends the same way,
    // so a long line with many a lone `<` or `[` is scanned once and not once for each.
    private var noAngleClose = IntRange.EMPTY
    private var noLabelClose = IntRange.EMPTY

    // Each opener without an end scans the rest of its line, and openers nest. Text from a web page can be made of
    // nothing else, so past these limits an opener is plain text. Notes come nowhere near them.
    private var steps = 0L
    private val maxSteps = MIN_STEPS + STEPS_PER_CHAR * source.length
    private var depth = 0

    /** True when [parse] met one of those limits, so the rest was taken for plain text. */
    var gaveUp = false
        private set

    fun parse(): List<InlineNode> = parseSlots().map { it.node }

    /**
     * Same as [parse] but also returns each top-level node's source offset range in
     * [source]. Only top-level (depth-0) nodes are tracked — nested children (inside
     * Bold/Italic/etc.) don't need offsets since suggestion/link annotations are only
     * ever applied to top-level plain text.
     */
    fun parseWithRanges(): List<Pair<InlineNode, IntRange>> =
        parseSlots().map { it.node to (it.start until it.end) }

    private data class Slot(val node: InlineNode, val start: Int, val end: Int)

    private fun parseSlots(): List<Slot> {
        val slots = mutableListOf<Slot>()
        while (currentToken.type != TokenType.EOF) {
            val start = currentToken.start
            val node = parseExpression(0)
            val end = currentToken.start
            // Hard line break: trailing two spaces + newline
            if (node is TextNode && node.content == "\n") {
                val prev = slots.lastOrNull()?.node
                if (prev is TextNode && prev.content.endsWith("  ")) {
                    // Single node with trailing two spaces
                    val prevSlot = slots[slots.lastIndex]
                    slots[slots.lastIndex] =
                        prevSlot.copy(node = TextNode(prev.content.dropLast(2)), end = prevSlot.end - 2)
                    slots.add(Slot(HardBreakNode, prevSlot.end - 2, end))
                    continue
                } else if (slots.size >= 2 && prev is TextNode && prev.content.isBlank()) {
                    // Previous node is whitespace — check if second-to-last also has trailing space
                    val secondPrevSlot = slots[slots.size - 2]
                    val secondPrev = secondPrevSlot.node
                    if (secondPrev is TextNode && secondPrev.content.endsWith(" ")) {
                        // Remove trailing space from secondPrev and remove the space-only prev node
                        slots[slots.size - 2] =
                            secondPrevSlot.copy(node = TextNode(secondPrev.content.dropLast(1)), end = secondPrevSlot.end - 1)
                        slots.removeAt(slots.lastIndex)
                        slots.add(Slot(HardBreakNode, secondPrevSlot.end - 1, end))
                        continue
                    } else if (secondPrev is TextNode && secondPrev.content.isBlank()) {
                        // Both prev nodes are blank spaces — that counts as trailing two spaces
                        slots.removeAt(slots.lastIndex)
                        val removedSecond = slots.removeAt(slots.lastIndex)
                        slots.add(Slot(HardBreakNode, removedSecond.start, end))
                        continue
                    }
                }
            }
            slots.add(Slot(node, start, end))
        }
        return slots
    }

    private fun parseExpression(precedence: Int): InlineNode {
        var token = currentToken
        advance()

        var left = parsePrefix(token)

        while (precedence < currentPrecedence) {
            token = currentToken
            advance()
            left = parseInfix(left, token)
        }
        return left
    }

    private fun parsePrefix(token: Token): InlineNode {
        if (steps > maxSteps || depth >= MAX_DEPTH) {
            gaveUp = true
            return parseTextOrTaskMarker(source, token)
        }
        depth++
        return when (token.type) {
            TokenType.TEXT -> parseTextOrTaskMarker(source, token)
            TokenType.WS, TokenType.COLON, TokenType.NEWLINE -> TextNode(token.text(source).toString())
            TokenType.L_BRACKET -> parseLink(token)
            TokenType.L_PAREN -> TextNode("(") // Was parseBlockRef, now handled by BLOCK_REF_OPEN
            TokenType.BLOCK_REF_OPEN -> parseBlockRef(token)
            TokenType.STAR -> parseEmphasis(token, TokenType.STAR)
            TokenType.UNDERSCORE -> parseEmphasis(token, TokenType.UNDERSCORE)
            TokenType.TILDE -> parseEmphasis(token, TokenType.TILDE)
            TokenType.BACKTICK -> parseCode(token)
            TokenType.HASH -> parseTag(token)
            TokenType.MACRO_OPEN -> parseMacro()
            TokenType.EQ -> {
                val len = token.end - token.start
                if (len >= 2) parseHighlight(token) else TextNode(token.text(source).toString())
            }
            TokenType.EXCLAMATION -> parseImage()
            TokenType.L_ANGLE -> parseAutoLink()
            TokenType.CARET -> {
                if (currentToken.type == TokenType.L_BRACE) parseSuperscript()
                else TextNode("^")
            }
            TokenType.BACKSLASH -> {
                if (currentToken.type == TokenType.NEWLINE) {
                    advance() // consume newline
                    HardBreakNode
                } else {
                    TextNode("\\")
                }
            }
            TokenType.PIPE, TokenType.R_ANGLE, TokenType.L_BRACE, TokenType.R_BRACE -> TextNode(token.text(source).toString())
            else -> TextNode(token.text(source).toString())
        }.also { depth-- }
    }

    private fun parseInfix(left: InlineNode, _token: Token): InlineNode {
        return left // Placeholder
    }

    private val currentPrecedence: Int = 0

    private fun parseMacro(): InlineNode {
        // Parse {{name args}}
        // currentToken is whatever comes after MACRO_OPEN
        val nameSb = StringBuilder()
        val argSb = StringBuilder()
        var nameCollected = false

        while (currentToken.type != TokenType.MACRO_CLOSE && currentToken.type != TokenType.EOF) {
            if (!nameCollected) {
                if (currentToken.type == TokenType.WS) {
                    // First WS after name means name is done
                    nameCollected = true
                    advance()
                } else {
                    nameSb.append(currentToken.text(source))
                    advance()
                }
            } else {
                argSb.append(currentToken.text(source))
                advance()
            }
        }
        if (currentToken.type == TokenType.MACRO_CLOSE) advance()

        val name = nameSb.toString()
        val args = argSb.toString()
        return if (args.isNotEmpty()) {
            MacroNode(name = name, arguments = listOf(args))
        } else {
            MacroNode(name = name, arguments = emptyList())
        }
    }

    private fun parseHighlight(_token: Token): InlineNode {
        if (_token.start in failedSpanStarts) return TextNode("==")
        // ==text==
        val savedLexerState = lexer.saveState()
        val savedToken = currentToken
        val children = mutableListOf<InlineNode>()

        while (currentToken.type != TokenType.EOF && currentToken.type != TokenType.NEWLINE) {
            if (currentToken.type == TokenType.EQ) {
                val closeLen = currentToken.end - currentToken.start
                if (closeLen >= 2) {
                    advance() // consume closing ==
                    return HighlightNode(children)
                }
            }
            children.add(parseExpression(0))
        }

        // No closing == found — backtrack
        failedSpanStarts.add(_token.start)
        lexer.restoreState(savedLexerState)
        currentToken = savedToken
        return TextNode("==")
    }

    private fun parseImage(): InlineNode {
        // ![alt](url)
        val savedLexerState = lexer.saveState()
        val savedToken = currentToken

        if (currentToken.type != TokenType.L_BRACKET || currentToken.end in noLabelClose) {
            return TextNode("!")
        }
        advance() // consume [

        val altSb = StringBuilder()
        while (currentToken.type != TokenType.R_BRACKET && currentToken.type != TokenType.EOF && currentToken.type != TokenType.NEWLINE) {
            altSb.append(currentToken.text(source))
            advance()
        }
        val labelEnd = currentToken.start
        if (currentToken.type != TokenType.R_BRACKET) {
            noLabelClose = savedToken.end..labelEnd
            lexer.restoreState(savedLexerState)
            currentToken = savedToken
            return TextNode("!")
        }
        advance() // consume ]

        if (currentToken.type != TokenType.L_PAREN) {
            noLabelClose = savedToken.end..labelEnd
            lexer.restoreState(savedLexerState)
            currentToken = savedToken
            return TextNode("!")
        }
        val url = consumeLinkDestination()
        if (url == null) {
            noLabelClose = savedToken.end..labelEnd
            lexer.restoreState(savedLexerState)
            currentToken = savedToken
            return TextNode("!")
        }

        return ImageNode(alt = altSb.toString(), url = url)
    }

    private fun parseAutoLink(): InlineNode {
        // <url>
        if (currentToken.start in noAngleClose) return TextNode("<")
        val savedLexerState = lexer.saveState()
        val savedToken = currentToken

        val urlSb = StringBuilder()
        while (currentToken.type != TokenType.R_ANGLE && currentToken.type != TokenType.EOF && currentToken.type != TokenType.NEWLINE) {
            urlSb.append(currentToken.text(source))
            advance()
        }
        if (currentToken.type != TokenType.R_ANGLE) {
            noAngleClose = savedToken.start until currentToken.start
            lexer.restoreState(savedLexerState)
            currentToken = savedToken
            return TextNode("<")
        }
        advance() // consume >

        val url = urlSb.toString()
        return UrlLinkNode(url = url, text = listOf(TextNode(url)), isAutoLink = true)
    }

    private fun parseSuperscript(): InlineNode {
        // ^{text} — currentToken is L_BRACE
        advance() // consume {
        val children = mutableListOf<InlineNode>()
        while (currentToken.type != TokenType.R_BRACE && currentToken.type != TokenType.EOF) {
            children.add(parseExpression(0))
        }
        if (currentToken.type == TokenType.R_BRACE) advance()
        return SuperscriptNode(children)
    }

    private fun parseLink(token: Token): InlineNode {
        // Handle [[WikiLink]] or [label](url)
        if (currentToken.type == TokenType.L_BRACKET) {
            // [[ detected — wiki-link path
            val savedLexerState = lexer.saveState()
            val savedToken = currentToken
            advance() // consume second [
            val sb = StringBuilder()
            while (currentToken.type != TokenType.R_BRACKET && currentToken.type != TokenType.EOF && currentToken.type != TokenType.NEWLINE) {
                sb.append(currentToken.text(source))
                advance()
            }
            if (currentToken.type == TokenType.R_BRACKET) advance() // first ]
            if (currentToken.type == TokenType.R_BRACKET) {
                advance() // second ]
                // Split on | for alias: [[page|alias]]
                val raw = sb.toString()
                val pipeIdx = raw.indexOf('|')
                return if (pipeIdx >= 0) {
                    WikiLinkNode(target = raw.substring(0, pipeIdx), alias = raw.substring(pipeIdx + 1))
                } else {
                    WikiLinkNode(target = raw, alias = null)
                }
            }
            // No closing ]] — backtrack, treat [[ as plain text
            lexer.restoreState(savedLexerState)
            currentToken = savedToken
            return TextNode("[")
        }

        // Check for [#A] priority shorthand
        if (currentToken.type == TokenType.HASH) {
            val savedState2 = lexer.saveState()
            val savedTok2 = currentToken
            advance() // consume #
            if (currentToken.type == TokenType.TEXT) {
                val ptext = currentToken.text(source).toString()
                if (ptext.length == 1 && ptext[0] in 'A'..'C') {
                    advance() // consume priority letter
                    if (currentToken.type == TokenType.R_BRACKET) {
                        advance() // consume ]
                        return PriorityNode(ptext)
                    }
                }
            }
            // Backtrack
            lexer.restoreState(savedState2)
            currentToken = savedTok2
        }

        // Plain [ — try to parse [label](url)
        // Cheap non-recursive lookahead first: bail out before paying for a full recursive
        // label parse when there's no `](...)` ahead at all. Without this guard, text with
        // many unmatched `[` (e.g. typing "[[MOP (" mid-link) is exponential — every `[`
        // encountered while scanning for the label's `]` triggers a fresh recursive
        // parseLink call that itself rescans the remaining text.
        if (token.start in failedLinkStarts || !hasMatchingLabelClose()) {
            return TextNode("[")
        }
        val labelSaved = lexer.saveState()
        val labelToken = currentToken
        val labelSb = StringBuilder()
        val labelNodes = mutableListOf<InlineNode>()
        while (currentToken.type != TokenType.R_BRACKET && currentToken.type != TokenType.EOF && currentToken.type != TokenType.NEWLINE) {
            labelSb.append(currentToken.text(source))
            val t = currentToken
            advance()
            labelNodes.add(parsePrefix(t))
        }
        if (currentToken.type == TokenType.R_BRACKET) {
            advance() // consume ]
            if (currentToken.type == TokenType.L_PAREN) {
                val url = consumeLinkDestination()
                if (url != null) return UrlLinkNode(url = url, text = labelNodes)
            }
        }
        // No match — backtrack
        failedLinkStarts.add(token.start)
        lexer.restoreState(labelSaved)
        currentToken = labelToken
        return TextNode("[")
    }

    /**
     * Scans forward from [currentToken] for `] ( ... )` without recursive parsing, then
     * restores lexer/token state. Linear in the remaining line per call with no fan-out,
     * unlike the real label parse it guards.
     */
    private fun hasMatchingLabelClose(): Boolean {
        if (currentToken.start in noLabelClose) return false
        val saved = lexer.saveState()
        val savedToken = currentToken

        while (currentToken.type != TokenType.R_BRACKET && currentToken.type != TokenType.EOF && currentToken.type != TokenType.NEWLINE) {
            advance()
        }
        var found = false
        val end = currentToken.start
        if (currentToken.type == TokenType.R_BRACKET) {
            advance()
            found = currentToken.type == TokenType.L_PAREN && linkDestinationEnd(source, currentToken.end) { steps += it } >= 0
        }

        if (!found) noLabelClose = savedToken.start..end
        lexer.restoreState(saved)
        currentToken = savedToken
        return found
    }

    /**
     * With [currentToken] on the `(` opening a link destination, consumes through its closing
     * paren and returns the destination, or null (consuming nothing) if it is never closed.
     */
    private fun consumeLinkDestination(): String? {
        val start = currentToken.end
        val end = linkDestinationEnd(source, start) { steps += it }
        if (end < 0) return null
        lexer.restoreState(Lexer.State(end + 1, false))
        advance()
        return source.substring(start, end)
    }

    private fun parseBlockRef(_token: Token): InlineNode {
        // Token is BLOCK_REF_OPEN ((
        val sb = StringBuilder()
        while (currentToken.type != TokenType.BLOCK_REF_CLOSE && currentToken.type != TokenType.EOF) {
            sb.append(currentToken.text(source))
            advance()
        }
        // Consume BLOCK_REF_CLOSE ))
        if (currentToken.type == TokenType.BLOCK_REF_CLOSE) advance()

        return BlockRefNode(sb.toString())
    }

    private fun parseEmphasis(token: Token, type: TokenType): InlineNode {
        val len = token.end - token.start

        val isBold = (type == TokenType.STAR || type == TokenType.UNDERSCORE) && len >= 2
        val isStrike = (type == TokenType.TILDE) && len >= 2

        // Single ~ — check for ~{text} subscript, otherwise plain text
        if (type == TokenType.TILDE && len == 1) {
            if (currentToken.type == TokenType.L_BRACE) {
                advance() // consume {
                val children = mutableListOf<InlineNode>()
                while (currentToken.type != TokenType.R_BRACE && currentToken.type != TokenType.EOF) {
                    children.add(parseExpression(0))
                }
                if (currentToken.type == TokenType.R_BRACE) advance()
                return SubscriptNode(children)
            }
            return TextNode(token.text(source).toString())
        }

        // Left-flanking rule for underscore: _ preceded by word char is NOT emphasis
        if (type == TokenType.UNDERSCORE) {
            val charBefore = if (token.start > 0) source[token.start - 1] else ' '
            if (charBefore.isLetterOrDigit()) {
                return TextNode(token.text(source).toString())
            }
        }

        if (token.start in failedSpanStarts) return TextNode(token.text(source).toString())

        // Save lexer state so we can backtrack if no closing delimiter is found.
        val savedLexerState = lexer.saveState()
        val savedToken = currentToken

        val children = mutableListOf<InlineNode>()

        // Loop until we find a matching closing token
        while (currentToken.type != TokenType.EOF && currentToken.type != TokenType.NEWLINE) {
            if (currentToken.type == type) {
                val closeLen = currentToken.end - currentToken.start
                if (closeLen == len) {
                    // Match found
                    advance() // consume closing

                    return when {
                        len == 3 && type == TokenType.STAR -> ItalicNode(listOf(BoldNode(children)))
                        isBold -> BoldNode(children)
                        isStrike -> StrikeNode(children)
                        else -> ItalicNode(children)
                    }
                }
            }

            children.add(parseExpression(0))
        }

        // No closing token found — restore state and treat the opening marker as plain text.
        // This prevents silently dropping the content that was consumed while searching.
        failedSpanStarts.add(token.start)
        lexer.restoreState(savedLexerState)
        currentToken = savedToken
        return TextNode(token.text(source).toString())
    }

    private fun parseCode(token: Token): InlineNode {
        // `code` — backtrack if no closing backtick found
        val savedLexerState = lexer.saveState()
        val savedToken = currentToken
        val sb = StringBuilder()
        while (currentToken.type != TokenType.BACKTICK && currentToken.type != TokenType.EOF && currentToken.type != TokenType.NEWLINE) {
            sb.append(currentToken.text(source))
            advance()
        }
        if (currentToken.type == TokenType.BACKTICK) {
            advance() // consume closing backtick
            return CodeNode(sb.toString())
        }
        // No closing backtick — backtrack and return plain text
        lexer.restoreState(savedLexerState)
        currentToken = savedToken
        return TextNode(token.text(source).toString())
    }

    private fun parseTag(_token: Token): InlineNode {
        // #[[multi word tag]] bracket form
        if (currentToken.type == TokenType.L_BRACKET) {
            val savedLexerState = lexer.saveState()
            val savedToken = currentToken
            advance() // consume first [
            if (currentToken.type != TokenType.L_BRACKET) {
                // Not [[, restore and fall through
                lexer.restoreState(savedLexerState)
                currentToken = savedToken
            } else {
                advance() // consume second [
                val sb = StringBuilder()
                while (currentToken.type != TokenType.EOF && currentToken.type != TokenType.NEWLINE) {
                    if (currentToken.type == TokenType.R_BRACKET) {
                        val firstCloseToken = currentToken
                        advance()
                        if (currentToken.type == TokenType.R_BRACKET) {
                            advance() // consume second ]
                            return TagNode(sb.toString())
                        }
                        // Only one ], not a closing ]], keep accumulating
                        sb.append(firstCloseToken.text(source))
                        // currentToken is already the token after the single ]
                        continue
                    }
                    sb.append(currentToken.text(source))
                    advance()
                }
                // EOF/NEWLINE before closing ]] — restore and return TextNode("#")
                lexer.restoreState(savedLexerState)
                currentToken = savedToken
                return TextNode("#")
            }
        }

        // #tag - only valid if immediately followed by text
        if (currentToken.type == TokenType.TEXT) {
            val rawTag = currentToken.text(source).toString()
            val terminators = setOf(',', '.', '!', '?', '"', ';')
            val endIdx = rawTag.indexOfFirst { it in terminators }
            if (endIdx > 0) {
                // Truncate at terminator: restore lexer to position after valid tag part
                val textToken = currentToken
                val splitCursor = textToken.start + endIdx
                lexer.restoreState(Lexer.State(splitCursor, false))
                currentToken = lexer.nextToken()
                return TagNode(rawTag.substring(0, endIdx))
            }
            advance()
            return TagNode(rawTag)
        }
        // Fallback: just a hash
        return TextNode("#")
    }

    private fun advance() {
        steps++
        currentToken = lexer.nextToken()
    }

    private companion object {
        const val STEPS_PER_CHAR = 50L
        const val MIN_STEPS = 10_000L
        const val MAX_DEPTH = 100
    }
}

/**
 * Index of the `)` closing a link destination that starts at [from], or -1 if there is none.
 * A wrapped page alias, `([label]([[Page]]))`, is not a link, so `[[Page]]` stays a page reference.
 */
private fun linkDestinationEnd(source: CharSequence, from: Int, onScanned: (Int) -> Unit): Int {
    val end = matchingParen(source, from, onScanned)
    val isWrappedPageAlias = source.startsWith("[[", from) && source.getOrNull(end + 1) == ')'
    return if (isWrappedPageAlias) -1 else end
}

/**
 * Scans characters because the lexer merges `))` into one token. Balanced parens and quoted
 * titles belong to the destination. If parens never balance, or a nested pair is followed by
 * `](` or by a space with no title, the first `)` closes it so later text is not swallowed.
 */
private fun matchingParen(source: CharSequence, from: Int, onScanned: (Int) -> Unit): Int {
    var depth = 0
    var firstClose = -1
    var i = from
    while (i < source.length && source[i] != '\n') {
        val c = source[i]
        val next = source.getOrNull(i + 1)
        if (c == '(') {
            depth++
        } else if (c == ')') {
            if (depth == 0) {
                onScanned(i - from)
                return i
            }
            depth--
            if (firstClose < 0) firstClose = i
        } else if (c == '"' && source[i - 1] == ' ') {
            i = closingQuote(source, i)
        } else if (firstClose >= 0 && endsDestination(c, next)) {
            break
        }
        i++
    }
    onScanned(i - from)
    return firstClose
}

/** A space with no title after it, or the start of another link's destination. */
private fun endsDestination(c: Char, next: Char?): Boolean =
    (c == ' ' && next != '"') || (c == ']' && next == '(')

/** Index of the quote closing the one at [open] on the same line, or [open] if unclosed. */
private fun closingQuote(source: CharSequence, open: Int): Int {
    var i = open + 1
    while (i < source.length && source[i] != '\n') {
        if (source[i] == '"') return i
        i++
    }
    return open
}

private fun parseTextOrTaskMarker(source: CharSequence, token: Token): InlineNode {
    val text = token.text(source).toString()
    val taskMarkers = setOf("TODO", "DONE", "NOW", "LATER", "WAITING", "CANCELLED", "DOING", "WAIT", "STARTED")
    if (text in taskMarkers) {
        return TaskMarkerNode(text)
    }
    return TextNode(text)
}
