// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.file.Path
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Hands a capture to the running app over [CaptureSocketListener]'s socket and reports what became of it. */
object CaptureSocketClient {

    /** Covers a first write after a start, and the app's own wait for typing to be saved. */
    const val DEFAULT_TIMEOUT_MS = 5_000L

    /** What an app older than [CaptureDelivery] answers when it has written the capture. */
    private const val OLD_APP_WRITTEN = "OK"

    /**
     * Anything but [CaptureDelivery.Written] and [CaptureDelivery.Refused] leaves the capture with the caller. It may
     * have been written after all when the answer got lost; its `captureId` keeps a second try from adding it twice.
     */
    fun send(
        pending: PendingCaptureFile,
        socketPath: String = CaptureSocketPath.path(),
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): CaptureDelivery {
        // A blocking channel has no timeouts of its own, but an interrupt closes it.
        val executor = Executors.newSingleThreadExecutor { Thread(it, "CaptureSocketClient").apply { isDaemon = true } }
        return try {
            executor.submit<CaptureDelivery> { exchange(pending, socketPath) }.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            CaptureDelivery.Waiting(WaitReason.NOT_READY)
        } catch (_: ExecutionException) {
            CaptureDelivery.Waiting(WaitReason.NOT_READY)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun exchange(pending: PendingCaptureFile, socketPath: String): CaptureDelivery {
        val channel = try {
            SocketChannel.open(UnixDomainSocketAddress.of(Path.of(socketPath)))
        } catch (_: IOException) {
            return CaptureDelivery.Waiting(WaitReason.NOT_RUNNING)
        }
        return channel.use {
            val message = ByteBuffer.wrap((pending.encode() + "\n").toByteArray(Charsets.UTF_8))
            while (message.hasRemaining()) it.write(message)
            it.shutdownOutput()
            read(Channels.newInputStream(it).readBytes().decodeToString().trim())
        }
    }

    private fun read(answer: String): CaptureDelivery = try {
        if (answer == OLD_APP_WRITTEN) CaptureDelivery.Written() else Json.decodeFromString<CaptureDelivery>(answer)
    } catch (_: SerializationException) {
        CaptureDelivery.Waiting(WaitReason.NOT_READY)
    }
}
