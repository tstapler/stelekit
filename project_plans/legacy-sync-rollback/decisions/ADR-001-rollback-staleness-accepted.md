# ADR-001: Rollback Staleness Accepted — Legacy `scheduled_sync_enabled` Not Written Back

**Status**: Accepted
**Date**: 2026-11-26
**Cross-reference**: `project_plans/background-task-scheduling/decisions/ADR-003-settings-store-and-legacy-migration.md` Consequences section ("Rollback to the previous build re-reads the untouched global flag")

---

## Context

PR #642 (commit 9656e5e3f6) introduced a lazy migration: on the first read of `TaskSettingsStore`
for a graph, `LegacyGitSyncMigration` seeds the new per-graph entry from:

- `scheduled_sync_enabled` — the global `Settings` boolean (`PlatformSettings`: EncryptedSharedPreferences on Android with a
  plain-prefs fallback, `Properties` on desktop)
- `git_config.poll_interval_minutes` — per-graph SQLite value

By design (REQ-9, enforced by `TaskSettingsStoreMigrationTest.read_should_leaveLegacyKeysUnchanged_When_MigrationRuns`),
the legacy flag `scheduled_sync_enabled` is never modified after migration. Post-migration, only
`TaskSettingsStore` is updated when the user changes sync settings. `poll_interval_minutes` is the
exception: the UI still dual-writes it to SQLite (Scenario C), and ADR-003 keeps it only "for one
release (rollback)", so rollback support is bounded to that release.

Three rollback scenarios exist where the legacy key may no longer reflect the user's current intent:

| Scenario | Pre-migration | User changes (new app) | Rollback reads | Severity |
|---|---|---|---|---|
| A — Disable after migrate | `scheduled_sync_enabled=true`, interval=30 | Disables sync for graph G (the legacy flag is global, so rollback re-enables every graph with a remote) | `true` → sync re-enables (old-build behaviour INFERRED) | HIGH |
| B — New graph, new app | Key absent (never set) | Enables sync via new settings UI | Key absent → sync disabled (old-build behaviour INFERRED) | MEDIUM |
| C — Interval change | interval=30 | Changes to 60 min | interval=30 restored | LOW (mitigated on the settings-UI path only — see below) |

**Scenario C is already mitigated** on the settings-UI path: the `setIntervalMinutes` handler in
`ui/GraphContentGitSyncSetup.kt` saves `poll_interval_minutes` to SQLite (`git_config` via
`SqlDelightGitConfigRepository`) and also calls `controller.setSchedule` (`TaskSettingsStore`). The
dual-write lives in the UI wiring, not in `GitSyncScheduleController`; any other caller of the
controller does not get it. The rolled-
back app reads the SQLite value directly, so the interval is current. Only the enable/disable state
diverges.

---

## Decision

**Accept the rollback staleness for `scheduled_sync_enabled`.** Do not add write-through from
`GitSyncScheduleController` (or any path) back to the legacy key.

---

## Rationale

### Why write-through is not chosen

**1. No aggregation rule is correct for the multi-graph case; the best one is only partial.**

`scheduled_sync_enabled` is a single global boolean; `TaskSettingsStore` stores per-graph entries
(`TaskKey(kind, TaskScope(graphId))`). The two data models are fundamentally incompatible:

| Aggregation rule | Semantics | Multi-graph failure mode |
|---|---|---|
| `any { enabled }` | true if at least one graph has sync on | Disabling G1 while G2 is on leaves flag `true`; rollback re-enables G1 |
| `!any { enabled }` (all-off) | false only when ALL graphs are off | Enabling one graph resets flag to `true`, losing all-off state |
| Last-write wins | Flag reflects last-changed graph | Disabling G2 while G1 is on sets flag `false`; rollback loses G1 |

