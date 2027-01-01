// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import dev.stapler.stelekit.capture.CaptureDelivery
import dev.stapler.stelekit.capture.RefuseReason
import dev.stapler.stelekit.capture.WaitReason
import dev.stapler.stelekit.capture.WebClip
import dev.stapler.stelekit.capture.WebClipFormatter
import dev.stapler.stelekit.capture.WebClipKind
import dev.stapler.stelekit.capture.WebClipProblem
import dev.stapler.stelekit.capture.captureHome
import dev.stapler.stelekit.capture.runHeadlessCapture
import dev.stapler.stelekit.platform.PlatformSettings
import dev.stapler.stelekit.platform.stripsLinkTracking
import dev.stapler.stelekit.export.TrackingParamStripper
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Path

/** One save, as `browser-extension/lib/clip.js` sends it. */
@Serializable
internal data class BrowserClipRequest(
    val protocol: Int,
    val kind: String,
    val url: String,
    val title: String = "",
    val text: String = "",
)

/**
 * What became of a save. [status] is `written` (the journal file holds it), `queued` (on disk, added later) or `failed`
 * (kept nowhere). [reason] is a word that `browser-extension/lib/messages.js` has the sentence for; the browser shows
 * those even when this program can't be started. [graph] names the journal's graph when there are several.
 */
@Serializable
internal data class BrowserClipReply(val status: String, val reason: String? = null, val graph: String? = null) {
    companion object {
        fun failed(reason: String, graph: String? = null) = BrowserClipReply("failed", reason, graph)
    }
}

private const val PROTOCOL = 1

/** Four bytes per UTF-16 unit is more than JSON needs for the longest selection, so only nonsense is over this. */
private const val MAX_REQUEST_BYTES = 1024 * 1024

private const val EXTENSION_SCHEME = "chrome-extension://"

/** The calling extension's origin when Chrome started this process as a native messaging host, else null. */
internal fun browserHostOrigin(args: Array<String>): String? = args.firstOrNull()?.takeIf { it.startsWith(EXTENSION_SCHEME) }

/**
 * Chrome's native messaging host for the "Save to SteleKit" extension: reads one request from stdin, saves it the way
 * `--capture-text` does (the running app's socket, else the pending-captures folder), answers on stdout and ends.
 *
 * Chrome itself refuses every caller that the host manifest doesn't list, so no web page and no other extension gets
 * here; [origin] is checked again because the manifest is an ordinary file.
 */
internal fun runBrowserHost(origin: String): Int {
    val replies = System.out
    System.setOut(System.err) // The logger prints to stdout, which would corrupt the message stream.
    System.setProperty("java.awt.headless", "true")
    val log = BrowserHostLog(Path.of(captureHome(), "logs", "browser-host.log"))
    val stripsTracking = { PlatformSettings().stripsLinkTracking() }
    return BrowserHost(stripsTracking, log::failure) { runHeadlessCapture(it) }.serve(origin, System.`in`, replies)
}

