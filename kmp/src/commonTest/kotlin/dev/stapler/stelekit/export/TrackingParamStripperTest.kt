package dev.stapler.stelekit.export

import arrow.core.getOrElse
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.platform.STRIP_LINK_TRACKING_KEY
import dev.stapler.stelekit.platform.Settings
import dev.stapler.stelekit.platform.stripsLinkTracking
import dev.stapler.stelekit.repository.InMemoryBlockRepository
import io.kotest.property.Arb
import io.kotest.property.arbitrary.Codepoint
import io.kotest.property.arbitrary.alphanumeric
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.string
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock

class TrackingParamStripperTest {

    private val all17 = listOf(
        "utm_source", "utm_campaign", "utm_medium", "utm_term", "utm_content", "utm_id",
        "fbclid", "gclid", "msclkid", "dclid", "twclid", "mc_eid", "mc_cid", "igshid",
        "yclid", "wbraid", "gbraid",
    )

    @Test
    fun strip_removesEachKnownTrackingParam() {
        assertEquals(17, all17.size)
        all17.forEach { p ->
            assertEquals("https://a.com/x", TrackingParamStripper.strip("https://a.com/x?$p=1"), p)
            assertEquals("https://a.com/x?id=7", TrackingParamStripper.strip("https://a.com/x?id=7&$p=1"), p)
        }
    }

    @Test
    fun strip_keepsNonTrackingParamsVerbatim() {
        val url = "https://a.com/x?page=1&ref=footer&q=a%20b"
        assertEquals(url, TrackingParamStripper.strip(url))
    }

    @Test
    fun strip_mixedParams_keepsOrderAndFragment() {
        assertEquals(
            "https://a.com/x?a=1&b=2#frag",
            TrackingParamStripper.strip("https://a.com/x?a=1&utm_source=n&b=2&fbclid=z#frag"),
        )
        assertEquals("https://a.com/x#frag", TrackingParamStripper.strip("https://a.com/x?gclid=1#frag"))
    }

    @Test
    fun strip_noQuery_orFragmentOnlyQuestionMark_unchanged() {
        assertEquals("https://a.com/x", TrackingParamStripper.strip("https://a.com/x"))
        assertEquals("https://a.com/#/route?utm_source=a", TrackingParamStripper.strip("https://a.com/#/route?utm_source=a"))
        assertEquals("assets://img.png", TrackingParamStripper.strip("assets://img.png"))
    }

    @Test
    fun strip_malformedInput_passesThroughWithoutThrowing() {
        listOf("not-a-url?", "?", "??&&", "", "://?=&", "%zz?utm_source").forEach { bad ->
            TrackingParamStripper.strip(bad) // must not throw
        }
        assertEquals("not-a-url?", TrackingParamStripper.strip("not-a-url?"))
        assertEquals("?", TrackingParamStripper.strip("?"))
    }

    @Test
    fun strip_isIdempotentAndPreservesNonTrackingPairs() = runTest {
        val keys = Arb.element(all17 + listOf("page", "ref", "q", "id", "UTM_SOURCE"))
        checkAll(Arb.list(keys, 0..6), Arb.string(0..4, Codepoint.alphanumeric())) { ks, v ->
            val url = "https://a.com/p?" + ks.joinToString("&") { "$it=$v" }
            val once = TrackingParamStripper.strip(url)
            assertEquals(once, TrackingParamStripper.strip(once))
            val tracking = all17.toSet()
            ks.filter { it.lowercase() !in tracking }.forEach { k ->
                assertTrue(once.contains("$k=$v"), "lost $k=$v in $once")
            }
            ks.filter { it.lowercase() in tracking }.forEach { k ->
                assertFalse(once.contains("$k="), "kept $k in $once")
            }
        }
    }

    @Test
    fun stripInContent_coversUrlLinkMdLinkAndImageNodes() {
        val content = "<https://a.com/1?utm_source=x&k=v> [t](https://b.com/2?fbclid=1) " +
            "![alt](https://c.com/3.png?gclid=9) and plain https://d.com/4?utm_id=4"
        val out = TrackingParamStripper.stripInContent(content)
        assertTrue(out.contains("https://a.com/1?k=v"), out)
        assertTrue(out.contains("](https://b.com/2)"), out)
        assertTrue(out.contains("](https://c.com/3.png)"), out)
        assertTrue(out.endsWith("and plain https://d.com/4"), out)
        assertFalse(out.contains("utm_") || out.contains("fbclid") || out.contains("gclid"), out)
    }

