// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.git

import arrow.core.Either
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.error.SyncOrigin
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A sync that Android kills mid-run, on a phone whose kernel has no pid namespaces (`/proc/self/ns/pid` is missing).
 * Real `/proc`, real processes and real lock files; only the namespace, the install id and the clock are injected.
 */
class AndroidKilledSyncRecoveryTest {
    private val base: File = Files.createTempDirectory("killed-sync").toFile()
    private val privateRoot = File(base, "files")
    private val processes = mutableListOf<Process>()
    private var now = System.currentTimeMillis()

    @Before
    fun needsProcfs() = assumeTrue("needs /proc", ProcfsProbe.isAvailable())

    @After
    fun cleanup() {
        processes.forEach { it.destroyForcibly() }
        base.deleteRecursively()
    }

    private fun privateGitDir() = File(privateRoot, "graphs/g/.git").apply { mkdirs() }
    private fun sharedGitDir() = File(base, "storage/emulated/0/Notes/.git").apply { mkdirs() }

    private fun identity(instance: String, pid: Long, startTicks: Long?, install: String = "this-install") = ProcessIdentity(
        instanceId = InstanceId(instance),
        pid = pid,
        startTicks = startTicks,
        pidNs = null,
        host = AndroidProcessLiveness.HOST,
        bootId = "boot-1",
        machineId = install,
    )

    /** The relaunched app: its own registry, as in a new process. */
    private fun relaunchedApp() = OwnedOperationSupport(
        liveness = AndroidProcessLiveness(selfPidNs = null),
        identity = identity("relaunched", pid = 1, startTicks = 1),
        registry = ActiveRunRegistry(),
        nowMs = { now },
        lockFilesFor = { JavaIoLockFiles.forPrivateRoot(privateRoot, it) },
    )

    private fun startProcess(): ProcessIdentity {
        val process = ProcessBuilder("sleep", "300").start().also { processes += it }
        val pid = Class.forName("java.lang.Process").getMethod("pid").invoke(process) as Long
        val stamp = (ProcfsProbe.probe(pid) as ProbeResult.Present).startStamp
        return identity("killed", pid, stamp)
    }

    private fun kill() = processes.forEach { it.destroyForcibly().waitFor(30, TimeUnit.SECONDS) }

    private fun leaveRecord(gitDir: File, owner: ProcessIdentity, startedAgoMs: Long, lastHeartbeatAgoMs: Long) {
        val record = LockOwnerRecord(
            owner.instanceId, owner.pid, owner.startTicks, owner.pidNs, owner.host, owner.bootId,
            op = "sync", origin = SyncOrigin.Scheduled.name, startedAtMs = now - startedAgoMs, machineId = owner.machineId,
        )
        File(gitDir, JavaIoLockFiles.RECORD_NAME).apply { writeText(record.encode()); setLastModified(now - lastHeartbeatAgoMs) }
    }

    private fun leaveLock(gitDir: File, ageMs: Long, name: String = "index.lock"): File =
        File(gitDir, name).apply { parentFile?.mkdirs(); writeText(""); setLastModified(now - ageMs) }

    private fun sync(gitDir: File) = relaunchedApp().begin(gitDir, OwnedOperationInfo("sync", SyncOrigin.UiPress))

    private fun assertPausedAndUntouched(gitDir: File, lock: File?, reason: UnknownReason) {
        assertEquals(Either.Right(LockVerdict.OwnerUnknown(reason)), sync(gitDir))
        assertTrue(lock == null || lock.exists(), "a lock nobody could judge must stay")
    }

    // The reported bug: only the owner record is left (the usual case: killed during the network part), so there is no
    // git lock at all, and every sync until the next reboot paused on "Lock owner unknown".
    @Test
    fun aSyncKilledWithNoGitLock_should_NotPauseTheNextSync() {
        for (gitDir in listOf(privateGitDir(), sharedGitDir())) {
            leaveRecord(gitDir, startProcess(), startedAgoMs = 20_000, lastHeartbeatAgoMs = 2_000)
            kill()

            assertEquals(Either.Right(LockVerdict.ClearedDeadOwner), sync(gitDir))
        }
    }

    @Test
    fun aSyncKilledWhileHoldingIndexLock_should_BeClearedByTheNextSync() {
        for (gitDir in listOf(privateGitDir(), sharedGitDir())) {
            leaveRecord(gitDir, startProcess(), startedAgoMs = 60_000, lastHeartbeatAgoMs = 12_000)
            val lock = leaveLock(gitDir, ageMs = 10_000)
            kill()

            assertEquals(Either.Right(LockVerdict.ClearedDeadOwner), sync(gitDir))
            assertFalse(lock.exists())
        }
    }

