# Architecture Research: Legacy Sync Rollback

**Date:** 2026-11-26
**Backlog item:** 1d236ff3-62e6-42b0-a210-58027f17b5e3

---

## 1. Full Data Flow: User Toggle → Scheduler

### Current flow (post-migration)

```
User toggles sync in Settings UI
    → TaskSettingsPanel (ui/components/settings/TaskSettingsPanel.kt)
    → BackgroundTaskSettingsController.edit(key, PanelEdit.Enabled(on))
        → store.serialized { store.write(key, ...) }
        → applyFailed(key, stored)      // Android: scheduler.apply(key, config)
        → onSaved(key)                  // Desktop: notifies PeriodicSyncDriver
```

Separately, `GitSyncScheduleController.setEnabled(graphId, enabled)` is the per-graph API called from other internal call sites (not through the Settings panel):

```
GitSyncScheduleController.setEnabled(graphId, enabled)
    → store.serialized { updateLocked(graphId, change) }
        → store.readResult(key)         // triggers lazy migration on first read
        → store.write(key, newEntry)
        → store.readResult(key)         // read back
        → applyIfCapable(key, config)   // Android only (runsWhenClosed check)
    → returns stored TaskConfig
```

**Where write-through hooks would live:** Neither `TaskSettingsStore` nor `GitSyncScheduleController` can reach legacy keys directly without violating the import constraint. The natural hook points are:

- **`GitSyncScheduleController.updateLocked`** (line 83–88 of `GitSyncScheduleController.kt`): after `store.write` succeeds, before `applyIfCapable`. This is in `git/`, so it may access `Settings` and SQLite. This is the least-invasive injection point.
- **`BackgroundTaskSettingsController.change`** (lines 195–216 of `BackgroundTaskSettingsController.kt`): same pattern — after `store.write` succeeds, calls `onSaved(key)`. The `onSaved` callback could be extended to also fire a `LegacySyncWriter` interface injected at construction. This is in `ui/`, so it can import `git/` types (the import constraint only blocks `jobs.schedule` → `git`, not `ui` → `git`).

The cleanest option is an `onSaved` callback or a dedicated `LegacySyncWriter` fun interface injected into `GitSyncScheduleController`. `GitSyncScheduleController` already imports `Settings` indirectly through `TaskSettingsStore`; it lives in `git/` and can hold a reference to `Settings` directly (no import violation).

---

## 2. Global-Flag Aggregation for `scheduled_sync_enabled`

`scheduled_sync_enabled` is a single global boolean in `Settings`. `TaskSettingsStore` entries are per-graph (`TaskKey = kind + TaskScope(graphId)`). There is no per-graph enabled field in legacy `git_config`.

**Aggregation options when writing back:**

| Rule | Semantics | Rollback reads |
|---|---|---|
| **All-disabled** (`!any { enabled }`) | `false` only when every migrated graph is disabled | Scenario A: user disables one graph → flag stays true → sync re-enables on rollback |
| **Any-enabled** (`any { enabled }`) | `true` when at least one graph is enabled | Same result for one-graph case; for multi-graph, disabling one graph does not change the flag |
| **Last-write wins (per-graph write)** | Write the flag value from the graph that was just changed | Scenario A is fixed for single-graph; with two graphs, disabling G2 while G1 is enabled sets flag false → G1 loses sync on rollback |
| **Never write** (accepted) | Leave flag as-is post-migration | Scenario A is a known gap |

**None of the aggregation rules is correct for the multi-graph case.** The global flag controlled ALL graphs with remotes before migration. There is no sound per-graph projection of a global boolean that preserves both "user disabled this specific graph" and "user left other graphs enabled" simultaneously.

The closest correct semantics for rollback is: `scheduled_sync_enabled = any migrated graph currently has sync enabled`. This avoids false-positive background traffic (Scenario A single-graph) but cannot prevent it in the multi-graph case where the user disables some but not all graphs.

For `poll_interval_minutes` (per-graph SQLite), write-through is architecturally clean: `GitSyncScheduleController` already has access to the graph's DB through `GitLegacyConfigSource` or a sibling `GitConfigRepository` reference. Writing back the interval on a schedule change requires a write path into `git_config`, which requires a `RestrictedDatabaseQueries` or `DatabaseWriteActor` reference — adding write coupling that did not exist before.

---

## 3. Seam/Adapter Pattern Without Import-Direction Violation

The `jobs.schedule` import-direction constraint (`JobsScheduleImportDirectionTest`, ADR-001) forbids `jobs.schedule.*` files from importing `git`, `ui`, `db`, or `merge`. The constraint is one-directional: `git/` files may freely import `jobs.schedule` (they already do — `GitSyncScheduleController` imports nine `jobs.schedule` types).

**Write-through without violation:** Define a `LegacySyncWriteback` fun interface in `git/` (not in `jobs.schedule`):

```kotlin
// git/LegacySyncWriteback.kt
fun interface LegacySyncWriteback {
    suspend fun onSyncSettingChanged(graphId: String, enabled: Boolean, intervalMinutes: Int)
}
```