    @Test
    fun stripInContent_prefixUrls_andCodeSpans_areNotCorrupted() {
        val a = "https://x.com/?utm_source=a"
        val b = "https://x.com/?utm_source=a&id=1"
        val out = TrackingParamStripper.stripInContent("<$a> <$b> `curl $a`")
        assertEquals("<https://x.com/> <https://x.com/?id=1> `curl $a`", out)
    }

    @Test
    fun stripInContent_leavesTextWithoutLinksAlone() {
        val text = "what? utm_source=nothing here"
        assertEquals(text, TrackingParamStripper.stripInContent(text))
    }

    // ── What must survive ──────────────────────────────────────────────────────

    @Test
    fun strip_anyUtmParam_isTracking() {
        assertEquals("https://a.com/x", TrackingParamStripper.strip("https://a.com/x?utm_source_platform=1&UTM_Anything=2"))
        assertEquals("https://a.com/x?utm=1", TrackingParamStripper.strip("https://a.com/x?utm=1"))
    }

    @Test
    fun strip_siteParams_areTrackingOnThatSiteOnly() {
        fun check(url: String, expected: String) = assertEquals(expected, TrackingParamStripper.strip(url))
        check("https://youtu.be/dQw4?si=AbC&t=42", "https://youtu.be/dQw4?t=42")
        check("https://www.youtube.com/watch?v=dQw4&si=AbC&list=PL1&index=2", "https://www.youtube.com/watch?v=dQw4&list=PL1&index=2")
        check("https://open.spotify.com/track/1?si=9", "https://open.spotify.com/track/1")
        check("https://www.instagram.com/p/1/?igsh=9", "https://www.instagram.com/p/1/")
        check("https://x.com/a/status/1?s=46&t=AbC", "https://x.com/a/status/1")
        check("https://www.amazon.com/dp/B01?ref_=cm_sw&pd_rd_w=1&th=1&tag=mine-20", "https://www.amazon.com/dp/B01?th=1&tag=mine-20")
        listOf(
            "https://a.com/search?si=1&s=shoes&t=42&ref=menu&feature=map",
            "https://netflix.com/title?s=1&t=2", // ends in "x.com" but is not x.com
            "https://a.com/x.com?s=1",
            "https://x.com@a.com/?s=1",
        ).forEach { check(it, it) }
    }

    @Test
    fun strip_signedUrls_areLeftWhole() {
        listOf(
            "https://b.s3.amazonaws.com/f.pdf?utm_source=mail&X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Signature=ab",
            "https://storage.googleapis.com/b/f?X-Goog-Signature=ab&utm_source=mail",
            "https://d1.cloudfront.net/f?utm_source=mail&Expires=1&Signature=ab&Key-Pair-Id=K",
        ).forEach { assertEquals(it, TrackingParamStripper.strip(it)) }
    }

    @Test
    fun strip_urlHoldingAnotherUrl_keepsTheInnerOne() {
        val archived = "https://web.archive.org/web/2020/https://a.com/x?utm_source=n"
        assertEquals(archived, TrackingParamStripper.strip(archived))
        val wrapped = "https://www.google.com/url?q=https%3A%2F%2Fa.com%2F%3Futm_source%3Dn&sa=D"
        assertEquals(wrapped, TrackingParamStripper.strip(wrapped))
    }

    @Test
    fun strip_repeatedEncodedAndValuelessParams_keptVerbatimOrRemovedWhole() {
        assertEquals("https://a.com/?tag=a&tag=b", TrackingParamStripper.strip("https://a.com/?tag=a&utm_source=1&tag=b&utm_source=2"))
        assertEquals("https://a.com/?q=a%26utm_source%3Db&flag", TrackingParamStripper.strip("https://a.com/?q=a%26utm_source%3Db&flag&fbclid"))
    }

    // ── Text around the links ──────────────────────────────────────────────────

    @Test
    fun stripInContent_bareLinks_keepSurroundingTextAndPunctuation() {
        assertEquals(
            "See https://a.com/1, (https://b.com/2?id=7) and https://c.com/3#part.",
            TrackingParamStripper.stripInContent(
                "See https://a.com/1?utm_source=x, (https://b.com/2?id=7&fbclid=1) and https://c.com/3?gclid=2#part.",
            ),
        )
        assertEquals("source:: https://a.com/", TrackingParamStripper.stripInContent("source:: https://a.com/?utm_source=x"))
    }

