// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// jvmTest-reason: desktop-only

package dev.stapler.stelekit.git

import arrow.core.Either
import dev.stapler.stelekit.error.SyncOrigin
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.lib.RepositoryState
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Claims as a phone does: no readable pid namespace, one install, an app-private folder that no other git can reach. */
internal fun phoneLikeOperations(instance: String, clockAheadMs: Long = 0): OwnedOperationSupport = OwnedOperationSupport(
    liveness = { pid, ticks, pidNs, _ ->
        LivenessPolicy.judge(StartStampBasis.ProcTicks, ticks, pidNs, null, ProcfsProbe.probe(pid), onePidSpace = true)
    },
    identity = JvmOwnedOperations.identity().copy(instanceId = InstanceId(instance), pidNs = null, host = "android", machineId = "install"),
    registry = ActiveRunRegistry(),
    nowMs = { System.currentTimeMillis() + clockAheadMs },
    lockFilesFor = { JavaIoLockFiles(it, externalGitPossible = false) },
)

/** Child JVM of [KilledMergeRecoveryTest]: claims the repository, says so, then merges `origin/main` until it is killed. */
object KilledMergeChildMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val work = File(args[0])
        val gitDir = File(work, ".git")
        val app = phoneLikeOperations("killed-app")
        val claim = app.begin(gitDir, OwnedOperationInfo("sync", SyncOrigin.Scheduled))
        check(claim == Either.Right(LockVerdict.NoLock)) { "claim refused: $claim" }
        Executors.newSingleThreadScheduledExecutor { Thread(it).apply { isDaemon = true } }
            .scheduleAtFixedRate({ app.touch(gitDir) }, 1, 1, TimeUnit.SECONDS)
        Git.open(work).use { git ->
            println("MERGING")
            System.out.flush()
            git.merge().include(git.repository.resolve("refs/remotes/origin/main")).call()
            println("MERGED")
            System.out.flush()
            System.`in`.read()
        }
    }
}

/**
 * A real process killed at many points of a real JGit merge, on a repository claimed the way a phone claims it. Wherever
 * the kill lands, the next sync must take over the lock by itself, never commit a half-applied merge, and end with both
 * sides' edits.
 */
class KilledMergeRecoveryTest {
    private val root: File = Files.createTempDirectory("killed-merge").toFile()
    private var unfinishedMerges = 0

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun commitAll(git: Git, message: String) {
        git.add().addFilepattern(".").call()
        git.commit().setMessage(message).setAuthor("Test", "test@example.com").setCommitter("Test", "test@example.com").setSign(false).call()
    }

    /** The merge commits by itself, so a machine that signs every commit must not decide this test. */
    private fun ignoreMachineSettings(git: Git) {
        git.repository.config.apply {
            setBoolean("commit", null, "gpgsign", false)
            setString("user", null, "name", "Test")
            setString("user", null, "email", "test@example.com")
            save()
        }
    }

    /** A clone with one local commit, behind a remote that changed and added [PAGES] pages. */
    private fun repositoryWithWaitingMerge(name: String): File {
        val origin = File(root, "$name-origin")
        val work = File(root, name)
        Git.init().setDirectory(origin).setInitialBranch("main").call().use { git ->
            repeat(PAGES) { File(origin, "page_$it.md").writeText("- old $it\n") }
            commitAll(git, "seed")
            Git.cloneRepository().setURI(origin.toURI().toString()).setDirectory(work).call().use(::ignoreMachineSettings)
            repeat(PAGES) { File(origin, "page_$it.md").writeText("- remote $it\n") }
            repeat(PAGES) { File(origin, "new_$it.md").writeText("- added $it\n") }
            commitAll(git, "remote")
        }
        Git.open(work).use { git ->
            File(work, "mine.md").writeText("- my edit\n")
            commitAll(git, "local")
            git.fetch().call()
        }
        return work
    }

    private fun assertNextSyncFinishes(work: File, where: String) {
        val gitDir = File(work, ".git")
        // The rules want a lock quiet for 5 s; a clock 20 s ahead stands in for the wait, far short of the idle rule.
        val app = phoneLikeOperations("relaunched-app", clockAheadMs = 20_000)
        assertEquals(Either.Right(LockVerdict.ClearedDeadOwner), app.begin(gitDir, OwnedOperationInfo("sync", SyncOrigin.UiPress)), where)
        Git.open(work).use { git ->
            // JGit records the merge before it touches a file, so committing here would drop the remote's changes that had
            // not landed yet. The app's health check must see it; its "Fix unfinished merge" is this reset.
            if (git.repository.repositoryState != RepositoryState.SAFE) {
                assertFalse(repositoryHealthOf(git.repository).safe, "$where: an unfinished merge must stop the sync")
                unfinishedMerges++
                val edits = git.status().call().modified.associateWith { File(work, it).readBytes() }
                git.reset().setMode(ResetCommand.ResetType.HARD).call()
                edits.forEach { (path, bytes) -> File(work, path).writeBytes(bytes) }
            }
            assertTrue(repositoryHealthOf(git.repository).safe, where)
            if (!git.status().call().isClean) commitAll(git, "after the kill")
            val merged = git.merge().include(git.repository.resolve("refs/remotes/origin/main")).call()
            assertTrue(merged.mergeStatus.isSuccessful, "$where: ${merged.mergeStatus}")
            assertTrue(git.status().call().isClean, "$where: clean after the sync")
        }
        assertEquals("- my edit\n", File(work, "mine.md").readText(), where)
        repeat(PAGES) {
            assertEquals("- remote $it\n", File(work, "page_$it.md").readText(), where)
            assertEquals("- added $it\n", File(work, "new_$it.md").readText(), where)
        }
        app.end(gitDir)
        // Only the locks that can stop a sync: a kill during JGit's background gc may also leave its harmless gc.log.lock.
        val files = JavaIoLockFiles(gitDir)
        assertEquals(emptyList(), files.listAllowListedLocks(), where)
        assertEquals(null, files.readRecord(), where)
    }

    @Test
    fun aMergeKilledAtAnyPoint_should_BeFinishedByTheNextSync_WithBothSidesEdits() {
        var killedWithLock = 0
        // Kill once a given share of the remote pages has landed, so the kills spread over the merge on any machine.
        for (landed in listOf(0, 1, PAGES / 4, PAGES / 2, PAGES - 1, PAGES)) {
            val work = repositoryWithWaitingMerge("kill-at-$landed")
            val child = ChildJvm.spawnMain(KilledMergeChildMain::class.java.name, work.absolutePath)
            child.awaitLine { it == "MERGING" }
            if (landed == PAGES) {
                child.awaitLine { it == "MERGED" }
            } else {
                val deadline = System.nanoTime() + 60_000_000_000
                while (landed > 0 && (work.list()?.count { it.startsWith("new_") } ?: 0) < landed && System.nanoTime() < deadline) Thread.onSpinWait()
            }
            child.kill()
            if (File(work, ".git/index.lock").exists()) killedWithLock++

            assertNextSyncFinishes(work, "killed after $landed pages")
        }
        assertTrue(killedWithLock > 0, "at least one kill must land while git holds index.lock")
        assertTrue(unfinishedMerges > 0, "at least one kill must land inside the merge")
    }

    private companion object {
        const val PAGES = 300
    }
}
