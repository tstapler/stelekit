# Architecture Review: legacy-sync-rollback
**Date**: 2026-11-26
**Verdict**: CLEAN

## Blockers

None.

## Concerns

None.

## Nitpicks

- **Test import gap**: Task 2.1.1a correctly notes that `import kotlin.test.assertNotNull` must be
  added. The existing imports in `GitSyncScheduleControllerTest.kt` include `assertTrue`,
  `assertFalse`, `assertIs`, and `assertEquals` but not `assertNotNull`. This is a required
  addition for the `assertNotNull(result)` call in the proposed test body. The plan identifies it
  correctly; the implementer must not skip the import check.

- **`result` assignment is redundant**: `val result = c.setEnabled("g1", false)` followed by
  `assertNotNull(result)` and `assertFalse(result.enabled, ...)` could be written as
  `val result = c.setEnabled("g1", false)!!` to match the style of
  `setEnabledFalse_should_PersistAndApplyDisabled_When_PreviouslyEnabled` in the same class.
  Not a correctness issue — both forms work.

- **Comment cross-reference in `LegacyGitSyncMigration.kt`**: The KDoc currently ends with
  "Legacy keys are never modified." (line 19). Task 1.1.2a appends to that sentence rather than
  starting a new line. Either placement is fine; a new `@see` or `* See also:` line on its own
  would be slightly more scannable in a generated doc, but the plan's chosen inline append is
  not wrong.

---

## Review Notes

**Lens 1 — Structural integrity**: No SOLID violations. No new classes, no new responsibilities.
The import-direction constraint (`jobs.schedule` must not import `git`, `db`, or `merge`) is
unaffected — both touched source files are already in `git/` and `git/` tests respectively.
Each component (ADR doc, two inline comments, one test method) is independently changeable and
testable. The write-through alternatives (Option 1: `LegacySyncWriteback` fun interface, Option 3:
bi-directional version-scoped keys) were correctly ruled out with sound structural justification
(multi-graph aggregation unsoundness, partial-write atomicity gap, `Settings` having no `remove`).

**Lens 2 — Type-level design**: No new types introduced. The `Boolean`-in-`Settings` model is an
existing pattern; the plan correctly avoids wrapping it. No primitive obsession concern beyond
what already exists in the codebase.

**Lens 3 — Pattern selection**: "Migrate once, document rollback" is the correct PoEAA pattern
for a one-way schema migration with no cross-version transaction support. The sentinel-test
pattern chosen for AC-6 — a test whose purpose is to fail if write-through is ever added — is
the right tool: it documents the invariant at the actual call site (`GitSyncScheduleController`)
rather than at the internal store layer where the existing REQ-9 test lives.

**Lens 4 — Tech debt trajectory**: The disposition is honest and sized correctly. The coverage
gap (REQ-9 test not exercising the controller path) is closed by one new test method with no
class-level registration required. The optional UX story (Scenario A one-shot notice) is
explicitly deferred and labelled out-of-AC-scope rather than silently dropped. Scenario C
(interval drift) is already mitigated by `setIntervalMinutes` dual-write, and that pre-existing
mitigation is correctly cited rather than re-implemented.