The rollback-faithful rule is `any { enabled }`, because the old app applied one flag to every graph
with a remote. It would fix the single-graph and all-disabled cases of Scenario A (the simplest ones).
It cannot express mixed state: a user with two graphs who disables only one still gets both
re-enabled on rollback, exactly as today. So write-through would be a partial fix, not a harmful
one. This decision therefore knowingly accepts a privacy exposure that a partial fix could shrink,
in exchange for avoiding the added code, the atomicity gap (reason 2)
for an event we believe is uncommon but have no data on. Only reasons 1 and 2 bear on Scenario A;
reasons 3-5 are supporting context. (The
`!any` row's failure is a lost all-off state, not a rollback failure.)

**2. Partial-write atomicity gap.**

`GitSyncScheduleController.update` runs `updateLocked` inside `TaskSettingsStore.serialized` (an
`editLock` Mutex), which orders writers but does not make two `Settings` puts atomic: the entry
write and a legacy-flag write would be separate calls on the same backend. A process kill (Android OOM, cold WorkManager teardown) between the new-store write and the
legacy-key write leaves the two out of step. The existing interval dual-write in the UI wiring has
the same gap (SQLite, then store, no transaction); it is tolerable there because a stale interval
is low severity, whereas a stale enable flag is the HIGH case, so a flag write-through adds a new
way for the two keys to disagree on the field that matters most (a lost write only returns it to
the stale state this ADR already accepts, so this is a cost, not a regression).

**3. The REQ-9 test did not guard the controller path (now closed).**

`read_should_leaveLegacyKeysUnchanged_When_MigrationRuns` calls `s.write(g1, ...)` directly on
`TaskSettingsStore`, bypassing `GitSyncScheduleController`. Write-through added in the controller
would break the REQ-9 invariant in production while the test stays green. The new controller-path
test closes that gap; this reason is about the invariant's intent (legacy keys stay untouched so
rollback restores the pre-upgrade state), not a coverage gap.

**4. Write-through for `poll_interval_minutes` adds DB coupling that did not exist before.**

The git migration seed (`git/LegacyGitSyncMigration`) reads `poll_interval_minutes` once and never
writes it. Adding a write path from `GitSyncScheduleController` back to
`git_config.poll_interval_minutes` would require `GitSyncScheduleController` to depend on
`GitConfigRepository`, widening its interface for the sole purpose of maintaining a deprecated key.
This coupling is additionally moot because Scenario C is already handled by the existing dual-write
in the UI `setIntervalMinutes` handler (the SQLite write is unconditional; the store write happens
only when `minutes > 0`). The new controller-path test covers the controller only, not a
write-through added in another caller such as the UI.

**5. The project's own prior decision: migrate once, keep the old keys untouched (supporting).**

ADR-003 (`project_plans/background-task-scheduling/decisions/ADR-003-settings-store-and-legacy-migration.md`,
Decision and Consequences) already fixed that legacy keys are retained unmodified for rollback and that
rollback "re-reads the untouched global flag". Write-through would reverse that owner decision from #642,
and this ADR has no new evidence that justifies reversing it. This reason cites only that in-repo
decision; no external industry practice is claimed (an earlier draft's "industry norm" was unsourced
and is withdrawn).

