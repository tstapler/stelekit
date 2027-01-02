// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

/**
 * Saves [text] from a program that isn't the app and ends right after (`--capture-text`, the browser's host): through
 * the running app's socket, else as a file that the app picks up. The same capture may go both ways, because its id
 * keeps it from landing twice.
 *
 * Throws [java.io.IOException] when it could be kept nowhere.
 */
fun runHeadlessCapture(
    text: String,
    socketPath: String = CaptureSocketPath.path(),
    pendingCaptureDirectory: String = PendingCapturesDirectory.path(),
    timeoutMs: Long = CaptureSocketClient.DEFAULT_TIMEOUT_MS,
): CaptureDelivery {
    val pending = PendingCaptureFile.of(text)
    val delivery = CaptureSocketClient.send(pending, socketPath, timeoutMs)
    if (delivery is CaptureDelivery.Waiting) PendingCaptureWriter.write(pending, pendingCaptureDirectory)
    return delivery
}