Inject it into `GitSyncScheduleController`:

```kotlin
class GitSyncScheduleController(
    private val store: TaskSettingsStore,
    private val scheduler: BackgroundTaskScheduler,
    private val writeback: LegacySyncWriteback = LegacySyncWriteback { _, _, _ -> }, // no-op default
)
```

The implementation lives in `git/` and writes `Settings.putBoolean(SCHEDULED_SYNC_ENABLED_KEY, ...)` and optionally updates `poll_interval_minutes` via `DatabaseWriteActor`. No `jobs.schedule` file imports `git`. The composition root wires the implementation.

This matches the existing `LegacyConfigSeed` / `GitLegacyConfigSource` pattern exactly (a fun interface in `jobs.schedule` for reads, implemented in `git/` for writes). The write direction uses the same seam-inversion.

The `BackgroundTaskSettingsController.onSaved` callback (already present, line 66 of `BackgroundTaskSettingsController.kt`) is a second composition point: the `ui/` class can receive a `(TaskKey) -> Unit` that, for `git-sync` keys, delegates to `GitSyncScheduleController` or the `LegacySyncWriteback` implementation.

---

## 4. Documentation-Only Path: What the ADR Should Cover

If write-through is not chosen, the ADR should address:

1. **The three failure scenarios** (Scenario A is the highest-impact: stale enable flag on rollback; Scenario B: new-graph sync lost on rollback; Scenario C: stale interval — minor).
2. **Why the multi-graph global-flag aggregation has no sound answer**, making write-through a leaky abstraction rather than a fix.
3. **The rollback window is bounded**: the migration marker (`task_migrated_<kind>_<scope>`) prevents re-seeding after upgrade; on the downgraded app, the global flag is what it was at migration time. The gap only matters if the user changes settings between migration and rollback.
4. **Recommended mitigations without write-through**: (a) document in release notes that rollback may re-enable sync; (b) the downgraded app reads the stale flag but the user can disable it again from the old UI; (c) the new app after re-upgrade re-reads `TaskSettingsStore` (the marker prevents re-seeding, so the user's post-migration setting is preserved).
5. **REQ-9 test (`read_should_leaveLegacyKeysUnchanged_When_MigrationRuns`) stays green** as-is; the ADR explicitly ratifies it.

**ADR location:** `project_plans/legacy-sync-rollback/decisions/ADR-001-rollback-policy.md`. This is not part of `project_plans/background-task-scheduling/decisions/` because the scheduling port design (ADR-001 through ADR-006 there) is settled; this is a rollback-window trade-off decision for the migration, not the port design.

---

## 5. EventStorming: Commands and Events

```
Command:  UserDisabledSync(graphId)
  → GitSyncScheduleController.setEnabled(graphId, false)

Event:    SyncDisabledInTaskStore(graphId, timestamp)
  → TaskSettingsStore entry written: enabled=false

[Write-through path only]
Event:    LegacyFlagUpdated(scheduled_sync_enabled=false OR interval=X)
  → Settings.putBoolean(SCHEDULED_SYNC_ENABLED_KEY, false)
  → git_config.poll_interval_minutes written

[No write-through]
Event:    LegacyFlagStale(graphId)
  → scheduled_sync_enabled still = pre-migration value
```

On rollback:

```
Command:  AppRolledBack → old version starts
Event:    TaskStoreIgnored (old code doesn't read TaskSettingsStore)
Event:    LegacyFlagRead(scheduled_sync_enabled=true [stale])
  → Sync re-enabled (Scenario A) — the stale event
```

The **SyncDisabledInTaskStore** event has no corresponding write to the legacy flag in the current design. The gap is exactly this missing event propagation.

---

## 6. Summary Assessment

**Write-through is architecturally feasible** without import violations, using the `LegacySyncWriteback` fun interface pattern already established by `LegacyConfigSeed` / `GitLegacyConfigSource`. The injection point is `GitSyncScheduleController`, which already lives in `git/` and owns all schedule mutations.

**Write-through is semantically unsound for `scheduled_sync_enabled`** in the multi-graph case. The global flag maps to "all graphs" but per-graph intent cannot be faithfully collapsed into it. The best approximation (`any { enabled }`) still produces incorrect rollback behaviour when a user has mixed graph states.

**Write-through for `poll_interval_minutes`** is simpler (per-graph, same DB) but adds write coupling from the scheduling layer back into `git_config`, which previously only flowed one way (reads at migration time, never writes post-migration).

**Documentation path is the lower-risk option** when: (a) the rollback window is short (one release), (b) the user population with multiple graphs and mixed sync states is small, and (c) the team can communicate the limitation. The ADR should explicitly name Scenario A as accepted with rationale.

**Recommendation for ADR:** Accept the documentation path, but add a **rollback recovery note** to the new-app: on first open after re-upgrade, if `TaskSettingsStore` has a marker but the entry is "disabled" and the user has since changed the UI, offer a one-time prompt. This keeps the migration architecture clean while giving users a path to recover.
