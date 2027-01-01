// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import dev.stapler.stelekit.capture.WebClipFormatter
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The native messaging protocol and the gate around it, over real frames but without a browser. */
class BrowserHostTest {

    private val origin = "chrome-extension://${BrowserExtensionFiles.EXTENSION_ID}/"
    private val delivered = mutableListOf<String>()

    private fun frame(json: String, size: Int = json.toByteArray().size): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).putInt(size).array() + json.toByteArray()

    private fun serve(
        input: ByteArray,
        from: String = origin,
        stripsTracking: Boolean = true,
        deliver: (String) -> Boolean = { delivered += it; true },
    ): BrowserClipReply {
        val out = ByteArrayOutputStream()
        val exit = BrowserHost({ stripsTracking }, deliver).serve(from, ByteArrayInputStream(input), out)
        val reply = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.nativeOrder())
        val body = ByteArray(reply.int).also(reply::get)
        assertFalse(reply.hasRemaining(), "Chrome reads exactly one message")
        return Json.decodeFromString<BrowserClipReply>(body.decodeToString()).also { assertEquals(it.ok, exit == 0) }
    }

    private fun page(url: String = "https://e.com/?utm_source=x&a=1", kind: String = "page", text: String = "", protocol: Int = 1) =
        frame(Json.encodeToString(BrowserClipRequest(protocol, kind, url, "Café [draft]", text)))

    @Test
    fun a_page_is_delivered_as_one_clean_link() {
        assertEquals(BrowserClipReply(ok = true, status = "written"), serve(page()))
        assertEquals(listOf("[Café (draft)](https://e.com/?a=1)"), delivered)
    }

    @Test
    fun tracking_parameters_stay_when_the_setting_is_off() {
        serve(page(), stripsTracking = false)
        assertEquals(listOf("[Café (draft)](https://e.com/?utm_source=x&a=1)"), delivered)
    }

    @Test
    fun a_closed_app_is_reported_as_queued() {
        assertEquals("queued", serve(page()) { false }.status)
    }

    @Test
    fun another_extension_is_refused_before_its_message_is_read() {
        for (other in listOf("chrome-extension://${"a".repeat(32)}/", origin + "x", "chrome-extension://")) {
            assertFalse(serve(page(), from = other).ok, other)
        }
        assertEquals(emptyList(), delivered)
    }

    @Test
    fun broken_messages_get_an_answer_and_write_nothing() {
        val broken = mapOf(
            "empty" to ByteArray(0),
            "half a length" to byteArrayOf(1, 0),
            "zero length" to frame("", size = 0),
            "negative length" to frame("{}", size = -1),
            "huge length" to frame("{}", size = Int.MAX_VALUE),
            "cut short" to frame("{}", size = 500),
            "not json" to frame("hello"),
            "wrong shape" to frame("""{"url":1}"""),
        )
        for ((name, bytes) in broken) assertTrue("Reload the extension" in serve(bytes).error.orEmpty(), name)
        assertEquals(emptyList(), delivered)
    }

    @Test
    fun a_newer_extension_is_told_to_update_the_app() {
        assertTrue("Update SteleKit" in serve(page(protocol = 2)).error.orEmpty())
        assertTrue("Update SteleKit" in serve(page(kind = "screenshot")).error.orEmpty())
    }

    @Test
    fun what_cannot_be_saved_says_why() {
        assertTrue("Only web pages" in serve(page(url = "file:///etc/passwd")).error.orEmpty())
        assertTrue("disk full" in serve(page()) { throw IOException("disk full") }.error.orEmpty())
    }

    @Test
    fun the_longest_selection_fits_in_one_message() {
        val text = "é\"".repeat(WebClipFormatter.MAX_TEXT_CHARS / 2)
        assertTrue(serve(page(kind = "selection", text = text)).ok)
        assertEquals("> $text", delivered.single().substringAfter('\n'))
    }

    @Test
    fun only_a_start_by_chrome_is_taken_as_one() {
        assertEquals(origin, browserHostOrigin(arrayOf(origin)))
        assertNull(browserHostOrigin(emptyArray()))
        assertNull(browserHostOrigin(arrayOf("--capture-text", origin)))
    }
}
