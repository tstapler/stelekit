// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import dev.stapler.stelekit.capture.CaptureDelivery
import dev.stapler.stelekit.capture.RefuseReason
import dev.stapler.stelekit.capture.WaitReason
import dev.stapler.stelekit.capture.WebClipFormatter
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The native messaging protocol and the gate around it, over real frames but without a browser. */
class BrowserHostTest {

    private val origin = "chrome-extension://${BrowserExtensionFiles.EXTENSION_ID}/"
    private val delivered = mutableListOf<String>()
    private val reported = mutableListOf<String>()

    private fun frame(json: String, size: Int = json.toByteArray().size): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).putInt(size).array() + json.toByteArray()

    private fun serve(
        input: ByteArray,
        from: String = origin,
        stripsTracking: Boolean = true,
        deliver: (String) -> CaptureDelivery = { delivered += it; CaptureDelivery.Written() },
    ): BrowserClipReply {
        val out = ByteArrayOutputStream()
        val exit = BrowserHost({ stripsTracking }, reported::add, deliver).serve(from, ByteArrayInputStream(input), out)
        val reply = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.nativeOrder())
        val body = ByteArray(reply.int).also(reply::get)
        assertFalse(reply.hasRemaining(), "Chrome reads exactly one message")
        return Json.decodeFromString<BrowserClipReply>(body.decodeToString()).also { assertEquals(it.status == "failed", exit == 1) }
    }

    private fun page(url: String = "https://e.com/?utm_source=x&a=1", kind: String = "page", text: String = "", protocol: Int = 1) =
        frame(Json.encodeToString(BrowserClipRequest(protocol, kind, url, "Café [draft]", text)))

    private fun savedText(text: String): String {
        serve(page(kind = "selection", text = text))
        return delivered.last().substringAfter("\n> ")
    }

    private fun failed(reason: String, graph: String? = null) = BrowserClipReply("failed", reason, graph)

    @Test
    fun a_page_is_delivered_as_one_clean_link() {
        assertEquals(BrowserClipReply("written"), serve(page()))
        assertEquals(listOf("[Café (draft)](https://e.com/?a=1)"), delivered)
    }

    @Test
    fun tracking_parameters_stay_when_the_setting_is_off() {
        serve(page(), stripsTracking = false)
        assertEquals(listOf("[Café (draft)](https://e.com/?utm_source=x&a=1)"), delivered)
    }

    @Test
    fun cleaning_an_address_in_selected_text_takes_nothing_else_with_it() {
        val cleaned = mapOf(
            "https://a.b/?utm_source=x,https://c.d/keep" to "https://a.b/,https://c.d/keep",
            "**https://a.b/?utm_source=x** bold" to "**https://a.b/** bold",
            "See https://a.b/?utm_source=x, and more." to "See https://a.b/, and more.",
            "`curl https://a.b/?utm_source=x` runs" to "`curl https://a.b/?utm_source=x` runs",
        )
        for ((text, expected) in cleaned) assertEquals(expected, savedText(text))
    }

    @Test
    fun only_a_written_save_is_called_written() {
        assertEquals(BrowserClipReply("written", graph = "Work"), serve(page()) { CaptureDelivery.Written("Work") })
        for (reason in WaitReason.entries) {
            val word = when (reason) {
                WaitReason.NOT_RUNNING -> "closed"
                WaitReason.NEEDS_OPEN_GRAPH -> "open-graph"
                else -> "busy"
            }
            assertEquals(BrowserClipReply("queued", word, "Work"), serve(page()) { CaptureDelivery.Waiting(reason, "Work") })
        }
        assertEquals(failed("encrypted", "Work"), serve(page()) { CaptureDelivery.Refused(RefuseReason.ENCRYPTED_GRAPH, "Work") })
        assertEquals(failed("no-graph"), serve(page()) { CaptureDelivery.Refused(RefuseReason.NO_GRAPH) })
    }

    @Test
    fun another_extension_is_refused_before_its_message_is_read() {
        for (other in listOf("chrome-extension://${"a".repeat(32)}/", origin + "x", "chrome-extension://")) {
            assertEquals(failed("wrong-extension"), serve(page(), from = other), other)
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
            "cut short" to frame("{}", size = 500),
            "not json" to frame("hello"),
            "wrong shape" to frame("""{"url":1}"""),
        )
        for ((name, bytes) in broken) assertEquals(failed("error"), serve(bytes), name)
        assertEquals(failed("selection-too-long"), serve(frame("{}", size = Int.MAX_VALUE)))
        assertEquals(emptyList(), delivered)
    }

    @Test
    fun the_older_side_is_the_one_to_update() {
        assertEquals(failed("old-app"), serve(page(protocol = 2)))
        assertEquals(failed("old-app"), serve(page(kind = "screenshot")))
        assertEquals(failed("old-extension"), serve(page(protocol = 0)))
        val newer = """{"protocol":1,"kind":"page","url":"https://e.com/","language":"en"}"""
        assertEquals("written", serve(frame(newer)).status)
    }

    @Test
    fun what_cannot_be_saved_says_why() {
        assertEquals(failed("not-a-web-page"), serve(page(url = "file:///etc/passwd")))
        assertEquals(failed("address-too-long"), serve(page(url = "https://e.com/" + "a".repeat(WebClipFormatter.MAX_URL_CHARS))))
        assertEquals(failed("no-text"), serve(page(kind = "selection", text = " \n")))
        assertEquals(failed("selection-too-long"), serve(page(kind = "selection", text = "a".repeat(WebClipFormatter.MAX_TEXT_CHARS + 1))))
    }

    @Test
    fun every_error_gets_an_answer_and_a_report_without_the_page() {
        val secret = "my bank balance"
        assertEquals(failed("disk"), serve(page()) { throw IOException(secret) })
        assertEquals(failed("error"), serve(page()) { error(secret) })
        serve(frame("""{"protocol":1,"kind":"page","url":"$secret","title":7}"""))
        serve(frame(secret))
        assertTrue(reported.size >= 4)
        assertTrue(reported.none { "bank" in it || "e.com" in it }, "$reported")
    }

    @Test
    fun the_log_of_failures_stays_small() {
        val file = Files.createTempDirectory("browser-host-log").resolve("logs/browser-host.log")
        val log = BrowserHostLog(file)
        log.failure("first")
        log.failure("second")
        assertEquals(listOf("first", "second"), Files.readAllLines(file).map { it.substringAfter(' ') })
        repeat(300) { log.failure("x".repeat(1024)) }
        assertTrue(Files.size(file) < 300 * 1024)
    }

    @Test
    fun the_longest_selection_fits_in_one_message() {
        val text = "é\"".repeat(WebClipFormatter.MAX_TEXT_CHARS / 2)
        assertEquals("written", serve(page(kind = "selection", text = text)).status)
        assertEquals("> $text", delivered.single().substringAfter('\n'))
    }

    @Test
    fun only_a_start_by_chrome_is_taken_as_one() {
        assertEquals(origin, browserHostOrigin(arrayOf(origin)))
        assertNull(browserHostOrigin(emptyArray()))
        assertNull(browserHostOrigin(arrayOf("--capture-text", origin)))
    }
}
