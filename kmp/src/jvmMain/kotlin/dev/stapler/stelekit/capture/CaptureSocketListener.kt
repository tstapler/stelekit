// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.net.BindException
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/**
 * Unix-domain-socket fast path for captures (JEP-380): while SteleKit is running, one from another program (via
 * [CaptureSocketClient]) is written at once through [ExternalCaptureWriter] instead of waiting for
 * [PendingCapturePoller]. The answer is one line, a [CaptureDelivery] as JSON; anything but `written` means that
 * nothing was kept here, and the sender decides what to do with its copy.
 */
class CaptureSocketListener(
    private val captures: ExternalCaptureWriter,
    private val socketPath: String = CaptureSocketPath.path(),
) {

    @Volatile
    private var serverChannel: ServerSocketChannel? = null

    private val logger = Logger("CaptureSocketListener")

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            logger.error("Capture socket listener failure", e)
        },
    )

    /**
     * Binds the socket and launches the accept loop. Never throws: a bind failure leaves the
     * listener inactive (fail-open) so hotkey/UI capture and the poller fallback still work.
     */
    fun start() {
        val socketFile = Path.of(socketPath)
        try {
            socketFile.parent?.let { Files.createDirectories(it) }
        } catch (e: Exception) {
            logger.error("Failed to create capture socket directory; socket listener inactive", e)
            return
        }

        val channel = try {
            openAndBind(socketFile)
        } catch (e: BindException) {
            if (isAnswered(socketFile)) {
                logger.info("Another running copy of SteleKit takes captures on the socket; this one takes none there")
                return
            }
            // A crash leaves its socket file behind, which makes bind() fail as though it were in use.
            logger.warn("Replacing a socket file that nothing listens on", e)
            try {
                Files.deleteIfExists(socketFile)
                openAndBind(socketFile)
            } catch (e2: Exception) {
                logger.error("Failed to bind capture socket after retry; socket listener inactive", e2)
                return
            }
        } catch (e: Exception) {
            logger.error("Failed to bind capture socket; socket listener inactive", e)
            return
        }

        serverChannel = channel
        tightenPermissions(socketFile)

        scope.launch { acceptLoop(channel) }
    }

    private suspend fun CoroutineScope.acceptLoop(channel: ServerSocketChannel) {
        while (isActive) {
            val connection = try {
                channel.accept()
            } catch (e: ClosedChannelException) {
                return // stop() closed the channel
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn("Failed to accept capture socket connection", e)
                continue
            }
            // On its own, so a sender that connects and says nothing holds up nobody else.
            launch { handleConnection(connection) }
        }
    }

    /** Closes the server channel, cancels the accept loop, and best-effort deletes the socket file if it is this copy's. */
    fun stop() {
        scope.cancel()
        val channel = serverChannel ?: return
        try {
            channel.close()
        } catch (e: Exception) {
            logger.warn("Failed to close capture socket server channel", e)
        }
        try {
            Files.deleteIfExists(Path.of(socketPath))
        } catch (e: Exception) {
            logger.warn("Failed to delete capture socket file", e)
        }
    }

    private fun openAndBind(path: Path): ServerSocketChannel {
        val channel = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        channel.bind(UnixDomainSocketAddress.of(path))
        return channel
    }

    private fun isAnswered(path: Path): Boolean = try {
        SocketChannel.open(UnixDomainSocketAddress.of(path)).use { true }
    } catch (_: IOException) {
        false
    }

    /** Guarded for Windows, which has no POSIX file-attribute view. */
    private fun tightenPermissions(path: Path) {
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) return
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
        } catch (e: Exception) {
            logger.warn("Failed to tighten capture socket file permissions", e)
        }
    }

    /**
     * Handles one connection end-to-end: read → decode → write → respond → close. Wrapped in
     * its own try/catch so one malformed payload can't kill the accept loop.
     */
    private suspend fun handleConnection(channel: SocketChannel) {
        channel.use { conn ->
            try {
                val payload = readPayload(conn)
                if (payload == null) {
                    drainInput(conn)
                    writeResponse(conn, ERR_RESPONSE)
                    return
                }
                if (payload.isEmpty()) return // Another copy of the app looking whether someone listens.

                val delivery = captures.write(PendingCaptureFile.decode(payload))
                if (delivery !is CaptureDelivery.Written) logger.info("A capture was not written: $delivery")
                writeResponse(conn, (Json.encodeToString(delivery) + "\n").toByteArray(Charsets.UTF_8))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Only the kind: a decoding error quotes what was captured.
                logger.warn("Failed to handle capture socket connection: ${e::class.simpleName}")
                try {
                    writeResponse(conn, ERR_RESPONSE)
                } catch (writeError: CancellationException) {
                    throw writeError
                } catch (writeError: Exception) {
                    logger.warn("Failed to write error response to capture socket client", writeError)
                }
            }
        }
    }

    /**
     * Reads until a newline or EOF, capping at [MAX_PAYLOAD_BYTES] — a payload that exceeds the
     * cap returns `null` (rejected) instead of buffering an unbounded amount of client data.
     */
    private fun readPayload(channel: SocketChannel): String? {
        val buffer = ByteBuffer.allocate(READ_CHUNK_BYTES)
        val output = ByteArrayOutputStream()
        while (true) {
            buffer.clear()
            val n = channel.read(buffer)
            if (n < 0) return if (output.size() == 0) "" else null
            buffer.flip()
            while (buffer.hasRemaining()) {
                val byte = buffer.get()
                if (byte == NEWLINE) {
                    return output.toString(Charsets.UTF_8)
                }
                output.write(byte.toInt())
                if (output.size() > MAX_PAYLOAD_BYTES) return null
            }
        }
    }

    /**
     * Discards what the client already sent (up to [MAX_DRAIN_BYTES], until EOF). Closing a Unix
     * socket with unread input makes the peer's next read fail with "Connection reset", losing the
     * ERR reply for an oversized payload.
     */
    private fun drainInput(channel: SocketChannel) {
        val buffer = ByteBuffer.allocate(READ_CHUNK_BYTES)
        var drained = 0
        while (drained < MAX_DRAIN_BYTES) {
            buffer.clear()
            val n = channel.read(buffer)
            if (n < 0) return
            drained += n
        }
    }

    private fun writeResponse(channel: SocketChannel, response: ByteArray) {
        val buffer = ByteBuffer.wrap(response)
        while (buffer.hasRemaining()) channel.write(buffer)
    }

    private companion object {
        /** The longest selection the browser extension may send, with each character escaped in JSON, fits. */
        const val MAX_PAYLOAD_BYTES = 1024 * 1024
        const val MAX_DRAIN_BYTES = 16 * 1024 * 1024
        const val READ_CHUNK_BYTES = 8192
        const val NEWLINE: Byte = '\n'.code.toByte()
        val ERR_RESPONSE = "ERR\n".toByteArray(Charsets.UTF_8)
    }
}
