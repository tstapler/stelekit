package dev.stapler.stelekit.export

import dev.stapler.stelekit.domain.LinkProtectedSpans
import dev.stapler.stelekit.model.Block

/**
 * Removes well-known ad-tracking query parameters from URLs. Pure string logic, no platform APIs.
 *
 * One list serves both directions: links pasted or shared into a note ([stripInsertedLinks],
 * [stripInContent]) and, when the user turns it on, block content on its way to a [PageExporter].
 */
object TrackingParamStripper {
    /** Parameters that only ever carry tracking, whatever the site. Compared in lowercase. */
    val TRACKING_PARAMS: Set<String> = setOf(
        // Google
        "gclid", "dclid", "wbraid", "gbraid", "gclsrc", "gad_source", "gad_campaignid", "srsltid", "_gl", "_ga",
        // Other ad networks
        "fbclid", "msclkid", "twclid", "ttclid", "yclid", "igshid", "li_fat_id", "epik", "sccid", "s_kwcid", "ef_id",
        // Mail and marketing tools
        "mc_eid", "mc_cid", "_hsenc", "_hsmi", "__hssc", "__hstc", "__hsfp", "hsctatracking", "_ke", "_kx", "vero_conv",
        "_branch_match_id", "wt_mc",
    )

    private val TRACKING_PREFIXES = listOf("utm_", "hsa_", "mtm_", "matomo_", "piwik_")

    /**
     * Parameters that track on one site but mean something elsewhere: `t` is a share token on X and the
     * start time on YouTube, `si` is a share token on YouTube and Spotify only.
     */
    private class SiteRule(
        val hosts: List<String>,
        val params: Set<String>,
        val prefixes: List<String> = emptyList(),
        /** Pages on the site that are left alone. */
        val exceptPath: String? = null,
    )

    private val SITE_RULES = listOf(
        SiteRule(listOf("youtube.com", "youtu.be"), setOf("si", "is", "pp", "feature")),
        SiteRule(listOf("spotify.com"), setOf("si")),
        SiteRule(listOf("instagram.com"), setOf("igsh", "ig_rid")),
        SiteRule(listOf("x.com", "twitter.com"), setOf("s", "t", "ref_src", "ref_url"), exceptPath = "/i/redirect"),
        SiteRule(listOf("tiktok.com"), setOf("_t", "_r")),
        SiteRule(listOf("reddit.com"), setOf("share_id")),
        SiteRule(listOf("facebook.com"), setOf("mibextid", "__tn__", "__cft__[0]", "__cft__%5b0%5d")),
        SiteRule(listOf("linkedin.com"), setOf("rcm", "trk", "trackingid", "lipi")),
        SiteRule(listOf("wikipedia.org", "wikimedia.org"), setOf("wprov")),
        SiteRule(
            listOf(
                "amazon.com", "amazon.ca", "amazon.co.uk", "amazon.de", "amazon.fr", "amazon.it", "amazon.es",
                "amazon.com.au", "amazon.co.jp", "amazon.in", "amazon.com.mx",
            ),
            setOf("ref", "ref_", "social_share", "dib", "dib_tag", "crid", "sprefix"),
            prefixes = listOf("pd_rd_", "pf_rd_"),
        ),
    )

    /** With one of these the server checks a signature made over the query, so removing anything breaks the link. */
    private val SIGNATURE_PARAMS = setOf("x-amz-signature", "x-goog-signature", "x-oss-signature", "signature", "sig", "hmac")

    /** Strips tracking parameters from [url]; everything else is kept verbatim. Never throws. */
    fun strip(url: String): String {
        val qIdx = url.indexOf('?')
        if (qIdx == -1) return url
        val hashIdx = url.indexOf('#')
        // A '#' before the '?' means the '?' belongs to the fragment, not a query string.
        if (hashIdx != -1 && hashIdx < qIdx) return url
        val base = url.substring(0, qIdx)
        // The path holds another whole URL (web.archive.org/web/2020/https://...): the query is part of its name.
        if (base.indexOf("://") != base.lastIndexOf("://")) return url
        val fragment = if (hashIdx == -1) "" else url.substring(hashIdx)
        val query = url.substring(qIdx + 1, if (hashIdx == -1) url.length else hashIdx)
        val pairs = query.split('&')
        val names = pairs.map { it.substringBefore('=').lowercase() }
        if (names.any { it in SIGNATURE_PARAMS }) return url
        val site = siteRuleFor(base)
        val retained = pairs.filterIndexed { i, _ -> !isTracking(names[i], site) }
        if (retained.size == pairs.size) return url
        val kept = retained.filter { it.isNotEmpty() }
        return if (kept.isEmpty()) "$base$fragment" else "$base?${kept.joinToString("&")}$fragment"
    }

    private fun isTracking(name: String, site: SiteRule?): Boolean =
        name in TRACKING_PARAMS || TRACKING_PREFIXES.any { name.startsWith(it) } ||
            (site != null && (name in site.params || site.prefixes.any { name.startsWith(it) }))

    private fun siteRuleFor(base: String): SiteRule? {
        val afterScheme = base.substringAfter("://")
        val host = afterScheme.substringBefore('/').substringAfterLast('@').substringBefore(':').lowercase()
        val rule = SITE_RULES.firstOrNull { r -> r.hosts.any { host == it || host.endsWith(".$it") } } ?: return null
        val path = afterScheme.substring(afterScheme.indexOf('/').let { if (it < 0) afterScheme.length else it })
        return rule.takeUnless { it.exceptPath != null && path.startsWith(it.exceptPath) }
    }