/** [deliver] throws an [IOException] when the text could be kept nowhere. [report] gets kinds of errors, never page text. */
internal class BrowserHost(
    private val stripsTracking: () -> Boolean,
    private val report: (String) -> Unit = {},
    private val deliver: (String) -> CaptureDelivery,
) {

    fun serve(origin: String, input: InputStream, output: OutputStream): Int {
        val reply = if (origin.removeSuffix("/") == EXTENSION_SCHEME + BrowserExtensionFiles.EXTENSION_ID) {
            answer(input)
        } else {
            BrowserClipReply.failed("wrong-extension")
        }
        if (reply.status == "failed") report("not saved: ${reply.reason}")
        writeMessage(output, Json.encodeToString(reply))
        return if (reply.status == "failed") 1 else 0
    }

    /** Always an answer: without one, Chrome only says that the program ended. */
    private fun answer(input: InputStream): BrowserClipReply = try {
        save(JSON.decodeFromString<BrowserClipRequest>(readMessage(input)))
    } catch (_: MessageTooLongException) {
        BrowserClipReply.failed("selection-too-long")
    } catch (e: SerializationException) {
        report("unreadable request: ${e::class.simpleName}")
        BrowserClipReply.failed("error")
    } catch (e: IOException) {
        report("could not store it: ${e::class.simpleName}")
        BrowserClipReply.failed("disk")
    } catch (e: Exception) {
        report("unexpected ${e::class.simpleName} at ${e.stackTrace.firstOrNull()}")
        BrowserClipReply.failed("error")
    }

    private fun save(request: BrowserClipRequest): BrowserClipReply {
        if (request.protocol < PROTOCOL) return BrowserClipReply.failed("old-extension")
        val kind = WebClipKind.entries.firstOrNull { it.name.equals(request.kind, ignoreCase = true) }
        if (request.protocol > PROTOCOL || kind == null) return BrowserClipReply.failed("old-app")
        val sent = WebClip(kind, request.url, request.title, request.text)
        return WebClipFormatter.format(if (stripsTracking()) withoutTracking(sent) else sent)
            .fold({ BrowserClipReply.failed(wordFor(it)) }, { replyFor(deliver(it)) })
    }

    private fun withoutTracking(clip: WebClip) = clip.copy(
        url = TrackingParamStripper.strip(clip.url),
        title = TrackingParamStripper.stripInContent(clip.title),
        text = TrackingParamStripper.stripInContent(clip.text),
    )

    private fun wordFor(problem: WebClipProblem): String = when (problem) {
        WebClipProblem.NOT_A_WEB_PAGE -> "not-a-web-page"
        WebClipProblem.ADDRESS_TOO_LONG -> "address-too-long"
        WebClipProblem.SELECTION_TOO_LONG -> "selection-too-long"
        WebClipProblem.NO_TEXT -> "no-text"
    }

    private fun replyFor(delivery: CaptureDelivery): BrowserClipReply = when (delivery) {
        is CaptureDelivery.Written -> BrowserClipReply("written", graph = delivery.graph)
        is CaptureDelivery.Waiting -> {
            val reason = when (delivery.reason) {
                WaitReason.NOT_RUNNING -> "closed"
                WaitReason.NEEDS_OPEN_GRAPH -> "open-graph"
                else -> "busy"
            }
            BrowserClipReply("queued", reason, delivery.graph)
        }
        is CaptureDelivery.Refused -> when (delivery.reason) {
            RefuseReason.ENCRYPTED_GRAPH -> BrowserClipReply.failed("encrypted", delivery.graph)
            RefuseReason.NO_GRAPH -> BrowserClipReply.failed("no-graph")
        }
    }

    /** Native messaging frames: a 32-bit length in the machine's byte order, then that many bytes of UTF-8 JSON. */
    private fun readMessage(input: InputStream): String {
        val data = DataInputStream(input)
        val header = ByteArray(Int.SIZE_BYTES)
        val size = try {
            data.readFully(header)
            ByteBuffer.wrap(header).order(ByteOrder.nativeOrder()).int
        } catch (e: EOFException) {
            throw SerializationException("no message", e)
        }
        if (size <= 0) throw SerializationException("message of $size bytes")
        if (size > MAX_REQUEST_BYTES) throw MessageTooLongException()
        val body = data.readNBytes(size)
        if (body.size < size) throw SerializationException("message ended after ${body.size} of $size bytes")
        return body.toString(Charsets.UTF_8)
    }

    private fun writeMessage(output: OutputStream, json: String) {
        val body = json.toByteArray(Charsets.UTF_8)
        output.write(ByteBuffer.allocate(Int.SIZE_BYTES).order(ByteOrder.nativeOrder()).putInt(body.size).array())
        output.write(body)
        output.flush()
    }

    private class MessageTooLongException : Exception()

    private companion object {
        /** A newer extension may send more than this version knows, without raising the protocol's number. */
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
