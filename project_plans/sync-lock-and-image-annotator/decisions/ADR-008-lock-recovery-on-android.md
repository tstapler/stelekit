# ADR-008: Lock recovery that works on a real phone

**Status**: Proposed (amends ADR-001 decision 12; everything not named here stands)
**Date**: 2026-12-31
**Project**: sync-lock-and-image-annotator (Epic 1)

## Context

Field report, Android, 2026-12-31: sync regularly stops on "Sync paused", details "Lock owner unknown, try 1 of 2". That text is only shown for an `OwnerUnknown` verdict: an owner record that could not be judged, or (less likely) one that could not be written. The phone's `lock verdict=` log line, which names the reason, has not been read yet, so defect 1 is the best explanation and not a confirmed one. Background fetches kept working, because the closed-app path takes the gate without claiming (it claims only before a network retry).

Three defects, found by reading the code and reproduced with failing tests (`AndroidKilledSyncRecoveryTest`), and a fourth found in review (`GitSyncCancelBoundaryTest`):

1. **A killed sync could never be proven dead before the next reboot.** ADR-001 calls an absent pid `Dead` only when both `readlink /proc/self/ns/pid` values are readable and equal. A kernel built without `CONFIG_PID_NS` has no such link (`pid_namespaces(7)`: the option is required), and stock Android kernels are reported to leave it out (not read on the owner's phone; `KilledSyncOnDeviceTest` logs it). There `pidNs` is null on both sides, the verdict is `OwnerUnknown(LivenessUnknown)`, and it stays that until `boot_id` changes. This was the open item 3 of `implementation/owner-verification-E1.md`, which predicted the amber state. It needs no git lock at all: the record alone is enough, so a kill anywhere in a sync, including the long network part, pauses every later one.
2. **Two states never cleared, however long one waited**: a lock with no record (a kill during the closed-app fetch), and a dead owner's lock newer than its last heartbeat plus 10 s (the phone sleeps, wakes, git takes a lock, and the app is killed before the next beat).
3. **"Remove lock file" refused the second of those forever**, with a message that asks the user to wait.
4. **Closing the graph released the gate while git still ran.** `SyncSingleFlight` waited for an abandoned commit or merge only while its job was `isActive`, on a scope that closing the graph cancels. The lease, the record and the registry entry were dropped at once and the blocking JGit call ran on. That failed closed before; with decision 3 it would let a claim delete a live lock.

Why it is frequent: Android kills or freezes background processes as a matter of course, and every sync spans seconds of network. A kill during a sync is normal operation, so recovery has to be the ordinary path, not the exception.

## Decision

1. **Android has one pid space.** Every app process is forked from zygote into the initial pid namespace. `LivenessPolicy.judge` takes `onePidSpace`; `AndroidProcessLiveness` passes true, so two unreadable namespaces no longer mean "cannot tell". Desktop Linux keeps the strict rule (sandboxed app beside a host CLI). Two readable namespaces still have to match.
2. **The machine must then be proven.** `decide` accepts `Dead` without two readable namespaces only when the record's `machineId` equals ours. On Android that is one install, therefore one uid, whose live processes are always visible to each other in `/proc` (`hidepid` hides other uids only). Another phone syncing the same shared folder has another `machineId` and stays `DifferentHost`.
3. **An app-private repository that nobody has touched for two minutes is abandoned.** `LockFiles.externalGitPossible` is false only for a git directory under `filesDir`. There no terminal, IDE or other device can write; the app has one process; and every long operation of that process holds the gate the claimer already holds. So when the owner cannot be judged (no record, torn record, unknown liveness, a lock outside the dead owner's window) and the record and every allow-listed lock have been idle for `PRIVATE_STALE_MS` (120 s, 24 missed heartbeats), the claim takes the recovery lock, judges again, re-stats each lock, deletes, and reports `ClearedAbandoned`. The value sits inside the automatic retry budget (30 s + 120 s), so a pause clears itself; `PausedRetryPolicyTest` pins that. `OwnerAlive` and a registered run are never overridden, whatever their age. This leans on the gate being held until a git call really returns, so defect 4 is fixed with it: the lease now waits for `isCompleted`, outside the service scope's cancellation.
4. **A folder others can write to still fails closed** for those states: an idle `index.lock` there can be a terminal `git commit` waiting on its editor. Sync shows "Sync paused", then "Couldn't sync", with "Remove lock file...", which now accepts a dead owner's odd lock after the same 30 idle minutes as every other unproven one instead of never.
5. **Before anything is staged** `sync` and `commitLocalChanges` check `repositoryHealth`, as before; a claim that deleted something checks it at once. This matters more now that recovery is automatic: JGit writes `MERGE_HEAD` before it touches the working tree, so a commit after a kill inside the merge would record a merge that drops the remote's changes. The health check refuses it and the user gets "Fix unfinished merge". `KilledMergeRecoveryTest` kills a real process at several points of a real merge to pin this.

## Consequences

- A record left on a phone by an older version is cleared by the first sync after the update: it already carries `machineId` (since #683).
- A kill inside the merge step itself still needs one tap ("Fix unfinished merge"). Aborting it automatically would have to tell a half-applied merge from the user's own edits; not attempted here.
- **Known gap, not caused or fixed here: a graph in a folder reached through the Android folder picker without "All files access" (the mirrored `gitshadow` tree).** The merge commit is made in the mirror first, and only then are the changed files queued and copied to the user's folder. A kill in between leaves a healthy repository and an old folder. The next edit in that folder makes the mirror copy it back, and the sync after that pushes the old text over the remote's change. It was equally possible after a reboot or "Remove lock file". Queueing the paths before the merge and draining the queue before the mirror is refreshed would close it; that needs its own change and tests.
- `KilledSyncOnDeviceTest` runs the production identity, probe and file locking on an emulator, and logs whether the kernel has pid namespaces. A physical phone is still the owner's check (`owner-verification-E1.md`, items 2 and 3).

## Alternatives considered

- **Trust `instanceId` alone on Android** (another instance of a single-process app must be dead): true today, but it would silently break if a component ever declared `android:process`. The pid check costs one read and keeps failing safe.
- **Judge by heartbeat age everywhere**: ADR-001 rejected deletion by age because it deleted live locks. It is acceptable only where no other writer can exist, which is what decision 3 limits it to.
- **Always claim in the closed-app fetch**: its health check after a deletion opens the working tree with an uninitialised file system, which on a mirrored folder reads as "every file was deleted". Decision 3 covers its leftovers without that risk.
- **A foreground service for every sync**, so Android kills less often: a permanent notification for a few seconds of work, and it does not cover force-stop, updates or a dead battery. Recovery is needed regardless.
