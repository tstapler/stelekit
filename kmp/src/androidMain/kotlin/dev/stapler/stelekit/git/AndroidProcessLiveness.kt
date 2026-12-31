// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.git

/**
 * Android liveness over raw `/proc/<pid>/stat` ticks; EACCES or a parse failure is Unknown.
 *
 * `/proc/self/ns/pid` is missing on a kernel built without pid namespaces, which stock Android phones use. Every app
 * process is forked from zygote into the same pid space, so there an unreadable namespace must not read as "cannot tell":
 * that left every sync killed mid-run paused until the next reboot. [LockRecovery.decide] still requires the record to
 * come from this install, whose processes share one uid and so are always visible in `/proc` while they live.
 */
class AndroidProcessLiveness(
    private val selfPidNs: String? = ProcfsProbe.selfPidNamespace(),
) : ProcessLiveness {
    override fun probe(pid: Long, startTicks: Long?, pidNs: String?, host: String): Liveness =
        LivenessPolicy.judge(StartStampBasis.ProcTicks, startTicks, pidNs, selfPidNs, ProcfsProbe.probe(pid), onePidSpace = true)

    companion object {
        /** The app-private shadow directory is single-host, so the host is a constant. */
        const val HOST = "android"

        fun selfStartTicks(): Long? = ProcfsProbe.selfStartTicks()

        fun selfPidNamespace(): String? = ProcfsProbe.selfPidNamespace()

        /** `boot_id` where readable (denied on some Android 8.x), else the caller-supplied `Settings.Global.BOOT_COUNT`, else null. */
        fun bootId(bootCountFallback: () -> String? = { null }): String? = ProcfsProbe.bootId() ?: bootCountFallback()
    }
}
