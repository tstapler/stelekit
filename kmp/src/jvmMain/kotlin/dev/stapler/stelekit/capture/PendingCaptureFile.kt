// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.util.UuidGenerator
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/** One capture on its way from another program to the app: a line on the socket, or a file until it is in the notes. */
@Serializable
data class PendingCaptureFile(
    val captureId: String,
    val text: String,
    val capturedAt: String
) {
    fun encode(): String = JSON.encodeToString(this)

    companion object {
        // A newer program may add a field; the app that reads the file can be an older one that is still open.
        private val JSON = Json { ignoreUnknownKeys = true }

        fun of(text: String) = PendingCaptureFile(UuidGenerator.generateV7(), text, Clock.System.now().toString())

        /** Throws [SerializationException], also for an id that can't name a block. */
        fun decode(json: String): PendingCaptureFile {
            val pending = JSON.decodeFromString<PendingCaptureFile>(json)
            if (!OffGraphCapture.isUuid(pending.captureId)) throw SerializationException("captureId is not a UUID")
            return pending.copy(captureId = pending.captureId.lowercase())
        }
    }
}
