// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What became of a capture that another program handed over (the browser extension or `--capture-text`). It is also the
 * running app's answer on the capture socket, so the sender can say what really happened.
 *
 * `graph` names the journal's graph, and only when there is more than one to confuse it with.
 */
@Serializable
sealed interface CaptureDelivery {
    val graph: String?

    /** The journal file holds it. */
    @Serializable
    @SerialName("written")
    data class Written(override val graph: String? = null) : CaptureDelivery

    /** Not now, for a reason that passes; whoever holds the capture keeps it and tries again. */
    @Serializable
    @SerialName("waiting")
    data class Waiting(val reason: WaitReason, override val graph: String? = null) : CaptureDelivery

    /** Not until the user changes something. */
    @Serializable
    @SerialName("refused")
    data class Refused(val reason: RefuseReason, override val graph: String? = null) : CaptureDelivery
}

enum class WaitReason {
    /** SteleKit isn't running. */
    NOT_RUNNING,

    /** The graph is still opening, or something else is writing to it. */
    NOT_READY,

    /** The journal has typing that isn't saved yet. */
    PAGE_BUSY,

    /** The journal's file holds something the app has not read; writing now would erase it. */
    UNREAD_DISK_CHANGE,

    /** This journal can only be changed safely while its graph is open. */
    NEEDS_OPEN_GRAPH,

    /** The graph's folder is missing or can't be written to. */
    FOLDER_UNAVAILABLE,

    WRITE_FAILED,
}

enum class RefuseReason {
    /** A capture waits as plain text, so it never goes into an encrypted graph. */
    ENCRYPTED_GRAPH,
    NO_GRAPH,
}
