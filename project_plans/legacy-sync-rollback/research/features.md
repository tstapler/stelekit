# Feature landscape: legacy-sync-rollback

**Date**: 2026-11-26
**Scope**: write-through vs. accept-and-document decision for the rollback scenarios introduced by PR #642's lazy migration.

---

## 1. How `GitSyncScheduleController.setEnabled()` works and what write-through would need to hook into

`setEnabled()` calls `update()` → `updateLocked()` (`GitSyncScheduleController.kt:59-88`). `updateLocked()`:

1. Reads the current resolved config via `store.readResult(key)`.
2. Builds a new `TaskEntry` from the lambda (toggling `enabled`, preserving or setting `overrides`).
3. Calls `store.write(key, entry)`, which serialises to `task_entry_git-sync.<len>.<graphId>` in `Settings`.
4. Re-reads the entry back so callers see what was actually persisted.
5. Calls `applyIfCapable(key, stored)` to push to `BackgroundTaskScheduler` on Android.

Write-through to the legacy keys would have to be injected into step 3 or as a post-step. There is no hook point today: `TaskSettingsStore.write()` is a plain `put()` with no observer API (`TaskSettingsStore.kt:72`). Options:

- Add a `onWritten(key: TaskKey, entry: TaskEntry)` callback to `TaskSettingsStore` (or just to `GitSyncScheduleController`) and implement the mirror write inside `LegacyGitSyncMigration` or a new `LegacyGitSyncWriteBack`.
- Add the mirror write directly in `updateLocked()`, which would require `GitSyncScheduleController` to take a `Settings` reference it currently does not hold.

The `setIntervalMinutes` path in `ScheduledSyncControls` (`GraphContentGitSyncSetup.kt:418-422`) already does a dual-write: it calls both `configRepository.saveConfig(it.copy(pollIntervalMinutes = minutes))` (writes SQLite `poll_interval_minutes`) and `controller.setSchedule()` (writes `TaskSettingsStore`). This is a forward-compatibility dual-write, not a rollback mitigation — the git config is still read by the old app and the seed. Interval write-back for Scenario C is therefore already handled by this existing pattern.

The global `scheduled_sync_enabled` key has no such dual-write path. `setEnabled()` only touches `TaskSettingsStore`.

---

## 2. Aggregation semantics for the global `scheduled_sync_enabled` flag

`SCHEDULED_SYNC_ENABLED_KEY` is a **single boolean** in `Settings` (`platform/Settings.kt:4`). After migration, `TaskSettingsStore` holds **independent per-graph entries**. This creates an aggregation problem for any write-through attempt:

| State after user action | What global flag should be? | Problem |
|---|---|---|
| Graph A disabled, Graph B still enabled | `true`? `false`? | Cannot represent "A off, B on" in one boolean |
| All graphs disabled by user | `false` | Accurate, but old app then disables B too, which may not be what the user intended for a rollback scenario |
| New user, never had the flag, enables sync in new app | Flag was `false` (absent), write-through would set `true` | Accurate for a single-graph user, but only if write-through happens before the user ever rolls back |

There is no lossless aggregation. The two realistic strategies are:

- **OR semantics**: set `SCHEDULED_SYNC_ENABLED_KEY = true` whenever any graph is enabled, `false` only when all are disabled. On rollback, the old app turns on sync for every graph with a remote (reproducing the old all-or-nothing behaviour), not just the ones the user currently has enabled. For a single-graph user this is usually correct.
- **AND semantics**: set `false` as soon as any graph is disabled. Overly conservative; silently disables rollback sync for graphs the user intentionally left enabled.

Neither semantics is correct in the multi-graph case. For the single-graph majority the OR semantics is closest to what the user expects, but it still fails Scenario A (re-enables sync after a user explicitly disabled it).

`poll_interval_minutes` does not have this problem: it is per-graph in SQLite, and `setIntervalMinutes` already dual-writes it (see section 1). Scenario C is handled.

---

## 3. Existing write-through patterns in this codebase

There are none for `SCHEDULED_SYNC_ENABLED_KEY`. The deliberate policy is the opposite. Two tests explicitly assert the legacy flag is never modified:

- `TaskSettingsStoreMigrationTest.read_should_leaveLegacyKeysUnchanged_When_MigrationRuns` (`TaskSettingsStoreMigrationTest.kt:111-119`): after migrating and then calling `store.write(g1, TaskEntry(false, null))`, every key present before migration must still have its pre-migration value. The comment is `"legacy key $key must stay for rollback (REQ-9)"`. The test also asserts `settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false) == true` even after the user disables sync.

- `ScheduledSyncControlsApplyTest.setEnabledFalse_should_PersistDisabledToTheGraphStoreEntry_AndLeaveLegacyFlagAlone` (`ScheduledSyncControlsApplyTest.kt:52-71`): full wired fixture test. After toggling the UI switch to off, it asserts `assertTrue(settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false), "the legacy flag is not rewritten")`.

- `GitSyncScheduleControllerTest.ensureMigrated_should_SeedFromLegacyFlagRemoteAndInterval_When_NoEntryExists` (`GitSyncScheduleControllerTest.kt:89-99`): explicitly asserts `assertEquals(true, settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false), "legacy flag untouched")` after migration.

The `setIntervalMinutes` dual-write (section 1) is the only existing example of a mirroring write, and it goes to `git_config.poll_interval_minutes` (SQLite), not to the global `scheduled_sync_enabled` boolean. There is no precedent for mirroring enabled/disabled state back to a legacy key.

