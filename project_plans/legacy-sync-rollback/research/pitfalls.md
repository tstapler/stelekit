# Pitfalls and Risks: Legacy Sync Rollback Decision

Researched against the live codebase; all references are VERIFIED against the sources cited.

---

## 1. Write-through aggregation for `scheduled_sync_enabled` — wrong aggregation causes incorrect rollback state

`scheduled_sync_enabled` is a single global boolean in `Settings`
(`kmp/src/commonMain/kotlin/dev/stapler/stelekit/platform/Settings.kt:4`). After migration, the
new store has **per-graph** entries (`TaskKey(kind, TaskScope(graphId))`). The two data models are
fundamentally incompatible: a per-graph boolean cannot round-trip through a single global boolean
without information loss.

**"True if any graph enabled" aggregation — edge cases:**

| Graph state | Aggregated value | Rollback reads |
|---|---|---|
| G1 disabled, G2 enabled | `true` | Both G1 and G2 re-enable — G1's disable is lost |
| All graphs disabled | `false` | Correct: rollback reads disabled |
| G1 disabled, G2 not yet migrated | `false` | G2 silently loses its legacy-on setting on rollback |
| G2 added in new app only (never had a legacy entry) | `true` (if any other is on) | G2 may turn on on rollback even if its remotes were never added to legacy |

The only aggregation that is monotone in the "right" direction (preserving a disable) is "true if
ALL migrated graphs have sync enabled" — but that is equally wrong in the other direction: enabling
sync for one graph resets the global flag to `false` and disables rollback sync for all other graphs.
There is no sound global aggregation for a per-graph enable state; any choice has a failure mode.

**Root cause:** `scheduled_sync_enabled` has no per-graph granularity. The legacy model never had
it. Write-through cannot reconstruct the original signal.

---

## 2. Migration marker after rollback — re-seeding on rollback if marker is absent

The marker key is `task_migrated_<kind>.<len(scope)>.<scope>` (see
`kmp/src/commonMain/kotlin/dev/stapler/stelekit/jobs/schedule/TaskConfigCodec.kt:14` and
`TaskKeyEncoding.settingsKey`). It is written by `TaskSettingsStore.loadEntry` at line 139 as
`settings.putString(markerKey, "1")` **after** the entry is written. `Settings` has no `remove`
(confirmed in `TaskSettingsKeys` and ADR-003: "Settings is a key-value store with no remove"),
so the marker is permanent once written.

**On rollback:** The rolled-back app reads `Settings` directly (not `TaskSettingsStore`); it does
not know about `task_migrated_*` keys. The only legacy paths the rolled-back app reads are
`scheduled_sync_enabled` and `git_config.poll_interval_minutes`. The marker neither helps nor
harms rollback behaviour — it is entirely invisible to the old code.