    /** The tracking parameter is last, so anything mistaken for part of its value would disappear with it. */
    @Test
    fun stripInContent_textGluedToALink_survives() {
        val contexts = listOf(
            "(U)", "(U)s", "[t](U)", "[t](U)s", "[t](U)[t](U)", "[U](U)", "![a](U) b", "[[U]]", "<U>", "\"U\"", "U.", "U,U", "U;U",
            "**U**", "**U**s", "==U==", "~~U~~s", "^^U^^", "*U*", "{{video U}}", "{{video U}}s", "U\u3002\u6B21", "U`x`",
            "|U|b|", "| a |U|\n|--|--|\n|U|c|", "a|U|c\n-|-|-\nU|b|U",
        )
        val links = mapOf(
            "https://a.com/x?utm_source=n" to "https://a.com/x",
            "https://a.com/x_(y)?id=7&utm_source=n" to "https://a.com/x_(y)?id=7",
            "https://www.instagram.com/p/1/?igsh=MzRlODBi" to "https://www.instagram.com/p/1/",
        )
        for (context in contexts) for ((link, clean) in links) {
            assertEquals(context.replace("U", clean), TrackingParamStripper.stripInContent(context.replace("U", link)), context)
        }
    }

    @Test
    fun stripInContent_oddCharactersInAValue_goWithIt() {
        listOf("igsh=MzRlODBi==", "utm_campaign=a|b", "utm_content=a(b)", "utm_term={kw}", "utm_id=[1]").forEach {
            assertEquals("https://instagram.com/p/1 x", TrackingParamStripper.stripInContent("https://instagram.com/p/1?$it x"), it)
            assertEquals("https://instagram.com/p/1?id=7 x", TrackingParamStripper.stripInContent("https://instagram.com/p/1?$it&id=7 x"), it)
        }
    }

    @Test
    fun stripInContent_code_isLeftVerbatim() {
        val url = "https://a.com/?utm_source=x"
        listOf("`$url`", "```\ncurl $url\n```", "```sh\n$url", "`a` then `curl $url`").forEach {
            assertEquals(it, TrackingParamStripper.stripInContent(it))
        }
        // A fence's own backticks must not pair up with inline code after it.
        assertEquals("```\nx\n``` https://a.com/ `y`", TrackingParamStripper.stripInContent("```\nx\n``` $url `y`"))
        assertEquals("it`s https://a.com/", TrackingParamStripper.stripInContent("it`s $url"))
    }

    // ── Pasting into text that is already there ────────────────────────────────

    private fun paste(before: String, pasted: String, after: String = "") =
        TrackingParamStripper.stripInsertedLinks(before + after, before + pasted + after)

    @Test
    fun stripInsertedLinks_cleansWhatWasPasted_atAnyPosition() {
        val url = "https://a.com/x?utm_source=n&id=7"
        assertEquals("https://a.com/x?id=7", paste("", url))
        assertEquals("see https://a.com/x?id=7 now", paste("see ", url, " now"))
        assertEquals("[title](https://a.com/x?id=7)", paste("[title](", url, ")"))
        assertEquals("one https://a.com/x?id=7\ntwo https://b.com/", paste("", "one $url\ntwo https://b.com/?fbclid=1"))
    }

    @Test
    fun stripInsertedLinks_leavesLinksThatWereAlreadyThere() {
        val old = "https://old.com/?utm_source=keep"
        assertEquals("$old https://a.com/", paste("$old ", "https://a.com/?utm_source=n"))
        assertEquals("https://a.com/ $old", paste("", "https://a.com/?utm_source=n", " $old"))
        assertEquals("$old and words?", paste(old, " and words?"))
    }

    @Test
    fun stripInsertedLinks_replacingASelection_cleansTheNewLink() {
        // Both links start with "https://", so the difference starts inside the new one.
        assertEquals(
            "https://new.com/",
            TrackingParamStripper.stripInsertedLinks("https://old.com/?a=1", "https://new.com/?utm_source=n"),
        )
    }

    @Test
    fun stripInsertedLinks_leavesPastesIntoCode() {
        val url = "https://a.com/?utm_source=n"
        assertEquals("`$url`", paste("`", url, "`"))
        assertEquals("`$url", paste("`", url))
        assertEquals("```\n$url", paste("```\n", url))
        assertEquals("a\n```\n$url\n```", paste("a\n```\n", url, "\n```"))
    }

    @Test
    fun stripInsertedLinks_typingALinkByHand_changesNothing() {
        val url = "https://a.com/?utm_source=n&fbclid=1 "
        url.indices.forEach { i ->
            assertEquals(url.take(i + 1), TrackingParamStripper.stripInsertedLinks(url.take(i), url.take(i + 1)))
        }
    }

