// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.git

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import arrow.core.Either
import dev.stapler.stelekit.error.SyncOrigin
import dev.stapler.stelekit.logging.Logger
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * What only a real Android kernel can show: whether this app may read `/proc` for its own processes, and that a sync whose
 * process is gone is taken over at once, whatever the kernel says about pid namespaces. Uses the production identity,
 * liveness probe and file locking; a shell child of this app (same uid) stands in for the app's previous process.
 */
@RunWith(AndroidJUnit4::class)
class KilledSyncOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val gitDir = File(context.filesDir, "killed-sync-${System.nanoTime()}/.git").apply { mkdirs() }
    private var child: Process? = null

    @After
    fun cleanup() {
        child?.destroy()
        gitDir.parentFile?.deleteRecursively()
    }

    private fun begin() = AndroidOwnedOperations.support(context).begin(gitDir, OwnedOperationInfo("sync", SyncOrigin.UiPress))

    @Test
    fun aSyncIsRespectedWhileItsProcessLives_AndTakenOverOnceItIsGone() {
        val process = ProcessBuilder("sh", "-c", "echo $$; exec sleep 300").start().also { child = it }
        val pid = assertNotNull(process.inputStream.bufferedReader().readLine()).trim().toLong()
        val self = AndroidOwnedOperations.identity(context)
        Logger("KilledSyncOnDeviceTest").info("kernel pid namespace=${self.pidNs} bootId known=${self.bootId != null}")
        val started = assertIs<ProbeResult.Present>(ProcfsProbe.probe(pid), "an app must see its own processes in /proc").startStamp
        assertNotNull(self.machineId, "the install id must persist, or no dead owner can be proven")
        val now = System.currentTimeMillis()
        val owner = LockOwnerRecord(
            InstanceId("previous-process"), pid, started, self.pidNs, self.host, self.bootId,
            op = "sync", origin = "Scheduled", startedAtMs = now - 60_000, machineId = self.machineId,
        )
        File(gitDir, JavaIoLockFiles.RECORD_NAME).apply { writeText(owner.encode()); setLastModified(now - 20_000) }
        val lock = File(gitDir, "index.lock").apply { writeText(""); setLastModified(now - 20_000) }

        assertEquals(Either.Right(LockVerdict.OwnerAlive), begin())
        assertTrue(lock.exists())

        process.destroy()
        assertTrue(process.waitFor(30, TimeUnit.SECONDS))

        assertEquals(Either.Right(LockVerdict.ClearedDeadOwner), begin())
        assertTrue(!lock.exists())
        // Unregister this process's claim, which the shared registry would otherwise keep for the whole test run.
        OwnedOperationSupport.SHARED_REGISTRY.unregister(OwnedOperationSupport.keyFor(gitDir))
    }
}