---

## 4. Edge cases for each rollback scenario

### Scenario A — User migrates (sync enabled), disables in new app, rolls back

1. Migration runs: `task_entry_git-sync._graphId_` = `v1|1|-`, `task_migrated_git-sync._graphId_` = `"1"`. `SCHEDULED_SYNC_ENABLED_KEY` = `true` (untouched per REQ-9).
2. User disables: `task_entry_git-sync._graphId_` = `v1|0|-`. Legacy flag still `true`.
3. Rollback: old app reads `SCHEDULED_SYNC_ENABLED_KEY = true` → sync re-enables. User surprise is high because the disable was intentional.

Edge case within A: if the user disabled sync and then changed the interval, `poll_interval_minutes` holds the new value (because of the existing dual-write). On rollback the old app would use the new interval, which is the least surprising behaviour.

### Scenario B — New user, enabled sync in new app, rolls back

1. No legacy flag existed. New app writes `task_entry_*` = `v1|1|O|<interval>,<jitter>|<constraints>` and `task_migrated_*` = `"1"`.
2. Rollback: old app reads `SCHEDULED_SYNC_ENABLED_KEY` = `false` (never set). Sync is silently disabled. WorkManager jobs are never enqueued.
3. The user has no indication anything was lost; the old app's Settings screen shows the toggle off.

Edge case: if the user set a custom interval before rolling back, `poll_interval_minutes` in SQLite holds that value (dual-write), so when they re-enable in the old app manually they get the interval they configured — but they still have to manually re-enable.

### Scenario C — User changes interval, rolls back

This scenario is handled. `setIntervalMinutes` in `ScheduledSyncControls` (`GraphContentGitSyncSetup.kt:418-422`) already dual-writes: `configRepository.saveConfig(it.copy(pollIntervalMinutes = minutes))` and `controller.setSchedule(...)`. On rollback the old app reads `poll_interval_minutes` from SQLite and gets the user's chosen value. No action needed here.

### Additional edge case — rollback then upgrade again

After rollback, neither the `task_entry_*` key nor the `task_migrated_*` key is touched by the old app. On upgrade again, `loadEntry()` (`TaskSettingsStore.kt:126-141`) checks: if `raw.isNotEmpty()` (entry exists), it returns that entry without looking at the marker. So the state before rollback (possibly `enabled=false` from the user's deliberate disable) is restored from the entry, not from the stale legacy flag. The marker is irrelevant when an entry exists.

If Scenario B rollback happened and the user re-enables in the old app (`SCHEDULED_SYNC_ENABLED_KEY` set back to `true`), the upgrade path re-seeds only if no entry AND no marker exist. After the original migration run, both the entry and the marker exist in `Settings`, so the seed is not called again. The old app's re-enable would not propagate to the new app's per-graph entry automatically on the next upgrade; the user would see the `task_entry_*` with its pre-rollback `enabled=true` value and sync would be on — coincidentally correct in this sub-path.

---

## 5. Migration marker interaction with rollback

The marker key `task_migrated_git-sync.<len>.<graphId>` (encoded by `TaskSettingsKeys.migrated(key)`, `TaskConfigCodec.kt:14`) serves as a "this graph has been through the seed path once" flag. It has two purposes:

1. **Idempotency guard**: prevents re-seeding if the entry is later deleted (e.g., tombstone supersede).
2. **"Nothing to migrate" record**: written even when `seed()` returns `null` (graph has no remote), so a "no remote" graph is never retried on every read.

Rollback interaction:

- The old app does not read or write `task_migrated_*` keys.
- If a user rolls back (old app runs, legacy flag is read), then upgrades again, the new app finds the marker → skips the seed → reads whatever is in `task_entry_*`. If the entry exists (all migration paths write one), the marker is not consulted at all (`loadEntry()` checks the entry first, `TaskSettingsStore.kt:129`). The marker only protects the "entry absent" case.
- The critical implication: the marker does NOT prevent rollback sync surprises because the old app bypasses the marker entirely — it never reads it.
- The marker DOES prevent a second migration run when the user upgrades after rolling back. On upgrade-after-rollback, the existing entry is used directly, so whatever the user's new-app state was before rollback is restored, not the potentially-modified legacy flag value. This is the correct behaviour for Scenario A's upgrade-after-rollback path, but it still does not fix the rollback window itself.

---

## Decision inputs summary

| Factor | Write-through | Accept and document |
|---|---|---|
| Feasibility | Requires new callback in `TaskSettingsStore` or `GitSyncScheduleController`; `SCHEDULED_SYNC_ENABLED_KEY` aggregation is unsolvable for multi-graph | No code change; existing REQ-9 tests continue to pass |
| Scenario A (re-enable surprise) | Write `false` to global flag when last/only graph is disabled; racy for multi-graph | Document as known limitation; rollback + re-enable is a manual step |
| Scenario B (new user sync lost) | Write `true` on enable (single-graph: correct); no hook exists for new-graph first-enable path | Document; user must manually re-enable after rollback |
| Scenario C (interval drift) | Already handled by existing dual-write | No action needed |
| Test impact | Would need to invert REQ-9 assertions in three tests | No test changes |
| Rollback window duration | Typically one release cycle (< 2 weeks) before most users are forward again | Acceptable if documented in release notes |
| Multi-graph correctness | Unsolvable with one global boolean | Limitation is bounded: multi-graph users are a minority; single-graph rollback is clean if OR semantics used |