    @Test
    fun aSyncThatIsStillRunning_should_KeepItsLock_FromTheNextSyncAndFromTheButton() {
        val gitDir = privateGitDir()
        // Hours without a heartbeat must not matter while the process is there.
        leaveRecord(gitDir, startProcess(), startedAgoMs = 9_000_000, lastHeartbeatAgoMs = 8_000_000)
        val lock = leaveLock(gitDir, ageMs = 8_000_000)

        assertEquals(Either.Right(LockVerdict.OwnerAlive), sync(gitDir))
        assertEquals(DomainError.GitError.SyncInProgress(null), relaunchedApp().forceRemove(gitDir).fold({ it }, { null }))
        assertTrue(lock.exists())
        assertTrue(File(gitDir, JavaIoLockFiles.RECORD_NAME).exists())
    }

    @Test
    fun anotherPhonesRecordInASharedFolder_should_StayUnknown() {
        val gitDir = sharedGitDir()
        leaveRecord(gitDir, identity("other-phone", 999_999_999, 5, install = "other-install"), 9_000_000, 8_000_000)

        assertPausedAndUntouched(gitDir, leaveLock(gitDir, ageMs = 8_000_000), UnknownReason.DifferentHost)
    }

    // The phone slept, so the heartbeat stopped; it woke, git took a lock, and the app was killed before the next beat.
    @Test
    fun aLockNewerThanTheLastHeartbeat_should_ClearOnceIdle_OnlyWhereNoOtherGitCanExist() {
        for ((gitDir, clears) in listOf(privateGitDir() to true, sharedGitDir() to false)) {
            leaveRecord(gitDir, startProcess(), startedAgoMs = 1_000_000, lastHeartbeatAgoMs = 900_000)
            val lock = leaveLock(gitDir, ageMs = 20_000)
            kill()
            assertPausedAndUntouched(gitDir, lock, UnknownReason.ForeignLockSuspected)

            now += 120_000
            if (clears) {
                assertEquals(LockVerdict.ClearedAbandoned, sync(gitDir).fold({ null }, { it }))
                assertFalse(lock.exists())
            } else {
                assertPausedAndUntouched(gitDir, lock, UnknownReason.ForeignLockSuspected)
            }
            now -= 120_000
        }
    }

    // The closed-app fetch takes the gate but writes no record, so a kill can leave a ref lock nobody signed.
    @Test
    fun aLockWithNoRecord_should_ClearOnceIdle_OnlyWhereNoOtherGitCanExist() {
        for ((gitDir, clears) in listOf(privateGitDir() to true, sharedGitDir() to false)) {
            val lock = leaveLock(gitDir, ageMs = 60_000, name = "refs/remotes/origin/main.lock")
            assertEquals(Either.Right(LockVerdict.NoRecord), sync(gitDir))
            assertTrue(lock.exists())

            now += 9_000_000
            val later = sync(gitDir)
            assertEquals(Either.Right(if (clears) LockVerdict.ClearedAbandoned else LockVerdict.NoRecord), later)
            assertEquals(!clears, lock.exists())
            now -= 9_000_000
        }
    }

    @Test
    fun aHalfWrittenRecord_should_ClearOnceIdle_InAnAppPrivateRepository() {
        val gitDir = privateGitDir()
        val record = File(gitDir, JavaIoLockFiles.RECORD_NAME).apply { writeText("{\"instanceId"); setLastModified(now - 60_000) }
        assertPausedAndUntouched(gitDir, null, UnknownReason.TornRecord)
        assertTrue(record.exists())

        now += 60_000
        assertEquals(Either.Right(LockVerdict.ClearedAbandoned), sync(gitDir))
    }

    @Test
    fun twoSyncsInOneProcess_should_LetOnlyTheFirstRun() {
        val gitDir = privateGitDir()
        val app = relaunchedApp()
        val info = OwnedOperationInfo("sync", SyncOrigin.UiPress)
        assertEquals(Either.Right(LockVerdict.NoLock), app.begin(gitDir, info))
        val lock = leaveLock(gitDir, ageMs = 9_000_000)

        assertEquals(Either.Left(DomainError.GitError.SyncInProgress(SyncOrigin.UiPress)), app.begin(gitDir, info))
        assertTrue(app.forceRemove(gitDir).isLeft())
        assertTrue(lock.exists(), "a running sync keeps its lock however old it is")
    }

    // "Remove lock file" used to refuse this one forever, telling the user to wait for something waiting cannot fix.
    @Test
    fun theButton_should_SayHowLongToWait_ForADeadOwnersOddLockInASharedFolder() {
        val gitDir = sharedGitDir()
        leaveRecord(gitDir, startProcess(), startedAgoMs = 1_000_000, lastHeartbeatAgoMs = 900_000)
        val lock = leaveLock(gitDir, ageMs = 600_000)
        kill()

        val refused = relaunchedApp().forceRemove(gitDir).fold({ it }, { null }) as DomainError.GitError.StaleLockFile
        assertTrue((refused.retryAfterMs ?: 0) in 1..1_200_000, "wait was ${refused.retryAfterMs}")
        assertTrue(lock.exists())

        now += 1_800_000
        assertTrue(relaunchedApp().forceRemove(gitDir).isRight())
        assertFalse(lock.exists())
    }
}
