# Validation Plan: legacy-sync-rollback

**Date**: 2026-11-26

## Happy Path Scenario

Given a graph has been lazily migrated from `scheduled_sync_enabled=true`, when the user disables sync via `GitSyncScheduleController.setEnabled("g1", false)`, then `settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false)` is still `true` — confirming that rollback reads the original pre-migration value, not the user's current intent.

---

## Requirement → Test Mapping

| Requirement | Test File | Test Name | Type | Scenario | Status |
|-------------|-----------|-----------|------|----------|--------|
| AC-1: ADR documents rollback policy | `project_plans/legacy-sync-rollback/decisions/ADR-001-rollback-staleness-accepted.md` | File existence + content covers all 3 scenarios and 5 write-through objections | Documentation artifact | ADR present and covers all scenarios | EXISTING |
| AC-2: Scenario A accepted with explicit rationale | `project_plans/legacy-sync-rollback/decisions/ADR-001-rollback-staleness-accepted.md` | Rationale section "Why write-through is not chosen" covers 5 objections; Consequences section explicitly names HIGH severity for Scenario A | Documentation artifact | ADR explicitly accepts Scenario A | EXISTING |
| AC-3: REQ-9 test passes (happy path) | `kmp/src/commonTest/kotlin/dev/stapler/stelekit/jobs/schedule/TaskSettingsStoreMigrationTest.kt` | `read_should_leaveLegacyKeysUnchanged_When_MigrationRuns` | Unit | Seeds with `flag=true`, writes `TaskEntry(false)` via store, verifies all pre-migration keys in `settings.store` are byte-for-byte unchanged | EXISTING |
| AC-3: REQ-9 test passes (error path) | `kmp/src/commonTest/kotlin/dev/stapler/stelekit/jobs/schedule/TaskSettingsStoreMigrationTest.kt` | `read_should_notWriteMarker_When_SourceUnavailableOrThrowing` | Unit | Source returns `Unavailable` then throws — verifies no migration marker or entry written, so the migration can be retried on the next read | EXISTING |
| AC-4: N/A (write-through not chosen) | — | — | — | Write-through not implemented; no aggregation test needed | N/A |
| AC-5: No new import-direction violations (happy path) | `kmp/src/businessTest/kotlin/dev/stapler/stelekit/jobs/schedule/JobsScheduleImportDirectionTest.kt` | `realSourceTreeHasNoViolations` | Unit | Scans all `commonMain` + `androidMain` files under `jobs/schedule/` for imports of `git`, `ui`, `db`, `merge`; asserts none found | EXISTING |
| AC-5: No new import-direction violations (guard works) | `kmp/src/businessTest/kotlin/dev/stapler/stelekit/jobs/schedule/JobsScheduleImportDirectionTest.kt` | `plantedViolationIsReported` | Unit | Injects a file with a forbidden import; asserts exactly 1 violation reported — proves the scanner is not vacuously passing | EXISTING |
| AC-6: Rollback-reads-original-values via controller path (happy path) | `kmp/src/commonTest/kotlin/dev/stapler/stelekit/git/GitSyncScheduleControllerTest.kt` | `setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled` | Unit | Seeds store via `ensureMigrated("g1")` with `scheduled_sync_enabled=true`; calls `setEnabled("g1", false)`; asserts legacy flag is still `true` | NEW |
| AC-6: Rollback-reads-original-values (migration gate path) | `kmp/src/commonTest/kotlin/dev/stapler/stelekit/git/GitSyncScheduleControllerTest.kt` | `ensureMigrated_should_SeedFromLegacyFlagRemoteAndInterval_When_NoEntryExists` | Unit | Verifies `ensureMigrated` does seed enabled=true from legacy flag and that `settings.getBoolean(SCHEDULED_SYNC_ENABLED_KEY, false) == true` after seeding — baseline that the flag is set before the AC-6 test reads it | EXISTING |

---

## UX Acceptance Tests

N/A — no user-facing surface in required scope. The optional UX notice (Story 2.1.1 in plan.md) is out of AC scope; its test is listed as optional below if the owner chooses to include it.

