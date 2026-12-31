# Architecture Review: page-density
**Date**: 2026-12-29
**Verdict**: CONCERNS (re-review 2026-12-29; first pass was BLOCKED)

Method: plan, requirements, ADR-001..003 and research/architecture.md, checked against the source by reading and search. No `docs/adr/ADR-000-architecture-constitution.md`. `kibitzer run` on `ui/` showed nothing that changes a finding (only the tail of its output was read). Nothing was built or tested. `U/` = `kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/`.

## Blockers
- [x] Story 3.2.1 / Task 3.2.1a (also 3.2.4; Tech Debt Disposition) — A read-only gate inside `BlockStateManager` is both too narrow and too wide.
  - Too narrow: writes bypass it (`U/components/ReferencesPanel.kt:195`, `U/screens/GlobalUnlinkedReferencesViewModel.kt:189`, `U/annotate/ExistingImageAnnotationOpener.kt:121`, `U/StelekitViewModel.kt:1121-1256`).
  - Too wide: non-reading-page flows use the same methods (`U/FlashcardsScreen.kt:45,53` `updateBlockProperties`; `U/GraphContentCameraCapture.kt:248` `addBlockWithContent`; archive-URL `appendToBlock`, `U/GraphContentActiveShell.kt:315`; the 3.2.4 task toggle itself).
  - No contract says how the state layer reads `mode`/`tapToEdit`, or how it switches mode for "undo / new block".
  - The Tech Debt table has no row for the dispersed write paths or for growing `BlockStateManager` (1,931 lines), although research/architecture.md section 6 says several writes skip the edit entry point.
  - Remediation: gate user intents from the page, not the state manager. Wrap the existing `BlockEditingPort` / `BlockStructurePort` / `BlockSelectionPort` (`U/state/BlockEditorPorts.kt`) in a `ReadOnlyGate` decorator handed only to `PageView`/`JournalsView` callbacks and key handlers; put "switch to Editing, then run" there. Flashcards, capture and sync keep the ungated manager. List every direct writer with its disposition (hidden, gated or exempt), add the Tech Debt row, and say why `StelekitViewModel.requestEditBlock`/`addNewBlock` are or are not reachable.
- [x] Stories 3.1.1, 3.2.3, gate G9 — The mode model cannot express "new, empty and today's journal pages open in Editing".
  - `InteractionMode` is one persisted global value, but that rule is per page, and Journals shows several pages at once.
  - 3.1.1 (read-only Reading, new empty page shows in `EDITING`) contradicts 3.2.3 (empty non-journal page in read-only Reading shows "Empty page" and an Edit button).
  - G9 says "today's journal pages"; 3.1.1 says "empty today's journal". Writing the global mode from page content would persist `EDITING` and drop density everywhere.
  - Remediation: pick one behaviour. If auto-open stays, add a pure `effectiveMode(persistedMode, tapToEdit, pageState)`, never persisted, applied per `PageContent` to both metrics and capabilities, and state what an explicit toggle does to it. Otherwise delete the 3.1.1 criterion.

## Concerns
- [ ] Tasks 1.1.1a, 2.1.1a, 3.3.1a — `LocalBlockMetrics` carries only resolved metrics, so `BlockList` cannot call `resolveMetrics(..., FOCUSED)`. `MetricsFreeze` is also absent from the resolver signature, while it is set in `BlockList` and metrics are provided in the shell. — Provide one `DensityContext(format, pointerClass, mode, relaxWhileEditing)` local (or an idle/focused pair), and name the single place that holds the frozen value during a gesture.
- [ ] Tasks 1.1.1b, 2.2.1a, 2.2.3a — `primaryPointerClass()` is a fixed expect/actual with no injection point. Android tests always get `COARSE`, so the `FINE` criteria (28dp, desktop 1.5x) cannot be checked there. — Provide pointer class through a CompositionLocal or parameter defaulting to the actual; then the desktop count test can live in `androidUnitTest`, as repo `CLAUDE.md` asks for non-pixel Compose tests.
- [ ] Story 0.3.1 — The spike must change every row's padding with "no production change", but padding is a literal (`BlockItem.kt:332`). — Allow a throwaway token for that literal, or run the spike after Task 1.2.1a.
- [ ] Stories 2.4.2, 3.1.3, 3.3.1 — Four callers can change the format or mode, but only layout knows the anchor, and it must be captured before the change. Bounds are per `BlockList` and Journals has several. — Specify `DensityAnchor`'s contract: owner, how rows register positions, and either a single `requestDensityChange` entry or continuous anchor tracking.
- [ ] All new-file tasks — `ui/density/` is a new directory, so `scripts/kmp-modules-sync.py` will report orphans rather than assign them; only Task 1.1.1a lists the manifest. — State the module now (`ui_main` or `ui_found`; `BlockStateManager` and rows are in `ui_main`, `StelekitViewModel` in `ui_app`), put all `ui/density` files and actuals there by hand, and add the manifest to 1.1.1b, 2.1.1a, 2.4.2a and 3.2.1a.
- [ ] Tasks 1.1.1a, 2.2.2a — Hidden handle risks being a zero-size sentinel, and `InteractionCapabilities` as five booleans allows invalid mixes. — Model `sealed HandleSpec { Hidden; Shown(width, height) }` and a three-case sealed capability (`Editing`, `ReadingTapEdits`, `ReadOnly`) with derived properties.
- [ ] Stories 2.3.1, 3.1.2, 3.2.x — `StelekitViewModel` (2,693 lines) gains preference holding, commands, mode toggle, Escape/Back and logging with no disposition. — Keep the logic in `DensityPreferences` or a small controller, with the view model only exposing it (as it does `tablePreferences`), and add the Tech Debt row.

## Nitpicks
- Storage keys are named only for `page_density`; name the other three, with defaults, as `TablePreferences.kt` does.
- 2.1.1a provides metrics "around page content only", but the Settings preview (2.3.1) also needs them; say the preview provides its own.
- Task 2.1.1a's test is in `commonTest`; its file list omits `BUILD.bazel` (covered only by the global rule).

## Re-review (2026-12-29)

**Verdict**: CONCERNS. Both blockers are resolved; no new blocker. Scope: the blockers and what their fixes introduced; the original Concerns and Nitpicks were not re-checked. Checked against source by reading and search; nothing built or run.

### Blockers
1. **Read-only gate location: resolved.** `PageIntents`/`PageIntentGate` sit outside `BlockStateManager`, each direct writer has a disposition (Story 3.2.1), and both Tech Debt rows were added.
2. **Mode model: resolved.** One persisted global mode plus a session-only per-page flag, combined in the pure `effectiveInteraction`; metrics use `mode` alone. Stories 3.1.1 and 3.2.3 no longer contradict.

### Concerns from the fixes
- [ ] **App gate contract is incomplete** (Story 3.2.1): it does not say which `openedForEditing` value it uses, and table commits pass through it, where a refusal drops a typed cell. Give it the current page's flag and gate tables when editing opens.
- [ ] **Per-day gates need a route around `JournalsViewModel`**, whose methods call the manager directly (`screens/JournalsViewModel.kt:153-193`). Task 3.2.1b should say whether the view model takes `PageIntents` per call or the view calls the gate, and list the file.
- [ ] **Module boundary**: `MermaidBlock.kt` is in the `mermaid` module (`deps: []`) and cannot import `ui/density` in `ui_main`; Task 1.2.2b must pad from the caller (missed in the first pass).