**Scope of the reasons.** Reasons 1 and 2 are the substantive objections to a write-through for Scenario A.
Reasons 3 (the invariant's intent) and 4 (poll interval, Scenario C) support the decision but do not by
themselves rule out an enable-flag write-through. Reason 5 is a consistency argument, not a technical one.

---

## Consequences

### Accepted risks

The item owner, not this PR, must confirm this acceptance; merging the PR records it.

This is an owner-level risk acceptance, not a proof that write-through is impossible: a controller-level
`any{enabled}` write on disable would cover the single-graph and all-disabled cases (reason 1), at the cost
of reversing the #642 owner decision. The reasons above weigh that cost against a rare, bounded rollback.

**Scenario A (HIGH):** A user who had sync enabled before migration, disables it in the new app,
and rolls back will find sync re-enabled. On Android, WorkManager would (INFERRED; the old build is not in this repo) re-enqueue a `PeriodicWorkRequest`
at the legacy interval, causing background network activity the user explicitly disabled. Severity is HIGH
because of the privacy case, yet no user notice ships: the decision accepts it because rollback is
rare, the user can re-disable after noticing (no notice tells them to; pushes already made are not
undone), and the exposure window is the span between upgrade and rollback (plan.md Unresolved
Questions). We have no data on rollback frequency; "rare" is an assumption. In the
worst case — a user who disabled sync for privacy reasons — the rolled-back app may push notes to
a remote the user intended to stop syncing to.

This risk is bounded by:
- The rollback window: the gap only matters if the user changes settings between upgrade and rollback.
- The disable action: on rollback, the user can re-disable sync from the old app's settings UI
  (INFERRED; the old build is not in this repo).
- The re-upgrade path: after re-upgrading, the migration marker is permanent; the user's
  post-migration setting (`TaskSettingsStore` entry) is preserved, and `LegacyGitSyncMigration`
  is never called again for that graph. The stale legacy key does not propagate back.

**Also not covered by the table (same class of staleness):**
- A graph with no remote or a zero interval at migration gets no entry (`LegacyGitSyncMigration`
  returns null) and the legacy flag is untouched, so rollback behaves for it as before the upgrade.
- Multiple graphs (INFERRED for all old-build behaviour in this list): the old single flag re-enables every graph with a remote and a non-zero interval, including ones the
  new app left disabled.
- Removed (tombstoned) graphs: the rolled-back app sees the flag and the SQLite config again.
- Scenario B's "key absent" holds for a fresh install; a user whose flag was `false` and who enables
  sync in the new app sees the same outcome (still `false`, sync off after rollback).
- Re-upgrade after rollback: the per-graph migration marker means the new store wins, so any change
  the user made in the old app after rolling back is lost.

**Scenario B (MEDIUM):** A user who enabled sync only in the new app (no legacy key) and rolls
back will find sync silently disabled. The user must re-enable it after rolling back. The
re-upgrade preserves their new-app setting.

**Scenario C (LOW): Mitigated on the settings-UI path only.** Interval changes made through
`setIntervalMinutes` are preserved on rollback because it dual-writes. Other callers of
`controller.setSchedule`, and graphs with no `git_config` row, are not covered. Accepted as LOW.

### Mitigations included in this decision

1. **Traceability comments**: `LegacyGitSyncMigration.kt` and
   `TaskSettingsStoreMigrationTest.kt` receive a cross-reference to ADR-003 Consequences and legacy-sync-rollback ADR-001 (a KDoc
   sentence and the test's assertion message) so the design intent is discoverable from both the implementation and the test without
   requiring readers to find this ADR independently.

2. **AC-6 test coverage**: A new test method in `GitSyncScheduleControllerTest` asserts that
   `scheduled_sync_enabled` is unchanged after `setEnabled("g1", false)` is called via the
   controller path — explicitly covering the `setEnabled` callsite that the REQ-9 test does not exercise. It does not cover
   other controller mutators (`setSchedule`, network settings) or the UI path.

### Not included (out of scope for this decision)

**Optional UX mitigation (from ux.md Option 2):** A one-shot upgrade notice in the git sync
settings panel ("Git sync settings migrated — verify per-graph settings") would prime users to
check their settings after upgrading and reduce Scenario A surprise. This was considered but is
not part of this ADR's deliverables. It is recorded as a follow-up opportunity in
`project_plans/legacy-sync-rollback/implementation/plan.md` Story 2.1.2 (optional).

---

## Acceptance Criteria Disposition

| AC | Status | Notes |
|---|---|---|
| AC-1: ADR documents chosen policy | Met | This document |
| AC-2: Scenario A fixed or accepted | Met (accepted) | Rationale above; five reasons recorded (1-2 bear directly on Scenario A) |
| AC-3: REQ-9 test passes or updated | Met (passes; only its failure message changed) | Assertion logic unchanged; existing test correctly asserts original design intent |
| AC-4: Global-flag aggregation defined | N/A | Write-through not chosen; no aggregation rule implemented |
| AC-5: No new import-direction violations | Met | No new code in `jobs.schedule` |
| AC-6: At least one new/updated test | Met | New test in `GitSyncScheduleControllerTest` asserting legacy key unchanged via controller path |
