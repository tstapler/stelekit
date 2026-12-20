# ADR-001: Rollback Staleness Accepted — Legacy `scheduled_sync_enabled` Not Written Back

**Status**: Accepted
**Date**: 2026-11-26
**Cross-reference**: `project_plans/background-task-scheduling/decisions/ADR-003-settings-store-and-legacy-migration.md` Consequences section ("Rollback to the previous build re-reads the untouched global flag")

---

## Context

PR #642 (commit 9656e5e3f6) introduced a lazy migration: on the first read of `TaskSettingsStore`
for a graph, `LegacyGitSyncMigration` seeds the new per-graph entry from:

- `scheduled_sync_enabled` — the global `Settings` boolean (EncryptedSharedPreferences)
- `git_config.poll_interval_minutes` — per-graph SQLite value

By design (REQ-9, enforced by `TaskSettingsStoreMigrationTest.read_should_leaveLegacyKeysUnchanged_When_MigrationRuns`),
legacy keys are never modified after migration. Post-migration, only `TaskSettingsStore` is updated
when the user changes sync settings.

Three rollback scenarios exist where the legacy key may no longer reflect the user's current intent:

| Scenario | Pre-migration | User changes (new app) | Rollback reads | Severity |
|---|---|---|---|---|
| A — Disable after migrate | `scheduled_sync_enabled=true`, interval=30 | Disables sync for graph G | `true` → sync re-enables | HIGH |
| B — New graph, new app | Key absent (never set) | Enables sync via new settings UI | Key absent → sync disabled | MEDIUM |
| C — Interval change | interval=30 | Changes to 60 min | interval=30 restored | LOW (already mitigated — see below) |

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

**1. No sound aggregation rule exists for the multi-graph case.**

`scheduled_sync_enabled` is a single global boolean; `TaskSettingsStore` stores per-graph entries
(`TaskKey(kind, TaskScope(graphId))`). The two data models are fundamentally incompatible:

| Aggregation rule | Semantics | Multi-graph failure mode |
|---|---|---|
| `any { enabled }` | true if at least one graph has sync on | Disabling G1 while G2 is on leaves flag `true`; rollback re-enables G1 |
| `!any { enabled }` (all-off) | false only when ALL graphs are off | Enabling one graph resets flag to `true`, losing all-off state |
| Last-write wins | Flag reflects last-changed graph | Disabling G2 while G1 is on sets flag `false`; rollback loses G1 |

None of these is correct in the general case. Any write-through rule silently produces wrong
rollback behaviour for some user, without telling them.

The closest-to-correct rule — `any { enabled }` — still fails Scenario A for a user with two
graphs who disables only one: the flag stays `true`, the rolled-back app sees `true`, and both
graphs re-enable. Write-through would make Scenario A worse in that case, not better.

**2. Partial-write atomicity gap.**

`updateLocked` in `GitSyncScheduleController` serializes writes via a `Mutex` over
`TaskSettingsStore`, but there is no cross-store transaction between EncryptedSharedPreferences and
SQLite. A process kill (Android OOM, cold WorkManager teardown) between the new-store write and the
legacy-key write leaves an inconsistent state — the same failure mode REQ-9 was designed to prevent
in the original direction.

**3. REQ-9 test silently fails to guard write-through.**

`read_should_leaveLegacyKeysUnchanged_When_MigrationRuns` calls `s.write(g1, ...)` directly on
`TaskSettingsStore`, bypassing `GitSyncScheduleController`. Write-through added in the controller
would break the REQ-9 invariant in production while the test stays green. Fixing the test would
require asserting the aggregated state, but (see §1) no sound aggregation exists.

**4. Write-through for `poll_interval_minutes` adds DB coupling that did not exist before.**

The scheduling layer (`jobs.schedule`) currently reads `poll_interval_minutes` once (at migration
time) and never writes it. Adding a write path from `GitSyncScheduleController` back to
`git_config.poll_interval_minutes` would require `GitSyncScheduleController` to depend on
`GitConfigRepository`, widening its interface for the sole purpose of maintaining a deprecated key.
This coupling is additionally moot because Scenario C is already handled by the existing dual-write
in `setIntervalMinutes`.

**5. Industry norm: migrate once, document rollback.**

Settings migrations are conventionally one-way (migrate once, keep the old keys). This is a general
observation from the research notes (`research/features.md`), not a surveyed claim; the decision
rests on reasons 1-4.

---

## Consequences

### Accepted risks

**Scenario A (HIGH):** A user who had sync enabled before migration, disables it in the new app,
and rolls back will find sync re-enabled. On Android, WorkManager re-enqueues a `PeriodicWorkRequest`
at the legacy interval, causing background network activity the user explicitly disabled. In the
worst case — a user who disabled sync for privacy reasons — the rolled-back app may push notes to
a remote the user intended to stop syncing to.

This risk is bounded by:
- The rollback window: the gap only matters if the user changes settings between upgrade and rollback.
- The disable action: on rollback, the user can re-disable sync from the old app's settings UI.
- The re-upgrade path: after re-upgrading, the migration marker is permanent; the user's
  post-migration setting (`TaskSettingsStore` entry) is preserved, and `LegacyGitSyncMigration`
  is never called again for that graph. The stale legacy key does not propagate back.

**Scenario B (MEDIUM):** A user who enabled sync only in the new app (no legacy key) and rolls
back will find sync silently disabled. The user must re-enable it after rolling back. The
re-upgrade preserves their new-app setting.

**Scenario C (LOW): Already mitigated.** Interval changes are preserved on rollback because
`setIntervalMinutes` dual-writes. No action needed.

### Mitigations included in this decision

1. **Traceability comments**: `LegacyGitSyncMigration.kt` and
   `TaskSettingsStoreMigrationTest.kt` receive a `// See ADR-003 Consequences, legacy-sync-rollback ADR-001`
   comment so the design intent is discoverable from both the implementation and the test without
   requiring readers to find this ADR independently.

2. **AC-6 test coverage**: A new test method in `GitSyncScheduleControllerTest` asserts that
   `scheduled_sync_enabled` is unchanged after `setEnabled("g1", false)` is called via the
   controller path — explicitly covering the callsite that the REQ-9 test currently misses. This
   test documents and asserts the "original-values on rollback" property at the controller level.

### Not included (out of scope for this decision)

**Optional UX mitigation (from ux.md Option 2):** A one-shot upgrade notice in the git sync
settings panel ("Git sync settings migrated — verify per-graph settings") would prime users to
check their settings after upgrading and reduce Scenario A surprise. This was considered but is
not part of this ADR's deliverables. It is recorded as a follow-up opportunity in
`project_plans/legacy-sync-rollback/implementation/plan.md` Story 2.1.1 (optional).

---

## Acceptance Criteria Disposition

| AC | Status | Notes |
|---|---|---|
| AC-1: ADR documents chosen policy | Met | This document |
| AC-2: Scenario A fixed or accepted | Met (accepted) | Rationale above; five reasons against write-through |
| AC-3: REQ-9 test passes or updated | Met (passes unchanged) | Documentation-only path; existing test correctly asserts original design intent |
| AC-4: Global-flag aggregation defined | N/A | Write-through not chosen; no aggregation rule implemented |
| AC-5: No new import-direction violations | Met | No new code in `jobs.schedule` |
| AC-6: At least one new/updated test | Met | New test in `GitSyncScheduleControllerTest` asserting legacy key unchanged via controller path |
