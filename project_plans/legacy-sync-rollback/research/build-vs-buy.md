# Build vs. Buy: Settings Migration Rollback Strategy

**Date:** 2026-11-26
**Backlog item:** 1d236ff3-62e6-42b0-a210-58027f17b5e3
**Companion files:**
- `stack.md` — settings backend, key shapes, data types
- `architecture.md` — injection points, aggregation options, event-storming
- `pitfalls.md` — write-through risks, aggregation failure modes, REQ-9 test gap

---

## 1. OSS / Framework Options — Is There Anything to Buy?

**Verdict: nothing applicable exists. This is a build-or-accept decision.**

Platforms and libraries surveyed:

### Jetpack DataStore (Android)

`SharedPreferences`-to-DataStore migration (`SharedPreferencesMigration`) is designed as a
one-time, one-direction port: on first DataStore open, it reads SharedPreferences keys and
deletes them. It does not preserve the source keys and does not write back. The migration is
executed once and is irreversible by design. There is no "bidirectional sync" mode.

`MultiProcessDataStore` (DataStore 1.1+) coordinates cross-process reads of the same DataStore
file — it has nothing to do with mirroring values to a legacy key-value store.

Google's official DataStore migration guide explicitly recommends a cutover at a fixed version,
not an ongoing mirror: "Once all users have updated to the version that removes the
SharedPreferencesDataStore migration, delete the original SharedPreferences file." This matches
the design decision in ADR-003 (rollback reads original flag).

