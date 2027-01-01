// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import dev.stapler.stelekit.capture.WebClip
import dev.stapler.stelekit.capture.WebClipFormatter
import dev.stapler.stelekit.capture.WebClipKind
import dev.stapler.stelekit.desktop.runHeadlessCapture
import dev.stapler.stelekit.export.TrackingParamStripper
import dev.stapler.stelekit.platform.PlatformSettings
import dev.stapler.stelekit.platform.stripsLinkTracking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One save, as `browser-extension/lib/clip.js` sends it. */
@Serializable
internal data class BrowserClipRequest(
    val protocol: Int,
    val kind: String,
    val url: String,
    val title: String = "",
    val text: String = "",
)

/** [status] is `written` (in the journal now) or `queued` (on disk, added when SteleKit next can). */
@Serializable
internal data class BrowserClipReply(val ok: Boolean, val status: String? = null, val error: String? = null)

private const val PROTOCOL = 1

/** Four bytes per UTF-16 unit is more than JSON needs for the longest selection, so only nonsense is over this. */
private const val MAX_REQUEST_BYTES = 1024 * 1024

/** Chrome waits for the reply, so this can outlast a slow first write; a missed reply costs nothing but the wait. */
private const val DELIVERY_TIMEOUT_MS = 5_000L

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
    val stripsTracking = { PlatformSettings().stripsLinkTracking() }
    return BrowserHost(stripsTracking) { runHeadlessCapture(it, timeoutMs = DELIVERY_TIMEOUT_MS).delivered }
        .serve(origin, System.`in`, replies)
}

/** [deliver] returns true when the running app wrote the text, false when it was queued; it throws when neither worked. */
internal class BrowserHost(private val stripsTracking: () -> Boolean, private val deliver: (String) -> Boolean) {

    fun serve(origin: String, input: InputStream, output: OutputStream): Int {
        val reply = if (origin.removeSuffix("/") == EXTENSION_SCHEME + BrowserExtensionFiles.EXTENSION_ID) {
            answer(input)
        } else {
            BrowserClipReply(ok = false, error = "This extension may not save to SteleKit.")
        }
        writeMessage(output, Json.encodeToString(reply))
        return if (reply.ok) 0 else 1
    }

    private fun answer(input: InputStream): BrowserClipReply = try {
        save(Json.decodeFromString<BrowserClipRequest>(readMessage(input)))
    } catch (e: SerializationException) {
        System.err.println("Unreadable request: ${e.message?.lineSequence()?.firstOrNull()}")
        BrowserClipReply(ok = false, error = "The extension and SteleKit don't match. Reload the extension in chrome://extensions.")
    } catch (e: IOException) {
        System.err.println("Could not save: $e")
        BrowserClipReply(ok = false, error = "SteleKit couldn't store this: ${e.message}")
    }

    private fun save(request: BrowserClipRequest): BrowserClipReply {
        val kind = WebClipKind.entries.firstOrNull { it.name.equals(request.kind, ignoreCase = true) }
        if (request.protocol != PROTOCOL || kind == null) {
            return BrowserClipReply(ok = false, error = "This SteleKit is older than the extension. Update SteleKit.")
        }
        val clean: (String) -> String = { url -> if (stripsTracking()) TrackingParamStripper.strip(url) else url }
        return WebClipFormatter.format(WebClip(kind, request.url, request.title, request.text), clean).fold(
            { BrowserClipReply(ok = false, error = it.message) },
            { BrowserClipReply(ok = true, status = if (deliver(it)) "written" else "queued") },
        )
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
        if (size !in 1..MAX_REQUEST_BYTES) throw SerializationException("message of $size bytes")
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
}