**On upgrade again (after rollback + re-upgrade):** The marker is still in `Settings`. When
`TaskSettingsStore.loadEntry` runs for a key that has neither an entry nor a marker, the seed is
called. If the marker is present (and it always is after the first upgrade), the seed is **never
called again**, even if the entry key was somehow cleared. This is by design (ADR-003: "An
existing entry or marker never calls the seed"), but it means:

- A user who rolls back, changes legacy settings in the old app (e.g. disables sync), then
  re-upgrades will NOT have the new setting seeded from their rollback-era change. The marker
  blocks re-seeding. The entry from the original migration persists.
- This is a one-way door: once migrated, the TaskSettingsStore entry is the source of truth,
  regardless of what happens to the legacy keys.

The comment at `TaskSettingsStore.kt:132` explicitly states: "The None sentinel is 'no seed wired
(yet)', not 'nothing to migrate': a marker here would be permanent." The design accepts this.

---

## 3. Coupling `GitSyncScheduleController` write path to legacy key writes — risks

`GitSyncScheduleController` (`kmp/src/commonMain/kotlin/dev/stapler/stelekit/git/GitSyncScheduleController.kt`)
currently writes only to `TaskSettingsStore`. Its `setEnabled`, `setSchedule`, `setNetwork` methods
call `store.write()` and then read back the stored value.

**Risks of adding legacy write-through here:**

**a. Import direction violation (hard CI failure):** `GitSyncScheduleController` lives in `git/`,
not `jobs/schedule/`. If write-through for `poll_interval_minutes` requires a DB write (the column
lives in `git_config` via `SqlDelightGitConfigRepository`), that call already stays in `git/` —
no violation. However, `scheduled_sync_enabled` write-through would need `GitSyncScheduleController`
to enumerate all graphs and query their enabled state to compute the aggregate, which requires
access to either `TaskSettingsStore` (fine, already injected) or the graph registry. Neither
creates an import violation from `jobs/schedule/`, because write-through lives in `git/`.

**b. Partial-write state:** `GitSyncScheduleController.updateLocked` serializes via
`store.serialized { }` (a Mutex). A write-through that calls `TaskSettingsStore.write` and then
writes the legacy key has a window where the new entry is committed but the legacy key is not.
If the process is killed in that window (Android OOM, cold WorkManager worker teardown), the
legacy key stays stale. This is the same failure mode that REQ-9 was designed to avoid in reverse:
a partially-updated state that is inconsistent. The write of `poll_interval_minutes` requires a
DB actor call, which introduces another async failure point.

**c. Write failure does not block the new entry:** `GitSyncScheduleController.updateLocked`
at line 83 logs a warning but does not fail when `store.write()` returns `false`. A legacy
write-through must decide: does a legacy-write failure roll back the new entry (not possible,
no transactions across Settings and DB), log-and-continue (leaves inconsistent state), or
fail the whole operation (breaks the existing "writes are best-effort" contract)? None of
these options is clean.

**d. `poll_interval_minutes` write requires DB coupling that did not exist before:** The
schedule interval in `TaskSettingsStore` is stored as `TaskOverrides.schedule.intervalMinutes`.
Writing it back to `git_config.poll_interval_minutes` requires a `GitConfigRepository` call.
`GitSyncScheduleController` does not currently depend on `GitConfigRepository` — adding that
dependency widens its interface and couples the schedule controller to the DB layer for the
sole purpose of maintaining a deprecated key.

---

## 4. Write-through breaking the REQ-9 invariant

The test `read_should_leaveLegacyKeysUnchanged_When_MigrationRuns`
(`kmp/src/commonTest/kotlin/dev/stapler/stelekit/jobs/schedule/TaskSettingsStoreMigrationTest.kt:111-119`)
asserts:

```kotlin
legacyBefore.forEach { (key, value) ->
    assertEquals(value, settings.store[key], "legacy key $key must stay for rollback (REQ-9)")
}
assertEquals(true, settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false))
```

This verifies that **after migration and after a `write()` call**, every pre-existing settings key
retains its original value. The test covers only `TaskSettingsStore.write()` via the store's own
write path, not `GitSyncScheduleController`'s write path — write-through added in the controller
would not be caught by this test.

**Risk:** If write-through is added to `GitSyncScheduleController` (which wraps `store.write`),
the REQ-9 test never sees it because the test calls `s.write(g1, ...)` directly, bypassing the
controller. The invariant would be silently broken in production while the test stays green. To
fix this, the test must be updated to call the controller path, or a new test must cover it.

**Risk of updating the test:** The test currently asserts that `scheduled_sync_enabled` stays
`true` after a `write(g1, TaskEntry(false, null))` call. If write-through changes this, the
assertion must be replaced with an assertion that `scheduled_sync_enabled` reflects the
aggregated state — but (as shown in §1) there is no sound aggregation, so the replacement
assertion depends on which aggregation rule is chosen, each of which has known failure cases.

---

## 5. Documentation path — making rollback behaviour discoverable

The existing decision structure uses numbered ADRs in `project_plans/<feature>/decisions/`. ADR-003
(`decisions/ADR-003-settings-store-and-legacy-migration.md`) contains the original migration
decision in its Consequences section (line 20: "Rollback to the previous build re-reads the
untouched global flag") but does not enumerate the per-scenario failure modes now described in
`requirements.md`.

**Recommended ADR structure for the rollback policy decision:**

A new `decisions/ADR-007-rollback-staleness-accepted.md` (or `ADR-007-write-through.md`) should:

1. Cross-reference ADR-003's Consequences section by path and line, stating what it got right
   and what gap this ADR closes.
2. Enumerate the three scenarios from `requirements.md` explicitly (Scenario A/B/C), with the
   outcome under the chosen policy for each.
3. For the documentation-only path: state which scenarios are accepted risks, which are
   mitigated (e.g., by in-app messaging at rollback), and what the user-visible failure mode
   is in each. The REQ-9 test must be cited as the enforcement point that this remains a
   read-only legacy path.
4. For the write-through path: state the aggregation rule (citing §1 above), the failure
   modes of that rule, and the new test that covers the aggregation.
5. Reference `requirements.md` AC-1 through AC-6 and mark each as Met or N/A.

The key discoverability gap today: the existing REQ-9 test comment ("legacy key $key must stay
for rollback") is the only in-code pointer to the rollback design intent, and it links to no ADR.
Adding a `// See ADR-003 Consequences, ADR-007` comment in `LegacyGitSyncMigration.kt` and in
the test would make the design intent traceable from both the code and the test without requiring
readers to find the requirements doc first.