Sources: `androidx.datastore:datastore-preferences:1.1.3` javadoc; Google DataStore
migration guide (developer.android.com/topic/libraries/architecture/datastore#migrate-from-sp);
`SharedPreferencesMigration` source (`datastore-preferences-core:1.1.3`).

### Multiplatform-Settings (Russhwolf)

`multiplatform-settings` is a thin KMP wrapper over platform stores (SharedPreferences,
NSUserDefaults). It has no migration abstraction. It does not support write-through to a
secondary key-value store. `ObservableSettings` supports `addBooleanListener`, but that is a
per-platform, per-process listener that does not survive process death or cold WorkManager
workers — the two contexts where rollback staleness actually matters.

### Room / SQLDelight migration frameworks

Both are forward-only DDL migration runners. Neither supports key mirroring across a Settings
store and an SQLite table. The requirement to write `poll_interval_minutes` back to the
`git_config` table from the scheduling layer is an application-layer concern that no migration
framework touches.

### Summary

No Android or KMP framework provides bidirectional settings migration with legacy key mirroring.
Any write-through implementation would be hand-rolled. The industry standard for this problem
is a one-time forward migration with clearly documented rollback behaviour — which is exactly
what ADR-003 implemented for the read direction and what an ADR for the rollback direction
would ratify.

---

## 2. Write-Through Implementation: Net Code Cost

The injection point and seam pattern are established in `architecture.md §3`.
The implementation cost below is VERIFIED against the codebase:

### New interface (~15 lines)

```kotlin
// git/LegacySyncWriteback.kt
fun interface LegacySyncWriteback {
    suspend fun onSyncSettingChanged(graphId: String, enabled: Boolean, intervalMinutes: Int)
}
```

This is the same fun-interface / seam-inversion pattern as `LegacyConfigSeed` / `GitLegacyConfigSource`.
No import-direction violation (lives in `git/`, not `jobs.schedule`). Ref:
`kmp/src/commonMain/kotlin/dev/stapler/stelekit/git/GitLegacyConfigSource.kt:19`.

### Injection into `GitSyncScheduleController` (~10 lines changed)

Add `writeback: LegacySyncWriteback = LegacySyncWriteback { _, _, _ -> }` to the constructor
(no-op default preserves existing tests), then call it inside `updateLocked` after `store.write`
succeeds. Ref: `kmp/src/commonMain/kotlin/dev/stapler/stelekit/git/GitSyncScheduleController.kt:79-88`.

### Implementation (~50-80 lines)

`LegacySyncWritebackImpl` in `git/androidMain` (or `git/commonMain`) writes:
- `Settings.putBoolean(SCHEDULED_SYNC_ENABLED_KEY, aggregatedEnabled)` — requires querying
  all graphs' `TaskSettingsStore` entries to compute the aggregated boolean (see §3 below).
- Optionally: a `GitConfigRepository.saveConfig` call to write `poll_interval_minutes` back
  to `git_config` — adds a `GitConfigRepository` dependency to the write path that did not
  exist before (see `pitfalls.md §3d`).

### Test coverage (~100-150 lines)

A new test for the controller covering:
- Single-graph enable/disable: global flag reflects state.
- Multi-graph mixed state: covers the aggregation failure modes from §3 below.
- Write failure: global-flag write fails; new entry is committed; test asserts log-and-continue.
- Coverage for the `poll_interval_minutes` write path if that is included.

### Total estimated cost: ~250 lines of new/changed code, 1 new interface, 1 new test file

This estimate does not include the composition-root wiring (`WiringCompletenessTest` will
flag an unwired implementation), or the `wiring-catalog.txt` / `AllBusinessTests.kt` entries.

---

## 3. Write-Through: The Global-Flag Aggregation Problem Has No Sound Solution

This is the central finding. It is fully derived in `architecture.md §2` and `pitfalls.md §1`;
the summary follows.

`scheduled_sync_enabled` is a single global boolean in `Settings`
(`kmp/src/commonMain/kotlin/dev/stapler/stelekit/platform/Settings.kt:4`).
`TaskSettingsStore` entries are per-graph. There is no sound aggregation of a per-graph
boolean into a single global boolean:

| Aggregation rule | Scenario A outcome | Multi-graph failure mode |
|---|---|---|
| `any { enabled }` | G1 disabled alone → flag = false → correct for single-graph | G1 disabled, G2 enabled → flag = true → G1 re-enables on rollback |
| `all { enabled }` | G1 disabled → flag = false → correct | G1 enabled, G2 disabled → flag = false → G1 loses sync on rollback |
| Last-write wins | G1 disabled → flag = false → correct for single-graph | G2 set enabled after G1 → flag = true → G1 re-enables on rollback |

For single-graph users (the majority), `any { enabled }` correctly mirrors the user's intent.
For multi-graph users with mixed states, every rule produces at least one incorrect rollback
outcome.

**The root cause is structural**: the legacy data model had no per-graph enable toggle; the
new model does. Write-through cannot reconstruct the original signal for the multi-graph case.
Any aggregation is a lossy projection — it fixes Scenario A for the common case but introduces
a new failure mode for the multi-graph edge case. It is not a correct fix; it is a tradeoff
with a different set of losers.

**Additional correctness gap**: the partial-write window (`pitfalls.md §3b`). After
`store.write` commits the new entry, the legacy key is not yet updated. A process kill in this
window leaves the state inconsistent. No transaction spans `EncryptedSharedPreferences` and
`SQLite`, so this window cannot be closed. It is the same atomicity gap that REQ-9 was designed
to avoid in the read direction.

---

## 4. Documentation-Only Path: Cost

A documentation-only resolution requires three artifacts:

### ADR file (~100 lines)

`project_plans/legacy-sync-rollback/decisions/ADR-001-rollback-policy.md` covering:
- Context: ADR-003's Consequences section cross-referenced by path and line
  (`project_plans/background-task-scheduling/decisions/ADR-003-settings-store-and-legacy-migration.md:20`)
- Three scenarios from `requirements.md` with outcomes under the accepted-gap policy
- Why write-through for `scheduled_sync_enabled` has no sound multi-graph aggregation
- Why write-through for `poll_interval_minutes` adds write coupling to a deprecated key
- Rollback window bounded: one or two releases; user can re-disable in the old app
- AC-1 through AC-6 from `requirements.md` mapped to Met / Not-applicable

### Comment additions (~6 lines total)

Two lines in `LegacyGitSyncMigration.kt` (after the `seed()` function): `// See ADR-003
Consequences, ADR-001-rollback-policy — legacy keys are intentionally read-only post-migration.`

Two lines in the REQ-9 test block in `TaskSettingsStoreMigrationTest.kt`: `// REQ-9: See
ADR-001-rollback-policy in project_plans/legacy-sync-rollback/decisions/.`

### No new test required

The REQ-9 test (`read_should_leaveLegacyKeysUnchanged_When_MigrationRuns`) already asserts the
correct invariant for the documentation path and must stay green unchanged.
Ref: `kmp/src/commonTest/kotlin/dev/stapler/stelekit/jobs/schedule/TaskSettingsStoreMigrationTest.kt:111-119`
(verified in `pitfalls.md §4`).

AC-6 is satisfied by the EXISTING test: it asserts the rollback-reads-original-values property,
which is what the accepted-gap policy commits to.

**Total estimated cost: ~120 lines (1 ADR, 2 comment additions)**

---

## 5. Opportunity Cost Comparison

### Write-through — ongoing costs

- **Aggregation maintenance**: the global-flag aggregation must be kept in sync with any future
  per-graph state model change (new kinds, new flag semantics). It is dead weight for all
  single-graph users and incorrect for multi-graph users with mixed states.
- **Removal cost**: when legacy keys are deprecated in a future major version (the stated
  migration goal), write-through must be removed at the same time as the read-seed. This adds
  a coordinated deletion step that the documentation path avoids.
- **Test maintenance**: the write-through aggregation test must track any change to the
  global-flag semantics. The REQ-9 test must be rewritten to assert the new (write-through)
  invariant — but no sound replacement assertion exists for the multi-graph case (see §3).
- **`GitSyncScheduleController` interface growth**: adding `writeback` to the constructor
  adds a dependency that callers must wire, and that future callers may forget to wire
  (the composition test catches it, but it adds friction).

### Documentation-only — ongoing costs

- **User impact in rollback window**: Scenario A (unexpected sync re-enable after rollback)
  is accepted. The affected population is users who: (a) use git sync, (b) explicitly disabled
  it via the new UI after migration, (c) then rolled back. This is a narrow set, bounded
  to the rollback window (one or two releases).
- **Re-upgrade behavior is correct**: after rollback + re-upgrade, the migration marker
  prevents re-seeding, and the `task_entry_*` key (which the user set) is still present and
  takes precedence (see `pitfalls.md §2`). The post-migration user setting is never lost on
  re-upgrade.
- **No added complexity**: the scheduling layer remains a one-way reader of legacy keys at
  migration time. No aggregation logic, no write coupling.

---

## 6. Recommendation

**Choose the documentation-only path.**

Three reasons:

1. **No OSS solution exists**; any write-through is hand-rolled with a fundamental,
   unresolvable soundness gap at the global-flag aggregation boundary.

2. **Write-through for `scheduled_sync_enabled` cannot be made correct** in the multi-graph
   case. It trades a known gap (Scenario A for single-graph rollback) for a new gap (Scenario A
   for multi-graph mixed-state rollback) plus ongoing aggregation maintenance overhead. Neither
   is strictly better; the documentation path at least does not add new failure modes.

3. **The affected user population is narrow and the rollback window is short.** The risk does
   not justify ~250 lines of new code, a permanently incorrect abstraction, and an ongoing
   maintenance obligation on a deprecated data path.

The ADR should:
- Explicitly name Scenario A as an accepted gap with rationale
- State that `poll_interval_minutes` in `git_config` is kept in sync via `saveConfig` (the
  Scenario C gap is narrower than it first appears — only the enable/disable state diverges,
  not the interval, for users who also save a git config change post-migration)
- Reference the REQ-9 test as the enforcement point
- Note that re-upgrade after rollback is correct (marker + stored entry take precedence)

Write-through for `poll_interval_minutes` alone (interval only, not the enable flag) is a
lower-risk option if the owner wants partial write-through: it is per-graph (no aggregation
problem), and the existing `saveConfig` path already writes this column whenever the git config
is saved through any UI. The only new coupling would be a `GitConfigRepository.saveConfig` call
in `GitSyncScheduleController.setSchedule` — but that is still write coupling of a deprecated
column for Scenario C, which is a minor impact (stale cadence, not stale enable state). It is
not recommended unless Scenario C is explicitly elevated by the owner.