### Optional (out of AC scope): Story 2.1.2 — Migration Notice Banner

If the owner includes the one-shot migration notice, add one Robolectric test in `androidUnitTest`:

| Test Name | Type | Scenario |
|-----------|------|----------|
| `migrationNotice_should_appearOnFirstOpen_When_MigrationMarkerPresent` | Unit (Robolectric, `androidUnitTest`) | Mounts `FolderSyncSettings` with migration marker set, `shown_sync_migration_notice=false`; asserts banner composable is in the semantic tree |
| `migrationNotice_should_disappear_When_Dismissed` | Unit (Robolectric, `androidUnitTest`) | After dismissal click, asserts `shown_sync_migration_notice=true` and banner is absent on recomposition |

---

## Test Stack

- **Unit**: `kotlin.test` + `kotest-assertions-core` (`commonTest`) and `kotlinx-coroutines-test` (`runTest`)
- **Integration**: N/A for this plan — `MapSettings` is an in-process fake; no external data store is exercised
- **E2E / UX**: N/A

---

## New Test Specification

### `setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled`

**File**: `kmp/src/commonTest/kotlin/dev/stapler/stelekit/git/GitSyncScheduleControllerTest.kt`
**Location**: after `ensureMigrated_should_SeedFromLegacyFlagRemoteAndInterval_When_NoEntryExists` (~line 100)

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

**Preconditions**: `assertNotNull` import already present in file (`kotlin.test.assertNotNull` is used by the existing test `ensureMigrated_should_SeedFromLegacyFlagRemoteAndInterval_When_NoEntryExists`). Verify before adding; add import if absent.

---

## Coverage Targets and How to Measure

| Stack | Coverage command | Target |
|---|---|---|
| Kotlin/JVM (REQ-9 + migration tests) | `./gradlew :kmp:jvmTest --tests 'dev.stapler.stelekit.jobs.schedule.TaskSettingsStoreMigrationTest'` | All existing tests pass |
| Kotlin/JVM (controller rollback test) | `./gradlew :kmp:jvmTest --tests 'dev.stapler.stelekit.git.GitSyncScheduleControllerTest.setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled'` | New test passes |
| Kotlin/JVM (import direction) | `./gradlew :kmp:jvmTest --tests 'dev.stapler.stelekit.jobs.schedule.JobsScheduleImportDirectionTest'` | All existing tests pass; `realSourceTreeHasNoViolations` asserts 0 violations |
| All business tests | `bazel test //kmp:business_tests` | No regressions; new test included in module's test suite |

---

## Test Case Count Summary

| Type | Count | Note |
|------|-------|------|
| Unit — new | 1 | AC-6 controller-path rollback test |
| Unit — existing, relied upon | 7 | AC-3 (2), AC-5 (2), AC-6 baseline (1), AC-1/2 (2 planted-violation + scanner tests) |
| Integration | 0 | In-process fakes only; no external data store |
| E2E / UX | 0 | No user-facing surface in required scope |
| **Total** | **8** | **1 new + 7 existing** |

---

## Requirements Coverage

| AC | Testable? | Covered by | Fraction |
|----|-----------|------------|----------|
| AC-1 | Documentation artifact | ADR file | 1/1 |
| AC-2 | Documentation artifact | ADR file (Rationale + Consequences sections) | 1/1 |
| AC-3 | Yes — 2 unit tests | `read_should_leaveLegacyKeysUnchanged_When_MigrationRuns` (happy), `read_should_notWriteMarker_When_SourceUnavailableOrThrowing` (error) | 2/2 |
| AC-4 | N/A | Write-through not chosen | N/A |
| AC-5 | Yes — 2 unit tests | `realSourceTreeHasNoViolations` (happy), `plantedViolationIsReported` (guard) | 2/2 |
| AC-6 | Yes — 1 new + 1 existing | `setEnabledFalse_should_leaveLegacyFlagUnchanged_When_MigratedThenDisabled` (new, happy), `ensureMigrated_should_SeedFromLegacyFlagRemoteAndInterval_When_NoEntryExists` (baseline) | 2/2 |
| **Overall** | **4 testable ACs** | **All covered** | **4/4 (100%)** |
