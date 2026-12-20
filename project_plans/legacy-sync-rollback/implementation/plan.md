# Implementation Plan: Legacy Sync Rollback

**Feature**: Accept and document rollback staleness for `scheduled_sync_enabled`; add traceability and AC-6 test coverage
**Date**: 2026-11-26
**Status**: Implemented (see PR #850)
**ADRs**: `project_plans/legacy-sync-rollback/decisions/ADR-001-rollback-staleness-accepted.md`

---

## Domain Glossary

| Term | Definition | Notes |
|------|-----------|-------|
| `scheduled_sync_enabled` | The global `Settings` boolean controlling git sync for all graphs in the pre-migration (legacy) app; stored via `PlatformSettings` (EncryptedSharedPreferences on Android with a plain-prefs fallback, `Properties` on desktop) under the constant `SCHEDULED_SYNC_ENABLED_KEY` | Never modified post-migration (REQ-9) |
| `task_migrated_git-sync.<len>.<graphId>` | Permanent marker key written by `TaskSettingsStore.loadEntry` after first migration; prevents re-seeding on subsequent upgrades | No `Settings.remove`, so once written it is irrevocable |
| `TaskSettingsStore` | Per-graph, per-kind settings store in `jobs.schedule`, backed by the `Settings` interface (`PlatformSettings`) | Contains `task_entry_`, `task_migrated_`, `task_default_`, `task_applied_`, `task_run_log_` key families |
| `LegacyGitSyncMigration` | `LegacyConfigSeed` implementation that reads legacy keys once and seeds the new per-graph `TaskSettingsStore` entry; `enabled = flag && graphHasRemote && pollIntervalMinutes > 0` | Located at `kmp/src/commonMain/kotlin/dev/stapler/stelekit/git/LegacyGitSyncMigration.kt` |
| Rollback staleness | The condition where `scheduled_sync_enabled` reflects the user's pre-migration state rather than their current intent post-migration | Root of Scenario A and B; not a bug in the migration, but a known gap documented in ADR-003 Consequences |
| Rollback window | The interval between first migration and a user's downgrade during which the legacy key may diverge from the user's current intent | Bounded: on re-upgrade, `TaskSettingsStore` retains the user's post-migration choice |
| REQ-9 | The requirement (and test `read_should_leaveLegacyKeysUnchanged_When_MigrationRuns`) that legacy keys are never modified after migration | Correctly asserts `store.write()` path; companion test needed for `GitSyncScheduleController` path |
| `poll_interval_minutes` | Per-graph sync interval in `git_config` SQLite table; already dual-written by `setIntervalMinutes`, so rollback drift for Scenario C is already prevented | Not in scope for this plan |
| `TaskEntry` | Serialized per-graph sync settings value stored in `TaskSettingsStore`: `TaskEntry(enabled, overrides?)` | Written by `GitSyncScheduleController.setEnabled/setSchedule/setNetwork` |
| `SeedUnavailable` | Exception thrown by `LegacyGitSyncMigration.seed` when `GitLegacyConfigSource.read` returns `Unavailable`; prevents marker from being written so the read is retried | Never treated as "disabled" — the distinction is critical |
| Scenario A | High-severity rollback case: user migrates with sync enabled, disables it in the new app, rolls back, finds sync unexpectedly re-enabled | Accepted risk per ADR-001; unexpected background sync and note replication to the remote |
| Scenario B | Medium-severity rollback case: new user enables sync only in the new app; on rollback, legacy key is absent and sync silently lost | Accepted risk per ADR-001 |
| Scenario C | Low-severity rollback case: user changes interval post-migration; on rollback, old interval would be restored | Already mitigated by dual-write in `setIntervalMinutes` |
| Traceability comment | A cross-reference to ADR-003 Consequences and legacy-sync-rollback ADR-001, added as a KDoc sentence in `LegacyGitSyncMigration.kt` and in the REQ-9 assertion message to make the design intent discoverable without reading the requirements doc | Added without changing any behaviour |

---

## Alternatives Explored (Step 0.5)

Three approaches were evaluated before committing to the chosen path:

**Option 1: Write-through via `LegacySyncWriteback` fun interface** — Key strength: fixes Scenario A
for single-graph users without import-direction violations (interface lives in `git/`, not
`jobs.schedule`). Key weakness: only a partial fix for multi-graph users (`any { enabled }` cannot express
mixed per-graph state); partial-write atomicity gap
between two `Settings` puts; the REQ-9 test did not guard the controller path (closed by the new
controller-path test).

**Option 2: Documentation-only with traceability comments and AC-6 test** *(chosen)* — Key strength:
zero added coupling, REQ-9 invariant preserved, no new failure modes, follows the common
"migrate once, document rollback" convention (not a surveyed claim). Key weakness: Scenario A remains possible; unexpected background sync and
note replication are accepted risks.

**Option 3: Bi-directional version-scoped keys** — Key strength: round-trip fidelity; rollback reads
exact current state. Key weakness: requires changes to the already-shipped `TaskSettingsStore` schema
and EncryptedSharedPreferences key space; the old app binary cannot be modified to read the new keys;
`Settings` has no `remove` so cleanup of the dual-key space is impossible.

---

## Pattern Decisions

| Component | Pattern Chosen | Source | Alternative Rejected | Reason |
|-----------|---------------|--------|---------------------|--------|
| Rollback policy | Accepted staleness (documentation-only) | ADR-003 Consequences; common one-way-migration convention | Write-through via `LegacySyncWriteback` fun interface | Only partial multi-graph aggregation; atomicity gap; REQ-9 test did not guard the controller path (closed by the new test) |
| Rollback policy | No new key families | `Settings` interface (no remove) | Bi-directional version-scoped keys | Old app cannot be modified; Settings has no remove; dual-key schema adds permanent complexity |
| Test placement | New method in `GitSyncScheduleControllerTest` | Existing test file; avoids new class registration | New standalone `LegacyRollbackIntegrityTest` class | Adding to existing file requires no BUILD.bazel change and no `AllBusinessTests` / `AllJvmTests` registration |
| Traceability | Cross-reference to ADR-003 Consequences and legacy-sync-rollback ADR-001 (KDoc sentence + REQ-9 assertion message) | pitfalls.md §5 recommendation | No comment | Test comment "legacy key $key must stay for rollback (REQ-9)" already links to design intent; adding ADR cross-reference makes the full chain navigable |

---

## Tech Debt Disposition

| Area | Existing Issue | Disposition | Justification |
|------|----------------|--------------|----------------|
| `GitSyncScheduleControllerTest` coverage gap | `read_should_leaveLegacyKeysUnchanged_When_MigrationRuns` asserts the REQ-9 invariant only via `TaskSettingsStore.write()`, not via `GitSyncScheduleController.setEnabled()`. A write-through added in the controller would break the invariant while the test stays green (pitfalls.md §4). | Add companion test method `setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled` in `GitSyncScheduleControllerTest` asserting `scheduled_sync_enabled` is unchanged after `setEnabled("g1", false)` via the controller | Closes the coverage gap at the actual call site. No class-level changes; extends the existing test class with one `@Test` method. |

---

## Migration Plan

N/A — this plan makes no data model changes. No `MigrationRunner` entries, no SQLDelight regeneration, no Settings schema changes.

---

## Observability Plan

No runtime observability changes. The accepted staleness is a design property, not a runtime condition worth instrumenting.

---

## Risk Control

| Risk | Likelihood | Mitigation |
|------|-----------|------------|
| Cross-reference introduced in wrong file or points to wrong ADR | Low | Task 1.1.2a specifies exact file paths and exact comment text |
| New test passes vacuously (asserts nothing about the actual legacy key) | Low | Task 2.1.1a specifies the exact assertion: `assertEquals(true, settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false))` after `setEnabled("g1", false)` |
| ADR path misspelled, breaking cross-reference from code | Low | ADR file name in task matches the cross-reference comment exactly: `legacy-sync-rollback ADR-001` |

---

## Unresolved Questions

**UX mitigation — explicit product decision (PM blocker resolved):** Scenario A (sync
unexpectedly re-enables after rollback) is accepted as tolerable without user communication for
the initial shipment of this item. Rationale: (a) rollback is rare; (b) the state is recoverable
(user re-disables sync after rollback); (c) the rollback window is bounded to one release cycle.
Optional Story 2.1.2 (migration notice banner) is **deferred** as an independent follow-up work
item, not gated on this PR. This decision is recorded here so the product intent is explicit in
the shipping artifact.

---

## Dependency Visualization

```
Phase 1 (ADR + comments) ──► Phase 2 (AC-6 test)
  Phase 1 has no dependencies on existing in-flight PRs.
  Phase 2 reads from files Phase 1 comments on, but comments do not change behaviour; Phase 2 can run in parallel.
  Optional Story 2.1.2 (UX notice) depends on nothing in Phase 1 or Phase 2.
```

---

## Effort Estimate

| Phase | Stories | Tasks | Cost Class | Notes |
|-------|---------|-------|-----------|-------|
| Phase 1: Policy and traceability | 2 | 2 | XS + XS | ADR already written; comments are 2–4 lines each |
| Phase 2: AC-6 test | 1 | 1 | S | One new test method in existing file; no new imports needed |
| Optional Phase 2 Story 2.1.2 | 1 | 2 | M | UI notice: one new composable block + one `AppSettings` boolean; excluded from baseline scope |

**Baseline scope (ACs 1–6, excluding optional UX story):** 3 tasks, XS + XS + S.

---

## Phase 1: Policy Ratification and Code Traceability

### Epic 1.1: ADR and Comment Traceability
**Goal**: Make the rollback staleness decision navigable from both code and test without requiring
readers to find the requirements doc first. Satisfies AC-1, AC-2, AC-3.

---

#### Story 1.1.1: Write ADR-001 documenting accepted staleness
**As a** future contributor, **I want** an ADR that explains the rollback policy and its rationale,
**so that** I understand why legacy keys are never written back and don't attempt to add write-through.

**Acceptance Criteria**:
- AC-1: ADR is present at `project_plans/legacy-sync-rollback/decisions/ADR-001-rollback-staleness-accepted.md`
- AC-2: Scenario A is explicitly accepted with rationale covering five recorded reasons (1-2 bear directly on Scenario A)
- AC-3: REQ-9 test referenced as the enforcement point
- AC-4: Marked N/A (write-through not chosen)
- AC-5: No code changes in this story

  *Given* the ADR file does not exist, *When* the task is complete, *Then* the file exists and covers all three scenarios, the five write-through objections, and the AC disposition table.

**Files**: `project_plans/legacy-sync-rollback/decisions/ADR-001-rollback-staleness-accepted.md`

##### Task 1.1.1a: Write ADR-001 — cost: XS
- **Status**: DONE — file written as part of this plan. No implementation agent work needed for this task.
- Files: `project_plans/legacy-sync-rollback/decisions/ADR-001-rollback-staleness-accepted.md`

---

#### Story 1.1.2: Add traceability comments in `LegacyGitSyncMigration.kt` and REQ-9 test
**As a** contributor reading `LegacyGitSyncMigration.kt` or the REQ-9 test, **I want** an inline
cross-reference to the ADR, **so that** I can navigate to the full rationale without a grep for
the requirements doc.

**Acceptance Criteria**:
- The class-level KDoc in `LegacyGitSyncMigration.kt` gains a `See also ADR-003 Consequences, legacy-sync-rollback ADR-001` reference.
- The REQ-9 test comment `"legacy key $key must stay for rollback (REQ-9)"` gains a trailing reference ` — see ADR-003 Consequences, legacy-sync-rollback ADR-001`.

  *Given* a contributor opens `LegacyGitSyncMigration.kt`, *When* they read the class KDoc, *Then* they see the ADR cross-reference without scrolling past the declaration.

  *Given* a contributor reads the REQ-9 test assertion, *When* they see the string `"legacy key $key must stay for rollback (REQ-9)"`, *Then* it also points to both ADRs.

**Files**:
- `kmp/src/commonMain/kotlin/dev/stapler/stelekit/git/LegacyGitSyncMigration.kt` (lines 15–20, KDoc)
- `kmp/src/commonTest/kotlin/dev/stapler/stelekit/jobs/schedule/TaskSettingsStoreMigrationTest.kt` (line 117, assertion comment)

##### Task 1.1.2a: Add cross-reference comments — cost: XS
- In `kmp/src/commonMain/kotlin/dev/stapler/stelekit/git/LegacyGitSyncMigration.kt`, extend the
  existing KDoc comment (lines 15–20) to add: `* Legacy keys are intentionally never modified
  post-migration. See ADR-003 Consequences, legacy-sync-rollback ADR-001.` (append as a new
  sentence to the existing last line "Legacy keys are never modified.").
- In `kmp/src/commonTest/kotlin/dev/stapler/stelekit/jobs/schedule/TaskSettingsStoreMigrationTest.kt`
  line 117, change the assertion message from `"legacy key $key must stay for rollback (REQ-9)"`
  to `"legacy key $key must stay for rollback (REQ-9) — see ADR-003 Consequences, legacy-sync-rollback ADR-001"`.
- Verify: `bazel test //kmp:business_tests` (covers `dev.stapler.stelekit.jobs.schedule.TaskSettingsStoreMigrationTest.read_should_leaveLegacyKeysUnchanged_When_MigrationRuns`) passes (comment change only, no logic change).
- Files: `kmp/src/commonMain/kotlin/dev/stapler/stelekit/git/LegacyGitSyncMigration.kt`, `kmp/src/commonTest/kotlin/dev/stapler/stelekit/jobs/schedule/TaskSettingsStoreMigrationTest.kt`

---

## Phase 2: AC-6 Test Coverage

### Epic 2.1: Rollback-Reads-Original-Values Test at Controller Level
**Goal**: Assert the REQ-9 invariant via the `GitSyncScheduleController` path (the callsite the
existing test misses), satisfying AC-6.

---

#### Story 2.1.1 (Core, required): Add controller-path rollback integrity test
**As a** code reviewer, **I want** a test that explicitly asserts `scheduled_sync_enabled` is
unchanged after `setEnabled("g1", false)` via `GitSyncScheduleController`, **so that** a future
write-through addition in the controller will immediately fail CI.

**Acceptance Criteria**:
- A new `@Test` method `setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled`
  exists in `GitSyncScheduleControllerTest`.
- The test: (1) seeds the store via migration with `scheduled_sync_enabled=true`, (2) calls
  `c.setEnabled("g1", false)` via `GitSyncScheduleController`, (3) asserts
  `settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false) == true` (flag unchanged).
- The test passes under `bazel test //kmp:business_tests` (covers `dev.stapler.stelekit.git.GitSyncScheduleControllerTest.setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled`).

  *Given* a graph has been lazily migrated from `scheduled_sync_enabled=true`,
  *When* `GitSyncScheduleController.setEnabled("g1", false)` is called,
  *Then* `settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false)` is still `true`,
  confirming that the rollback reads the original pre-migration value, not the user's current intent.

**Files**: `kmp/src/commonTest/kotlin/dev/stapler/stelekit/git/GitSyncScheduleControllerTest.kt`

##### Task 2.1.1a: Add rollback-reads-original-values test method — cost: S
- Open `kmp/src/commonTest/kotlin/dev/stapler/stelekit/git/GitSyncScheduleControllerTest.kt`.
- After the existing test `ensureMigrated_should_SeedFromLegacyFlagRemoteAndInterval_When_NoEntryExists`
  (around line 100), add the following test method:
  ```kotlin
  @Test
  fun setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled() = runTest {
      // Arrange: seed the store via the migration path (legacy flag = true, has remote)
      settings.putBoolean(SCHEDULED_SYNC_ENABLED_KEY, true)
      val c = controller(scheduler(runsWhenClosed = false))
      c.ensureMigrated("g1") // triggers LegacyGitSyncMigration.seed
      assertTrue(c.read("g1").enabled, "migration should have seeded enabled=true")

      // Act: user disables sync via the controller
      val result = c.setEnabled("g1", false)
      assertNotNull(result)
      assertFalse(result.enabled, "setEnabled(false) must return disabled")

      // Assert: legacy flag is unchanged (rollback reads original pre-migration value)
      // This is the REQ-9 invariant exercised via the controller path, not store.write().
      // See ADR-003 Consequences, legacy-sync-rollback ADR-001.
      assertEquals(
          true,
          settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false),
          "scheduled_sync_enabled must stay true (rollback reads pre-migration value, not user's post-migration disable)",
      )
  }
  ```
- Add `import kotlin.test.assertNotNull` if not already present (check existing imports first).
- **P1 guard (pre-mortem item #1):** The assertion `settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false)` MUST reference the class-level `private val settings = MapSettings()` field — NOT a locally declared settings variable. The class-level `store` is wired to the same class-level `settings` via `LegacyGitSyncMigration(settings, source)`, so the test already shares one instance. Do NOT redeclare `val settings = MapSettings()` locally inside the test body.
- Run `bazel test //kmp:business_tests` (covers `dev.stapler.stelekit.git.GitSyncScheduleControllerTest.setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled`) and confirm it passes.
- No new class registration needed (adding to existing class, not a new file).
- Files: `kmp/src/commonTest/kotlin/dev/stapler/stelekit/git/GitSyncScheduleControllerTest.kt`

---

#### Story 2.1.2 (Optional, not an AC): Add one-shot migration notice in git sync settings panel
**As a** user who upgrades and later rolls back, **I want** to have been shown a one-time notice
at upgrade time prompting me to verify my per-graph sync settings, **so that** I am aware that
rollback may restore pre-migration sync state.

**Status**: Out of AC scope. Record as a follow-up. Owner decides whether to include.

**Acceptance Criteria** (if included):
- A one-time `AppSettings` boolean `shown_sync_migration_notice` is added, defaulting to `false`.
- The git sync settings panel (`FolderSyncSettings.kt`) shows a dismissible banner at the top of
  the git sync section on first open after migration, using `onSurface` text colour for WCAG AA
  compliance.
- After dismissal, `shown_sync_migration_notice` is set to `true` and the banner never shows again.
- An Robolectric `androidUnitTest` asserts the banner appears on first open and is absent after dismissal.

**Files** (if implemented):
- `kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/components/settings/FolderSyncSettings.kt`
- `kmp/src/commonMain/kotlin/dev/stapler/stelekit/platform/AppSettings.kt` (or equivalent settings store)
- `kmp/src/androidUnitTest/kotlin/dev/stapler/stelekit/ui/settings/FolderSyncMigrationNoticeTest.kt` (new)

##### Task 2.1.2a (optional): Add `shown_sync_migration_notice` boolean to AppSettings — cost: XS
- Find the AppSettings key constants file (search for `SCHEDULED_SYNC_ENABLED_KEY` or related settings constants).
- Add a constant `SHOWN_SYNC_MIGRATION_NOTICE_KEY = "shown_sync_migration_notice"`.
- Files: (resolved by search)

##### Task 2.1.2b (optional): Add dismissible banner in `FolderSyncSettings.kt` — cost: M
- In `kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/components/settings/FolderSyncSettings.kt`,
  add a banner composable at the top of the git sync settings block, shown when
  `AppSettings.getBoolean(SHOWN_SYNC_MIGRATION_NOTICE_KEY, false) == false` and a migration
  marker exists (`settings.containsKey(TaskSettingsKeys.migrated(key))`).
- Use `onSurface` (not `onSurfaceVariant`) for text colour to meet WCAG AA contrast (ux.md §4).
- Dismissal calls `AppSettings.putBoolean(SHOWN_SYNC_MIGRATION_NOTICE_KEY, true)`.
- Files: `kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/components/settings/FolderSyncSettings.kt`
