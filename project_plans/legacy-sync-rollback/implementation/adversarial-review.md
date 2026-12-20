# Adversarial Review: legacy-sync-rollback

**Date**: 2026-11-26
**Verdict**: CONCERNS

## Blockers

_(none)_

## Concerns

- [ ] **Scenario B (MEDIUM) has no corresponding test, leaving a CI blind spot for a symmetric write-through regression** — The plan's AC-6 test covers Scenario A: migrate-with-enabled → disable → assert legacy key stays `true`. Scenario B (legacy key absent → enable in new app → assert legacy key stays absent after `setEnabled(true)`) has no test. The same unsound aggregation argument applies symmetrically: if a future developer adds write-through in the `setEnabled(true)` path to "fix" Scenario B, the broken multi-graph semantics would merge silently. Without a guard test, that change would reach CI green. Recommend adding a second `@Test` method alongside the Scenario A test: seed the store from an empty legacy state (no `SCHEDULED_SYNC_ENABLED_KEY`), call `c.setEnabled("g1", true, Schedule.of(30, 0))`, and assert `settings.containsKey(SCHEDULED_SYNC_ENABLED_KEY) == false`. This closes the symmetric gap at no additional coupling cost.

- [ ] **`ensureMigrated` return value is not asserted in the proposed test, producing a weaker diagnostic on migration failure** — The plan's Task 2.1.1a test calls `c.ensureMigrated("g1")` without asserting `assertIs<TaskReadResult.Ok>(...)`. The migration failure _would_ be caught one line later by `assertTrue(c.read("g1").enabled)`, but the error message would be "expected true, was false" rather than "migration returned Unavailable/Tombstoned". The existing test `ensureMigrated_should_SeedFromLegacyFlagRemoteAndInterval_When_NoEntryExists` (line 93) already shows the correct pattern. Add `assertIs<TaskReadResult.Ok>(c.ensureMigrated("g1"))` to match it. No behavior change; just a sharper diagnostic.

## Minors

- The traceability comment format `// See ADR-003 Consequences, legacy-sync-rollback ADR-001` requires the reader to know the project-plan directory convention to locate the file. A relative path like `// See project_plans/legacy-sync-rollback/decisions/ADR-001-rollback-staleness-accepted.md` would be unambiguously navigable from any editor without grep.

- Story 2.1.2 (optional UX notice) is in-scope in the plan document but not in the ACs. Its presence without an explicit owner-decision gate ("owner must opt in before this story is started") creates scope ambiguity during implementation. Mark it `Status: Deferred — owner decision required` or move it to a follow-up backlog item so an implementer doesn't start it incidentally.

- The plan's Task 1.1.2a says the new KDoc sentence should be "appended to the existing last line 'Legacy keys are never modified.'" — but the actual last sentence in `LegacyGitSyncMigration.kt` (line 19) ends with "Legacy keys are never modified." without a trailing newline in the KDoc block. Appending to that line produces a run-on sentence. Recommend adding it as a new `*` line in the KDoc block: `* See ADR-003 Consequences, legacy-sync-rollback ADR-001.` on its own line before the closing `*/`.
