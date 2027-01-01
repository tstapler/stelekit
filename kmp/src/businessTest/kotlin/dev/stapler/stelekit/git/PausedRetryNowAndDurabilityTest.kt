// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.git

import arrow.core.Either
import arrow.core.right
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.git.model.GitConfig
import dev.stapler.stelekit.git.model.SyncState
import dev.stapler.stelekit.git.testsupport.StubConfigRepository
import dev.stapler.stelekit.git.testsupport.StubGitRepository
import dev.stapler.stelekit.git.testsupport.sampleConfig
import dev.stapler.stelekit.model.RepoRoot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Task 1.7c and ADR-008 decision 6: retries that never give up, "Retry now", what a retry may do, and durability (UX-51, UX-52). */
@OptIn(ExperimentalCoroutinesApi::class)
class PausedRetryNowAndDurabilityTest {

    // ---- controller, virtual time ----

    private class Harness(val scope: TestScope) {
        val attempts = AtomicInteger()
        val works = mutableListOf<PausedWork>()
        var result = PausedAttemptResult.StillUnsure
        var parked: CompletableDeferred<Unit>? = null
        var now: () -> Long = { scope.testScheduler.currentTime }
        val controller = PausedRetryController(
            scope.backgroundScope, { now() }, PausedRetryPolicy(), awaitFree = {},
            attempt = { _, work ->
                attempts.incrementAndGet()
                works += work
                parked?.await()
                result
            },
        )
    }

    @Test
    fun unsure_should_KeepRetryingAtTheSteadyPaceAndNeverGiveUp() = runTest {
        val h = Harness(this)
        h.controller.onUnsure("g", PausedWork.Sync)
        assertEquals(PausedRetryInfo(30_000, 1), h.controller.pending.value)

        advanceTimeBy(30_001)
        runCurrent()
        assertEquals(1, h.attempts.get())
        assertEquals(2, h.controller.pending.value?.tryNumber)

        advanceTimeBy(120_001)
        runCurrent()
        assertEquals(2, h.attempts.get())
        assertEquals(3, h.controller.pending.value?.tryNumber, "the second failed try is not the last one")

        repeat(20) {
            advanceTimeBy(300_001)
            runCurrent()
        }
        assertEquals(22, h.attempts.get(), "one attempt every five minutes")
        assertEquals(23, h.controller.pending.value?.tryNumber)
    }

    @Test
    fun aLockThatClearsLate_should_BePickedUpWithoutAPress() = runTest {
        val h = Harness(this)
        h.controller.onUnsure("g", PausedWork.Sync)
        advanceTimeBy(3_600_000)
        runCurrent()
        assertNotNull(h.controller.pending.value)

        h.result = PausedAttemptResult.Settled
        val before = h.attempts.get()
        advanceTimeBy(300_001)
        runCurrent()

        assertEquals(before + 1, h.attempts.get())
        assertNull(h.controller.pending.value)
        advanceTimeBy(3_600_000)
        runCurrent()
        assertEquals(before + 1, h.attempts.get(), "a finished pause schedules nothing more")
    }

    @Test
    fun aPausedFetch_should_RetryAsAFetchOnly() = runTest {
        val h = Harness(this)
        h.controller.onUnsure("g", PausedWork.Fetch)
        advanceTimeBy(30_001)
        runCurrent()
        assertEquals(listOf(PausedWork.Fetch), h.works, "a folder that is only checked in the background must not be merged by a retry")

        h.controller.onFetchClaimed()
        assertNull(h.controller.pending.value)
    }

    @Test
    fun aPausedSync_should_StayASync_When_AFetchPausesOrGetsThroughMeanwhile() = runTest {
        val h = Harness(this)
        h.controller.onUnsure("g", PausedWork.Sync)
        h.controller.onUnsure("g", PausedWork.Fetch)
        h.controller.onFetchClaimed()
        assertNotNull(h.controller.pending.value, "the merge the sync was for is still to do")

        advanceTimeBy(30_001)
        runCurrent()
        assertEquals(listOf(PausedWork.Sync), h.works)
    }

    @Test
    fun aSyncThatPauses_should_ReplaceAWaitingFetch() = runTest {
        val h = Harness(this)
        h.controller.onUnsure("g", PausedWork.Fetch)
        h.controller.onUnsure("g", PausedWork.Sync)
        advanceTimeBy(30_001)
        runCurrent()
        assertEquals(listOf(PausedWork.Sync), h.works)
    }

    @Test
    fun success_should_ClearPending() = runTest {
        val h = Harness(this).apply { result = PausedAttemptResult.Settled }
        h.controller.onUnsure("g", PausedWork.Sync)
        advanceTimeBy(30_001)
        runCurrent()
        assertNull(h.controller.pending.value)
    }