    @Test
    fun stripInsertedLinks_neverTouchesTextOutsideTheInsertion() = runTest {
        val text = Arb.list(Arb.element("a", " ", "\n", "?", "`", "(", ")", "é", "https://o.com/?utm_source=k ", "&"), 0..8)
        val pasted = Arb.list(Arb.element("x", " ", "https://n.com/?utm_source=1&k=v", "https://n.com/?fbclid=2", "`"), 0..4)
        checkAll(text, pasted, text) { b, p, a ->
            val before = b.joinToString("")
            val after = a.joinToString("")
            val out = paste(before, p.joinToString(""), after)
            assertTrue(out.startsWith(before) && out.endsWith(after), "$before|$p|$after -> $out")
        }
    }

    // ── Persistence (AC 2, 3) ──────────────────────────────────────────────────

    private class MapSettings : Settings {
        private val map = mutableMapOf<String, Any>()
        override fun getBoolean(key: String, defaultValue: Boolean) = map[key] as? Boolean ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun getString(key: String, defaultValue: String) = map[key] as? String ?: defaultValue
        override fun putString(key: String, value: String) { map[key] = value }
        override fun containsKey(key: String) = map.containsKey(key)
    }

    @Test
    fun setting_isOnUntilTurnedOff() {
        val settings = MapSettings()
        assertTrue(settings.stripsLinkTracking())
        settings.putBoolean(STRIP_LINK_TRACKING_KEY, false)
        assertFalse(settings.stripsLinkTracking())
    }

    @Test
    fun stripInContent_followsTheSetting_andAsksOnlyWhenThereIsSomethingToRemove() {
        val dirty = "see https://a.com/?id=7&utm_source=n"
        assertEquals("see https://a.com/?id=7", TrackingParamStripper.stripInContent(dirty) { true })
        assertEquals(dirty, TrackingParamStripper.stripInContent(dirty) { false })
        assertEquals("plain", TrackingParamStripper.stripInContent("plain") { error("must not be asked") })
    }

    // ── All four export formats (AC 6) ─────────────────────────────────────────

    private val now = Clock.System.now()
    private val page = Page(uuid = PageUuid("p"), name = "P", createdAt = now, updatedAt = now)
    private val blocks = listOf(
        Block(
            uuid = BlockUuid("b1"), pageUuid = PageUuid("p"), parentUuid = null,
            content = "see [x](https://a.com/?utm_source=n&keep=1) <https://b.com/?fbclid=2>",
            level = 0, position = "a0", createdAt = now, updatedAt = now,
        )
    )
    private val blockRepository = InMemoryBlockRepository()
    private val service = ExportService(
        listOf(MarkdownExporter(), PlainTextExporter(), HtmlExporter(), JsonExporter()),
        object : ClipboardProvider {
            override fun writeText(text: String) {}
            override fun writeHtml(html: String, plainFallback: String) {}
        },
        blockRepository,
    )

    @Test
    fun exportService_stripOn_removesTrackingInAllFormats_stripOff_leavesThem() = runTest {
        listOf("markdown", "plain-text", "html", "json").forEach { fmt ->
            val on = service.exportToString(page, blocks, fmt, stripTrackingParams = true).getOrElse { error(it.message) }
            val off = service.exportToString(page, blocks, fmt).getOrElse { error(it.message) }
            assertFalse(on.contains("utm_source") || on.contains("fbclid"), "$fmt on: $on")
            assertTrue(off.contains("utm_source") || fmt == "plain-text", "$fmt off: $off")
        }
        val md = service.exportToString(page, blocks, "markdown", true).getOrElse { error(it.message) }
        assertTrue(md.contains("https://a.com/?keep=1"), md)
    }

    @Test
    fun exportService_coversPropertiesAndReferencedBlocks() = runTest {
        val dirty = "https://a.com/?utm_source=n&keep=1"
        val refUuid = "00000000-0000-0000-0000-00000000000a"
        blockRepository.saveBlock(blocks.single().copy(uuid = BlockUuid(refUuid), content = "quoted <$dirty>"))
        val propertyPage = page.copy(properties = mapOf("source" to dirty))
        val referring = listOf(blocks.single().copy(content = "see (($refUuid))", properties = mapOf("via" to dirty)))
        for (fmt in listOf("markdown", "plain-text", "html", "json")) {
            val on = service.exportToString(propertyPage, referring, fmt, stripTrackingParams = true).getOrElse { error(it.message) }
            val off = service.exportToString(propertyPage, referring, fmt).getOrElse { error(it.message) }
            assertFalse(on.contains("utm_source"), "$fmt on: $on")
            assertTrue(off.contains("utm_source"), "$fmt off: $off")
        }
    }
}