    /** Strips tracking parameters from every link in [content]: bare, `<autolink>`, Markdown link or image. Code is left verbatim. */
    fun stripInContent(content: String): String = stripLinks(content) { true }

    /** [stripInContent] unless [enabled] says no. The preference is asked for only when there is something to remove. */
    fun stripInContent(content: String, enabled: () -> Boolean): String {
        val stripped = stripInContent(content)
        return if (stripped == content || !enabled()) content else stripped
    }

    /**
     * [after] with tracking parameters stripped from the links that the edit from [before] brought in.
     *
     * Text fields report a paste, a keyboard's clipboard chip and a drop the same way they report typing, as the new
     * text, so the insertion is found by comparing the two. Links that were already there are never touched, and neither
     * is one typed by hand: single characters are not a paste. Cheap enough to run on every keystroke.
     */
    fun stripInsertedLinks(before: String, after: String): String {
        val start = before.commonPrefixWith(after).length
        val maxSuffix = minOf(before.length, after.length) - start
        var suffix = 0
        while (suffix < maxSuffix && before[before.length - 1 - suffix] == after[after.length - 1 - suffix]) suffix++
        val end = after.length - suffix
        if (end - start < 2 || after.indexOf('?', start) !in start until end) return after
        return stripLinks(after) { url ->
            val query = after.indexOf('?', url.first)
            query >= start && url.last < end && !followsOpenBacktick(after, url.first)
        }
    }

    /** Pasting right after a backtick starts inline code that isn't closed yet. */
    private fun followsOpenBacktick(text: String, at: Int): Boolean {
        val lineStart = text.lastIndexOf('\n', at) + 1
        return text.substring(lineStart, at).count { it == '`' } % 2 == 1
    }

    private inline fun stripLinks(text: String, accept: (IntRange) -> Boolean): String {
        if (text.indexOf('?') == -1) return text
        val urls = linkSpans(text)
        if (urls.isEmpty()) return text
        val code = LinkProtectedSpans.codeSpans(text)
        val out = StringBuilder(text.length)
        var cursor = 0
        for (span in urls) {
            if (LinkProtectedSpans.overlaps(code, span.first, span.last + 1) || !accept(span)) continue
            out.append(text, cursor, span.first).append(strip(text.substring(span.first, span.last + 1)))
            cursor = span.last + 1
        }
        return if (cursor == 0) text else out.append(text, cursor, text.length).toString()
    }

    /** `**link**`, `==link==`: the closing marker is not part of the link, though a query may end in the same characters. */
    private val EMPHASIS = setOf("**", "__", "~~", "==", "^^")

    /** Never part of a link: a backtick, East Asian punctuation, and the separator in `link,link`. */
    private val BREAK = Regex("""[`\u3000-\u303F\uFF00-\uFFEF]|[,;](?=https?://)""")
    private val TABLE_RULE = Regex("""^[ \t]*(?:\|[ \t]*)?:?-+:?[ \t]*(?:\|[ \t]*:?-+:?[ \t]*)+\|?[ \t]*$""", RegexOption.MULTILINE)

    /**
     * The web links in [text]. [LinkProtectedSpans.urlSpans] runs on to the next space, which is what auto-linking
     * needs, but here whatever is glued to a link would be thrown away with its last parameter: `[url](url)`,
     * `(url)s`, `|url|next cell|`. So each span is cut at the first character that belongs to the text around it.
     */
    private fun linkSpans(text: String): List<IntRange> {
        val inTable = TABLE_RULE.containsMatchIn(text)
        val out = ArrayList<IntRange>()
        for (span in LinkProtectedSpans.urlSpans(text)) {
            var from = span.first
            while (from <= span.last) {
                val end = linkEnd(text, from, span.last + 1, inTable)
                LinkProtectedSpans.urlSpans(text.substring(from, end)).mapTo(out) { it.first + from..it.last + from }
                from = end + 1
            }
        }
        return out
    }

    private fun linkEnd(text: String, from: Int, limit: Int, inTable: Boolean): Int {
        var end = BREAK.find(text.substring(from, limit))?.let { from + it.range.first } ?: limit
        if (from >= 2) {
            val marker = text.substring(from - 2, from)
            if (marker in EMPHASIS) text.lastIndexOf(marker, end - 2).let { if (it > from) end = it }
        }
        // A bare '|' is legal in a value (utm_campaign=a|b), so it ends the link only where it can be a cell border.
        val lineBefore = text.substring(text.lastIndexOf('\n', from) + 1, from).trim()
        val cellBorder = inTable || lineBefore.startsWith('|') || lineBefore.endsWith('|')
        val open = ArrayDeque<Char>()
        for (i in from until end) {
            when (val c = text[i]) {
                '(', '[', '{' -> open.addLast(c)
                ')', ']', '}' -> if (open.removeLastOrNull() == null) return i
                '|' -> if (cellBorder) return i
            }
        }
        return end
    }

    /** Returns [blocks] with tracking parameters stripped from each block's content and property values. */
    fun stripInBlocks(blocks: List<Block>): List<Block> =
        blocks.map { it.copy(content = stripInContent(it.content), properties = stripInValues(it.properties)) }

    fun <K> stripInValues(values: Map<K, String>): Map<K, String> = values.mapValues { stripInContent(it.value) }
}
