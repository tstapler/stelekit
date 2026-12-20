# Requirements: Legacy Sync Rollback Behaviour

**Item:** Follow-up to #642 (commit 9656e5e3f6) — Legacy `scheduled_sync_enabled` /
`poll_interval_minutes` keys are never modified after the lazy migration, so rolling
the app back reads values that may no longer match what the user set post-migration.

**Backlog ID:** 1d236ff3-62e6-42b0-a210-58027f17b5e3

---

## Problem Statement

PR #642 introduced a lazy migration: on the first read of `TaskSettingsStore` for a
graph, `LegacyGitSyncMigration` seeds the new per-graph `TaskSettingsStore` entry from:

- the global `Settings` boolean `scheduled_sync_enabled`
- the graph's `git_config.poll_interval_minutes` (SQLite, per-graph)

By design (REQ-9, enforced by the test `read_should_leaveLegacyKeysUnchanged_When_MigrationRuns`),
those legacy keys are **never written** after migration. The rationale at the time was
rollback safety: if the user rolls back the app, the old version can still read the
original legacy values and schedule sync correctly.

**The gap:** After migration, user changes are stored only in the new `TaskSettingsStore`
entries. If the user then disables (or reconfigures) sync and later rolls back, the rolled-
back app reads the stale pre-migration legacy values rather than the user's current intent.

### Concrete failure scenarios

| Scenario | Pre-migration | User changes (new app) | Rollback reads | User impact |
|---|---|---|---|---|
| A — Disable after migrate | `scheduled_sync_enabled=true`, interval=30 | Disables sync for graph G | `scheduled_sync_enabled=true` → sync re-enables | Unexpected background network traffic |
| B — New graph, new app | Key absent (never set) | Enables sync via new settings UI | Key absent → sync disabled | Sync silently lost |
| C — Interval change | interval=30 | Changes to 60 min | interval=30 → old cadence restored | Minor, stale cadence |

Scenario A is the highest-impact case: a user who explicitly disabled sync finds it
re-enabled after rollback.

---

## Constraints (from existing design)

- `scheduled_sync_enabled` is a **global** boolean flag; `TaskSettingsStore` entries are
  **per-graph** (`TaskKey` = kind + `TaskScope(graphId)`). There is no per-graph enabled
  field in the legacy `git_config` table.
- `poll_interval_minutes` lives in the SQLite database, per-graph. Writing it back from
  `GitSyncScheduleController` (which only knows `TaskSettingsStore`) would add cross-layer
  DB coupling that did not exist before.
- The `jobs.schedule` package must not import `git`, `ui`, `db`, or `merge`
  (`JobsScheduleImportDirectionTest`).
- The lazy-migration architecture is correct: `SeedUnavailable` is never recorded as "off".
  Any write-through must not break this.

---

## Acceptance Criteria

**AC-1 (Decision recorded):** An ADR in `project_plans/legacy-sync-rollback/decisions/`
documents the chosen rollback policy (write-through or accepted) with explicit rationale,
covering each of the three failure scenarios above.

**AC-2 (Highest-impact scenario addressed):** Scenario A — a user who disables git sync
in the new app and then rolls back — either (a) finds sync still disabled (write-through
path), or (b) has the behaviour explicitly documented and accepted in the ADR with a
rationale that the owner can review.

**AC-3 (No regression to migration correctness):** If write-through is chosen,
`read_should_leaveLegacyKeysUnchanged_When_MigrationRuns` is updated or replaced so the
new invariant is stated. If documentation-only is chosen, the existing test must still
pass (the REQ-9 comment stays accurate).

**AC-4 (Global-flag aggregation defined):** If write-through for `scheduled_sync_enabled`
is chosen, the aggregation rule (e.g., "true if any migrated graph has sync enabled") is
stated in the ADR and enforced in a test.

**AC-5 (No new import-direction violations):** Any write-through code must not make
`jobs.schedule` import `git`, `db`, or `merge`. The write-through hook, if added, lives
in `git/` or at a composition root, not inside `TaskSettingsStore`.

**AC-6 (Test coverage):** The chosen path has at least one new or updated test asserting
the rollback-reads-current-intent property (write-through) or the rollback-reads-original-
values property (accepted), depending on the decision.