    @Test
    fun fiveRapidRetryNow_should_RunOneAttemptAtATime_KeepTheTryNumber() = runTest {
        val h = Harness(this).apply { parked = CompletableDeferred() }
        h.controller.onUnsure("g", PausedWork.Sync)
        val coalesced = AtomicInteger()

        repeat(5) { h.controller.retryNow { coalesced.incrementAndGet() } }
        runCurrent()
        assertEquals(1, h.attempts.get(), "presses while an attempt runs coalesce")
        assertEquals(4, coalesced.get())

        h.parked!!.complete(Unit)
        runCurrent()
        val info = assertNotNull(h.controller.pending.value, "still paused")
        assertEquals(1, info.tryNumber)
        assertEquals(30_000, info.nextRetryAtMs - testScheduler.currentTime, "re-armed with the original delay")
    }

    @Test
    fun repeatedRetryNow_should_NeverMoveTheTryNumber() = runTest {
        val h = Harness(this)
        h.controller.onUnsure("g", PausedWork.Sync)
        repeat(10) {
            h.controller.retryNow()
            runCurrent()
        }
        assertEquals(10, h.attempts.get())
        assertEquals(1, h.controller.pending.value?.tryNumber)
    }

    @Test
    fun retryNowThatCoalescesAgainstAHeldGate_should_AnnounceAndKeepTheTry() = runTest {
        val h = Harness(this).apply { result = PausedAttemptResult.Coalesced }
        h.controller.onUnsure("g", PausedWork.Sync)
        var announced = 0

        h.controller.retryNow { announced++ }
        runCurrent()

        assertEquals(1, announced)
        assertEquals(1, h.controller.pending.value?.tryNumber)
    }

    @Test
    fun aScheduledTickOrSyncNowWhilePaused_should_KeepTheTryNumber() = runTest {
        val h = Harness(this)
        h.controller.onUnsure("g", PausedWork.Sync)
        advanceTimeBy(30_001)
        runCurrent()
        assertEquals(2, h.controller.pending.value?.tryNumber)

        h.controller.onUnsure("g", PausedWork.Sync)

        assertEquals(2, h.controller.pending.value?.tryNumber)
    }

    @Test
    fun overdueRetry_should_RunOnceWhenPendingIsCollectedAgain() = runTest {
        val h = Harness(this)
        h.controller.onUnsure("g", PausedWork.Sync)
        h.now = { testScheduler.currentTime + 31_000 }

        h.controller.observed.first()
        runCurrent()
        assertEquals(1, h.attempts.get())

        h.now = { testScheduler.currentTime }
        h.controller.observed.first()
        runCurrent()
        assertEquals(1, h.attempts.get(), "the re-armed try is in the future, so a second collection runs nothing")
    }

    @Test
    fun timedRetry_should_WaitForTheGateToBeFree() = runTest {
        val free = CompletableDeferred<Unit>()
        val attempts = AtomicInteger()
        val controller = PausedRetryController(
            backgroundScope, { testScheduler.currentTime }, PausedRetryPolicy(), awaitFree = { free.await() },
            attempt = { _, _ -> attempts.incrementAndGet(); PausedAttemptResult.Settled },
        )
        controller.onUnsure("g", PausedWork.Sync)
        advanceTimeBy(31_000)
        runCurrent()
        assertEquals(0, attempts.get(), "the retry never runs while the gate is held")
        free.complete(Unit)
        runCurrent()
        assertEquals(1, attempts.get())
    }

    // ---- service, real time with a short policy ----

    private val gitDir: File = Files.createTempDirectory("paused_retry_").toFile()
    private val config: GitConfig = sampleConfig.copy(repoRoot = RepoRoot(gitDir.absolutePath))
    private val services = mutableListOf<GitSyncService>()

    @AfterTest
    fun tearDown() {
        services.forEach { it.shutdown() }
        gitDir.deleteRecursively()
    }

