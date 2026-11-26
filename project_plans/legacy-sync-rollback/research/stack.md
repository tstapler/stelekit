# Technology Stack — Legacy Sync Rollback

## Settings Backend on Android

`PlatformSettings` (`kmp/src/androidMain/kotlin/dev/stapler/stelekit/platform/PlatformSettings.android.kt`) uses
**`EncryptedSharedPreferences`** (AES256-SIV key encryption, AES256-GCM value encryption) backed by the Android
Keystore, stored under the name `stelekit_secure_prefs`. On Keystore failure it falls back to plain
`SharedPreferences` named `stelekit_prefs`. Both variants use `prefs.edit().put*().apply()` for async writes.

The `Settings` interface (`platform/Settings.kt`) exposes `getBoolean`/`putBoolean`,
`getString`/`putString`, and `containsKey` — no DataStore, no coroutines at the platform level.

Legacy keys stored directly in this SharedPreferences file:
- `scheduled_sync_enabled` (Boolean) — global flag; constant `SCHEDULED_SYNC_ENABLED_KEY`
- `poll_interval_minutes` is **not** a Settings key; it lives only in the `git_config` SQLite table (see below).

## `git_config` SQLite Table Structure

Defined in `kmp/src/commonMain/sqldelight/dev/stapler/stelekit/db/SteleDatabase.sq` (lines 989–1005):

```sql
CREATE TABLE IF NOT EXISTS git_config (
    graph_id                TEXT NOT NULL PRIMARY KEY,
    repo_root               TEXT NOT NULL,
    wiki_subdir             TEXT NOT NULL DEFAULT '',
    remote_name             TEXT NOT NULL DEFAULT 'origin',
    remote_branch           TEXT NOT NULL DEFAULT 'main',
    auth_type               TEXT NOT NULL DEFAULT 'NONE',
    ssh_key_path            TEXT,
    ssh_key_passphrase_key  TEXT,
    https_token_key         TEXT,
    oauth_token_key         TEXT,
    poll_interval_minutes   INTEGER NOT NULL DEFAULT 5,
    auto_commit             INTEGER NOT NULL DEFAULT 1,
    commit_message_template TEXT NOT NULL DEFAULT 'SteleKit: {date}',
    clone_depth_state       TEXT NOT NULL DEFAULT 'NONE',
    shallow_depth           INTEGER
);
```

The migration reads `poll_interval_minutes` (INTEGER, minutes) and presence of any row for the graph
to determine `hasRemote`. `AndroidGitLegacyConfigSource` opens the graph's SQLite file directly (via
`DriverFactory`) on `Dispatchers.IO` without opening the full DB stack — a cold read.

## `TaskSettingsStore` Data Types and Serialization

`TaskSettingsStore` stores two key families in `Settings` (all as strings):
- **Entry key** (`task_entry_<kind>_<scope>`): encodes `TaskEntry(enabled, overrides?)` via
  `TaskConfigCodec.encodeEntry` → versioned pipe-delimited format `v1|<0/1>|-` (using defaults) or
  `v1|<0/1>|O|<interval>,<jitter>|<net>,<charging>,<battery>`. Tombstone is `v1|T`.
- **Migrated marker** (`task_migrated_<kind>_<scope>`): plain `"1"` to record that the lazy migration ran.
- **Defaults key** (`task_default_<kind>`): `v1|<interval>,<jitter>|<net>,<charging>,<battery>`.

Domain types involved:
- `TaskKey(kind: TaskKind, scope: TaskScope)` — keyed per graph
- `TaskEntry(enabled: Boolean, overrides: TaskOverrides?)` — stored value
- `TaskConfig(enabled, schedule, constraints)` — resolved value (entry + defaults + spec fallback)
- `TaskOverrides(schedule: Schedule, constraints: TaskConstraints)` — explicit override
- `Schedule(intervalMinutes: Int, jitterMinutes: Int)` — schedule descriptor
- `TaskConstraints(network: NetworkPolicy, requiresCharging: Boolean, batteryNotLow: Boolean)`

`editLock: Mutex` serializes read-modify-write cycles. All `Settings` reads/writes are synchronous
(no suspend); only the `seed` call is suspending.

## Migration Path: Legacy Keys → TaskSettingsStore

`LegacyGitSyncMigration` (implements `LegacyConfigSeed`) runs on the first `TaskSettingsStore.loadEntry`
call for a graph (when no entry and no migrated marker exist). It:
1. Reads `scheduled_sync_enabled` Boolean from `Settings` directly — a throwing read propagates as
   `SeedUnavailable` (no marker written, next read retries).
2. If false, returns `null` (tombstone written, no entry).
3. Calls `AndroidGitLegacyConfigSource.read(graphId)` for `hasRemote` + `pollIntervalMinutes` from
   SQLite.
4. Returns a `TaskConfig(true, Schedule.coerce(pollIntervalMinutes, 0), TaskConstraints())` or `null`.
5. The store writes the encoded `TaskEntry` to `Settings` and the migrated marker — but **never touches
   the legacy `scheduled_sync_enabled` or `poll_interval_minutes` keys**.

## GitSyncScheduleController Interaction Pattern

`GitSyncScheduleController` is the sole writer of the `git-sync` `TaskSettingsStore` entries. All
mutating paths (`setEnabled`, `setSchedule`, `setNetwork`) use `store.serialized { }` to prevent
lost-update races. After every write it calls `store.readResult` again (read-back) to get the
committed value and passes it to `BackgroundTaskScheduler.apply` (Android WorkManager only;
desktop has no `runsWhenClosed`, so the scheduler `apply` is skipped there).

The controller never reads or writes `scheduled_sync_enabled` or `poll_interval_minutes` directly.
Those legacy keys are only touched by `LegacyGitSyncMigration` on first migration, and that
migration is strictly read-only with respect to legacy keys.

## Rollback Staleness Mechanics

After migration:
- `task_entry_git-sync_<graphId>` and `task_migrated_git-sync_<graphId>` exist in
  EncryptedSharedPreferences.
- `scheduled_sync_enabled` reflects the value at migration time, never updated thereafter.
- `poll_interval_minutes` in `git_config` is updated independently by `SqlDelightGitConfigRepository`
  whenever the user changes the interval — but `TaskSettingsStore` only reads it once (the seed) and
  then stores its own copy in the entry key.

On rollback to a version that reads only `scheduled_sync_enabled` / `poll_interval_minutes` (pre-TaskSettingsStore):
the `task_entry_*` / `task_migrated_*` keys are ignored (unknown to old code). The user's changes
to `enabled` and `interval` after migration have been written only to the `task_entry_*` key and
to `git_config.poll_interval_minutes` (via `SqlDelightGitConfigRepository`) — the boolean
`scheduled_sync_enabled` has not been updated. So changes made post-migration to the enable toggle
will be invisible to the old version. The `git_config` interval was kept in sync, so interval
changes are preserved on rollback; only the enabled/disabled state diverges.
