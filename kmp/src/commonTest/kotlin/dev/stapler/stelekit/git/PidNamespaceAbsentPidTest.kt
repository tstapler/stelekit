package dev.stapler.stelekit.git

import kotlin.test.Test
import kotlin.test.assertEquals

class PidNamespaceAbsentPidTest {
    private val ns = "pid:[4026531836]"
    private val self = testRecord(instance = "self", pid = 1, pidNs = ns, bootId = "boot-1")

    /** Adapter stand-in: the policy applied to an absent pid, with this process's namespace as [selfNs]. */
    private fun absentPidVerdict(recordNs: String?, selfNs: String?): LockVerdict =
        LockRecovery.decide(
            RecordRead(testRecord(pidNs = recordNs, bootId = "boot-1").encode(), 1),
            RecordingLockFiles(),
            { _, ticks, pidNs, _ -> LivenessPolicy.judge(StartStampBasis.ProcTicks, ticks, pidNs, selfNs, ProbeResult.Absent) },
            self,
        )

    @Test
    fun decide_should_ReturnOwnerUnknown_When_PidAbsentButPidNamespaceDiffersOrUnreadable() {
        val unknown = LockVerdict.OwnerUnknown(UnknownReason.LivenessUnknown)
        assertEquals(unknown, absentPidVerdict(recordNs = "pid:[999]", selfNs = ns))
        assertEquals(unknown, absentPidVerdict(recordNs = null, selfNs = ns))
        assertEquals(unknown, absentPidVerdict(recordNs = ns, selfNs = null))
        assertEquals(unknown, absentPidVerdict(recordNs = null, selfNs = null))
    }

    @Test
    fun judge_should_ReturnDead_When_PidAbsentOnAPlatformWithoutPidNamespaces() {
        // macOS/Windows: neither side has a namespace, and decide() has already required the same host.
        assertEquals(Liveness.Dead, LivenessPolicy.judge(StartStampBasis.InstantMs, 5L, null, null, ProbeResult.Absent))
        assertEquals(Liveness.Dead, LivenessPolicy.judge(StartStampBasis.InstantMs, 5L, null, null, ProbeResult.Present(999_999L)))
        assertEquals(Liveness.Alive, LivenessPolicy.judge(StartStampBasis.InstantMs, 5_000L, null, null, ProbeResult.Present(5_500L)))
        // Linux with unreadable namespaces still proves nothing.
        assertEquals(Liveness.Unknown, LivenessPolicy.judge(StartStampBasis.ProcTicks, 5L, null, null, ProbeResult.Absent))
    }

    @Test
    fun judge_should_CompareStartTicks_When_ThePlatformHasOnePidSpaceAndNoReadableNamespace() {
        fun judge(recordNs: String?, selfNs: String?, probe: ProbeResult) =
            LivenessPolicy.judge(StartStampBasis.ProcTicks, 5L, recordNs, selfNs, probe, onePidSpace = true)

        assertEquals(Liveness.Dead, judge(null, null, ProbeResult.Absent))
        assertEquals(Liveness.Dead, judge(null, null, ProbeResult.Present(6L)), "the pid was reused")
        assertEquals(Liveness.Alive, judge(null, null, ProbeResult.Present(5L)))
        assertEquals(Liveness.Unknown, judge(null, null, ProbeResult.Unreadable))
        // Namespaces that can be read still have to match.
        assertEquals(Liveness.Unknown, judge("pid:[999]", ns, ProbeResult.Absent))
        assertEquals(Liveness.Unknown, judge(null, ns, ProbeResult.Absent))
    }

    @Test
    fun decide_should_NeedTheSameInstall_When_ADeadPidWasJudgedWithoutBothNamespaces() {
        fun verdict(recordNs: String?, selfNs: String?, machineId: String?) = LockRecovery.decide(
            RecordRead(testRecord(pidNs = recordNs, bootId = null).copy(machineId = machineId).encode(), 1),
            RecordingLockFiles(),
            NEVER_ALIVE,
            self.copy(pidNs = selfNs, machineId = "install"),
        )
        val unknown = LockVerdict.OwnerUnknown(UnknownReason.LivenessUnknown)
        for ((recordNs, selfNs) in listOf(null to null, ns to null, null to ns)) {
            assertEquals(unknown, verdict(recordNs, selfNs, machineId = null))
            assertEquals(LockVerdict.ClearedDeadOwner, verdict(recordNs, selfNs, machineId = "install"))
        }
    }

    @Test
    fun decide_should_ReturnClearedDeadOwner_When_PidAbsentInSameNonNullNamespace() {
        assertEquals(LockVerdict.ClearedDeadOwner, absentPidVerdict(recordNs = ns, selfNs = ns))
    }
}