    private class Repo : StubGitRepository() {
        @Volatile var verdict: LockVerdict = LockVerdict.OwnerUnknown(UnknownReason.RecoveryLockUnsupported)
        @Volatile var dirty = false
        val claims = AtomicInteger()
        val networkCalls = AtomicInteger()
        val commits = AtomicInteger()
        override fun gateKeyFor(config: GitConfig): String? =
            RepoOpGate.keyForOrNull("${config.repoRoot.value}/.git") { File(it).canonicalFile.path }
        override suspend fun beginOwnedOperation(config: GitConfig, info: OwnedOperationInfo): Either<DomainError.GitError, LockVerdict> {
            claims.incrementAndGet()
            return verdict.right()
        }
        override suspend fun endOwnedOperation(config: GitConfig) = Unit
        override suspend fun status(config: GitConfig) = GitStatus(dirty, emptyList(), if (dirty) listOf("journals/a.md") else emptyList()).right()
        override suspend fun fetch(config: GitConfig) = FetchResult(false, 0).right().also { networkCalls.incrementAndGet() }
        override suspend fun push(config: GitConfig) = Unit.right().also { networkCalls.incrementAndGet() }
        override suspend fun commit(config: GitConfig, message: String) = "sha".right().also { commits.incrementAndGet() }
    }

    private fun service(repo: Repo, vararg delays: Long): GitSyncService =
        buildGitSyncTestService(
            gitRepository = repo,
            configRepository = StubConfigRepository(Either.Right(config)),
            isOnline = { true },
            pausedRetryPolicy = PausedRetryPolicy(delays.toList()),
        ).also { services += it }

    private suspend fun until(check: () -> Boolean) = withTimeout(20_000) { while (!check()) delay(10) } // real-clock hang guard: awaits real threads

    // runBlocking: this test times or races work on real dispatchers; virtual time would not wait for it
    @Test
    fun service_should_KeepRetryingByItself_ThenSync_When_TheLockClearsLongAfterTheSecondTry() = runBlocking<Unit> {
        val repo = Repo()
        val svc = service(repo, 20, 20, 20)

        val first = svc.sync("g")

        assertIs<DomainError.GitError.StaleLockFile>(first.leftOrNull())
        until { repo.claims.get() >= 6 }
        assertTrue(svc.scheduledSyncStatus.value.consecutiveFailures == 0 && !svc.scheduledSyncStatus.value.paused)

        repo.verdict = LockVerdict.ClearedAbandoned

        until { svc.pausedRetry.value == null && svc.syncState.value !is SyncState.Error }
        assertTrue(repo.networkCalls.get() > 0, "the retry ran the whole sync, not only the claim")
    }

    // runBlocking: this test times or races work on real dispatchers; virtual time would not wait for it
    @Test
    fun aPausedFetchOnly_should_RetryByItself_AndNeverCommit() = runBlocking<Unit> {
        val repo = Repo().apply { dirty = true }
        val svc = service(repo, 20, 20, 20)

        assertIs<DomainError.GitError.StaleLockFile>(svc.fetchOnly("g").leftOrNull())
        assertNotNull(svc.pausedRetry.value, "a fetch that pauses is retried too")
        until { repo.claims.get() >= 4 }
        repo.verdict = LockVerdict.NoLock

        until { svc.pausedRetry.value == null && svc.syncState.value !is SyncState.Error }
        assertEquals(0, repo.commits.get())
    }

    // runBlocking: until's withTimeout must run on the real clock while the retry fires on a real dispatcher
    @Test
    fun service_should_ClearPausedAndSync_When_TheOwnerBecomesKnownBeforeTheRetry() = runBlocking<Unit> {
        val repo = Repo()
        val svc = service(repo, 400, 400)
        svc.sync("g")
        repo.verdict = LockVerdict.NoLock

        until { svc.pausedRetry.value == null && svc.syncState.value !is SyncState.Error }
    }

    // runBlocking: this test times or races work on real dispatchers; virtual time would not wait for it
    @Test
    fun retryNow_should_RunExtraAttemptsWithoutMovingTheTryNumber() = runBlocking<Unit> {
        val repo = Repo()
        val svc = service(repo, 60_000, 120_000)
        svc.sync("g")
        assertEquals(1, repo.claims.get())

        repeat(5) {
            svc.retryNow()
            delay(20)
        }

        until { repo.claims.get() > 1 }
        assertEquals(1, svc.pausedRetry.value?.tryNumber)
        assertIs<DomainError.GitError.StaleLockFile>((svc.syncState.value as SyncState.Error).error)
    }

    @Test
    fun rebuiltService_should_HaveNoPausedStateAndClaimAgain() = runTest {
        val repo = Repo()
        val dead = service(repo, 60_000, 120_000)
        dead.sync("g")
        assertNotNull(dead.pausedRetry.value)
        dead.shutdown()

        repo.verdict = LockVerdict.ClearedDeadOwner
        val reborn = service(repo, 60_000, 120_000)

        assertNull(reborn.pausedRetry.value, "nothing is persisted across process death")
        assertTrue(reborn.sync("g").isRight(), "the next sync claims again and clears a dead owner")
    }
}
