// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.desktop

import dev.stapler.stelekit.capture.CaptureDelivery
import dev.stapler.stelekit.capture.RefuseReason
import dev.stapler.stelekit.capture.WaitReason
import dev.stapler.stelekit.capture.runHeadlessCapture
import java.io.IOException
import java.io.PrintStream

/**
 * Parses `--capture-text <text>` from CLI args, returning `null` when the flag is absent or
 * has no following value — either case means "launch the app normally."
 */
fun parseCaptureArgs(args: Array<String>): String? {
    val i = args.indexOf("--capture-text")
    return if (i >= 0 && i + 1 < args.size) args[i + 1] else null
}

/** `--capture-text`: saves [text], prints what became of it and returns the exit code. */
internal fun runCaptureTextCli(
    text: String,
    out: PrintStream = System.out,
    err: PrintStream = System.err,
    capture: (String) -> CaptureDelivery = { runHeadlessCapture(it) },
): Int {
    val delivery = try {
        capture(text)
    } catch (e: IOException) {
        err.println("Couldn't save: SteleKit couldn't write to the disk (${e::class.simpleName}).")
        return 1
    }
    when (delivery) {
        is CaptureDelivery.Written -> out.println("Saved to ${delivery.graph?.let { "$it's" } ?: "today's"} journal.")
        is CaptureDelivery.Waiting -> out.println(
            when (delivery.reason) {
                WaitReason.NOT_RUNNING -> "Queued. It goes in today's journal when you next open SteleKit."
                WaitReason.NEEDS_OPEN_GRAPH -> "Queued. It goes in today's journal when you next open ${delivery.graph ?: "its graph"}."
                else -> "Queued. It goes in today's journal as soon as SteleKit is ready."
            },
        )
        is CaptureDelivery.Refused -> err.println(
            when (delivery.reason) {
                RefuseReason.ENCRYPTED_GRAPH -> "Couldn't save: " + if (delivery.graph != null) {
                    "${delivery.graph} is encrypted. Choose another Default capture graph in Settings, then try again."
                } else {
                    "your graph is encrypted. Add another one, make it the Default capture graph, then try again."
                }
                RefuseReason.NO_GRAPH -> "Couldn't save: no graph is open. Open or add a graph in SteleKit, then try again."
            },
        )
    }
    return if (delivery is CaptureDelivery.Refused) 1 else 0
}
