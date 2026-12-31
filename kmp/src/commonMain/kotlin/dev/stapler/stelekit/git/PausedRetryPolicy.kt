// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.git

import dev.stapler.stelekit.error.DomainError

/**
 * The automatic retries after a sync paused on an unknown lock owner (ADR-001 decision 14, amended by ADR-008
 * decision 6): one wait per try, and the last wait repeats until a sync gets through. There is no last try, because
 * nothing else would bring sync back without the user.
 */
data class PausedRetryPolicy(val delaysMs: List<Long> = DEFAULT_DELAYS_MS) {
    init {
        require(delaysMs.isNotEmpty()) { "a paused retry policy needs at least one wait" }
    }

    /** The wait before try [tryNumber] (1-based). */
    fun delayMs(tryNumber: Int): Long = delaysMs[(tryNumber - 1).coerceAtMost(delaysMs.lastIndex)]

    companion object {
        /** The first two waits outlast [LockRecovery.PRIVATE_STALE_MS]; the third is the steady pace after them. */
        val DEFAULT_DELAYS_MS: List<Long> = listOf(30_000L, 120_000L, 300_000L)

        /** True for the verdicts that mean the owner could not be determined: the only ones worth waiting out. */
        fun isUnsure(error: DomainError.GitError): Boolean {
            val verdict = (error as? DomainError.GitError.StaleLockFile)?.verdict
            return verdict == LockVerdict.NoRecord || verdict is LockVerdict.OwnerUnknown
        }
    }
}
