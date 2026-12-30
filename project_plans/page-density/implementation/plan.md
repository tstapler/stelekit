# Implementation Plan: page-density

**Feature**: Selectable page-density formats, runtime switching, roomier layout while editing, and a Reading/Editing button.
**Date**: 2026-12-29
**Status**: Revised after adversarial and architecture review; not re-reviewed. Phases 0 and 1 need no owner input except Story 0.2.2 (gate G13) and Story 1.4.1 (gate G14), which change today's behaviour and wait for an answer. Slice (b) (formats and Settings) starts after G0, G1, G3, G12 and G17 are closed; G2, G4–G9 and G16 close before Phase 3, which also waits for the phone check (G18). See "Delivery slices".
**ADRs**: [ADR-001](../decisions/ADR-001-block-metrics-composition-local.md), [ADR-002](../decisions/ADR-002-dense-formats-below-48dp.md), [ADR-003](../decisions/ADR-003-reading-editing-mode-and-relax.md)

Path aliases used in every `Files` line:
- `UI/` = `kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/`
- `AUT/` = `kmp/src/androidUnitTest/kotlin/dev/stapler/stelekit/`
- `CT/` = `kmp/src/commonTest/kotlin/dev/stapler/stelekit/`
- `JT/` = `kmp/src/jvmTest/kotlin/dev/stapler/stelekit/`

Test rules for every task (repo `CLAUDE.md`): Bazel only. Compose behaviour tests go in `AUT/` (Robolectric) and are listed in `AUT/AllAndroidUnitTests.kt`. Pure logic tests go in `CT/` with a `kmp/src/commonTest/kotlin/BUILD.bazel` entry, then `scripts/kmp-module-tests-sync.py`. New source files need `scripts/kmp-modules-sync.py`. A `jvmTest` using `androidx.compose.ui.test` needs `// jvmTest-reason:`. Commands: `bazel test //kmp/src/androidUnitTest/kotlin:android_unit_tests --config=android`, `bazel test //kmp:business_tests`, `scripts/jvm-display-check.sh -- bazel test //kmp:jvm_tests ...`, `bazel test //kmp:detekt`.

---

## Owner gates

**2026-12-29:** asked to decide after reading the planning summary, the owner replied "Okay, start building". Implementation reads that as accepting the recommended defaults, including G13, G14 and G17 (1.3x). This is an interpretation, open to correction. G18 (owner phone check) is not covered and still blocks Phase 3.

Implementation uses the recommended default until the owner says otherwise. Every option stays in scope; a gate changes a default or a value, not the amount of work (G10 is the exception: a "no" drops nothing that was asked for).

| Gate | Choice | Recommended default | Blocks |
|---|---|---|---|
| G0 | Mockups compared (produced separately in `../design/`) | Owner reviews before Phase 2 | Phase 2, 3 |
| G1 | Which formats ship; default per platform | All four selectable; Comfortable is the default everywhere | 2.1.1, 2.2.x |
| G2 | Reading mode: tap still edits, or read-only; or per platform | Tap edits; read-only is the opt-in "Tap to edit: off" | 3.2.x |
| G3 | Layout targets under 48dp on touch (ADR-002) | Allowed, only in an explicitly chosen format, stated in Settings | 2.2.1, 2.2.2 |
| G4 | Auto-relax while editing: default on or off | On (has no effect in Comfortable) | 3.3.1 |
| G5 | What relaxes automatically | Focused row only, growing downward only (text top and horizontal tokens unchanged) | 3.3.1 |
| G6 | What counts as editing for auto-relax | Text focus only; selection keeps row height; drag freezes metrics | 3.3.1 |
| G7 | Mode button placement | Top bar on phone and desktop (no FAB). Shown only when the mode changes something: format is not Comfortable, or tap-to-edit is off | 3.1.2 |
| G8 | Shortcut for the mode toggle | Ctrl/Cmd+Alt+E (Ctrl+E is inline code, Ctrl+Shift+E is export). Conflict check includes AltGr+E (euro sign) on European Windows layouts | 3.1.2 |
| G9 | Persistence; what new and empty pages open in | One global mode, per device; restored on restart only if tap-to-edit is on (else Reading). An empty page (new, empty, or an empty today's journal) is "opened for editing": a session-only, per-page flag that lets a tap type on it, changes no spacing and is never stored | 3.1.1, 3.2.3 |
| G10 | Ticking a task in read-only Reading | Yes; only in that state, so no other layout or behaviour changes | 3.2.4 |
| G11 | Do font size or line height vary by format | No, spacing only | 1.1.1 |
| G12 | Token values: handle height, paddings, indent step, page margin | Table below | 2.2.1 |
| G13 | Selection checkbox takes the handle's slot (today rows likely shrink on selection) | Yes, in every format including Comfortable | 0.2.2 |
| G14 | Editor uses the viewer's heading style (today headings jump on focus) | Yes, in every format including Comfortable | 1.4.1 |
| G15 | Table density follows page density | No, independent | 2.3.1 |
| G16 | Gutter width when relaxing (mockup "Gutter width"). Every format reorders in every state (toolbar arrows, screen-reader actions); drag works only where a handle shows, so "Compact, no handle" has no drag while Reading | Auto-relax is narrow: height only, so text never shifts. The explicit Editing mode uses full Comfortable, including the 48dp-wide handle (so drag works there), and may rewrap (anchored). The mockup's "Narrow" keeps the narrow width in Editing mode too, and then shows no handle, and so no drag, in the no-handle format | 3.1.3, 3.3.1 |
| G17 | Target for the mixed long-note fixture (0.1.1), in fully visible text lines | No default: the owner agrees a number with G0/G12. Planner's starting proposal: the densest format on each platform shows at least 1.3x Comfortable (the mockup's block counts were 1.38x Compact, 1.63x no handle). If spacing alone misses it, G11 reopens | 2.2.3 |
| G18 | Owner phone check of the dense formats on real notes (Story 2.2.4) | No default: recorded pass, or token changes and a re-check | Phase 3 |

G13 and G14 change today's behaviour during selection and editing, so Stories 0.2.2 and 1.4.1 do not start before the answer. "Layout unchanged by default" is read as: the resting page is unchanged.

Some answers other than the default need code and tests, not a value. Each such answer adds a task before it is built, and its gate closes before the slice that builds it:

| Answer | Extra work (class) |
|---|---|
| G1 or G2 differ per platform | Platform default in `DensityPreferences`, test (S) |
| G5 neighbours or whole page | Multi-row override and anchor tests (M) |
| G7 floating button | FAB, IME and toolbar avoidance, renders (M) |
| G9 mode remembered per page | Per-page storage and migration, tests (M) |
| G16 narrow gutter in Editing mode | Second Editing token set, reorder path for the hidden format (S) |

### Starting token values (to be tuned from mockups)

| Token | Comfortable | Compact | Tight on pointer | Hidden handle |
|---|---|---|---|---|
| Handle box, pointer (w x h) | 48x48 | 32x32 | 24x24 | not shown |
| Handle box, touch | 48x48 | 32x32 | 48x48 | not shown |
| Row vertical padding | 2 | 0 | 2 (touch), 0 (pointer) | 0 |
| Focused row with auto-relax: min height, grown below the text | 52 (no change) | 48 | 48 | 48 |
| Block-type outer padding (quote, rule, code, ordered, image, Mermaid, query) | today's literals | 2 | today's (touch), 2 (pointer) | 2 |
| Selection checkbox slot | handle slot | handle slot | handle slot | bullet slot (checkbox replaces the bullet) |
| Text vertical padding | 4 | 4 | 4 | 4 |
| One-line row, computed: pointer / touch | 52 / 52 | 32 / 32 | 28 / 52 | 28 / 28 |
| Indent step | 24 | 20 | 24 (touch), 20 (pointer) | 20 |
| Page horizontal padding | 24 | 16 | 24 (touch), 16 (pointer) | 16 |
| Child drop-zone floor | 12 | 8 | 12 / 8 | 8 |

Handle, padding and row values follow `../design/mockups.html` (which uses the format labels from the glossary; its internal keys are `today`, `tight`, `pointer`, `hidden`). Indent and page padding are not taken from it and need tuning. Heights are arithmetic from code, not measured; Story 0.1.1 replaces them. "Tight on pointer" keeps 48dp on touch, so on a phone it does not meet 1.5x by design; the 1.5x criterion applies to the densest format on each platform.

---

## Domain Glossary

| Term | Definition | Notes |
|---|---|---|
| `PageDensityFormat` | Enum: `COMFORTABLE`, `COMPACT`, `TIGHT_ON_POINTER`, `HIDDEN_HANDLE` | Stored as lowercase name under `page_density_format`; unknown reads as `COMFORTABLE` |
| `BlockMetrics` | Immutable set of spacing and target-size tokens | `BlockMetrics.Comfortable` equals today's literals |
| `PointerClass` | Enum: `FINE` (mouse), `COARSE` (finger) | From `primaryPointerClass()`, fixed at startup |
| `InteractionMode` | Enum: `READING`, `EDITING` | Not derived from focus |
| `RowActivity` | Enum: `IDLE`, `FOCUSED` | `FOCUSED` = holds text focus |
| `DensityPrefs` | `format`, `relaxWhileEditing`, `tapToEdit`, `mode` | Per device. Keys and defaults: `page_density_format`=comfortable, `page_density_relax_on_edit`=true, `page_density_tap_to_edit`=true, `page_density_mode`=reading |
| `DensityPreferences` | Observable, persisted holder of `DensityPrefs` | Shaped like `TablePreferences` |
| `resolveMetrics` | Pure function `(format, pointerClass, mode, activity, relaxWhileEditing) -> BlockMetrics` | Only place metrics are chosen |
| `DensityContext` | `(format, pointerClass, mode, relaxWhileEditing)`, delivered by `LocalDensityContext` | `pointerClass` defaults to `primaryPointerClass()`; tests provide either value. Composables call `resolveMetrics` on it, `BlockList` with `FOCUSED` for one row |
| `HandleSpec` | Sealed: `Hidden`, `Shown(width, height)` | No zero-size sentinel |
| `DensityController` | One per app: preferences, session flags (opened-for-editing pages, mode entered this session), `MetricsFreeze`, `requestDensityChange` | `StelekitViewModel` only exposes it, as with `tablePreferences` |
| `Interaction` | Sealed: `Editing`, `ReadingTapEdits`, `ReadOnly`; `canEditText`, `canReorder`, `tapEdits`, `canToggleTask` are derived properties | `effectiveInteraction(mode, tapToEdit, openedForEditing)`: the flag only turns `ReadOnly` into `ReadingTapEdits`. Metrics use `mode` alone |
| `PageIntents` | The UI's port for user edits: the four `Block*Port` interfaces plus `blocks`, `requestTodoToggle`, `appendToBlock`, `toggleTask` | `PageIntentGate` decorates it |
| `DensityAnchor` | The block whose text must keep its screen position across a metrics change | Each screen registers row text positions (`onGloballyPositioned`); every format, mode or focus change goes through `requestDensityChange`, which captures the anchor before applying |
| `MetricsFreeze` | Flag held while a pointer gesture (drag, lasso, text select) runs | Held only by `DensityController`; a format or mode change requested during the gesture applies on release |

User-facing labels (Settings, menu, palette, mockups):

| Code | Label |
|---|---|
| `COMFORTABLE` | Comfortable |
| `COMPACT` | Compact |
| `TIGHT_ON_POINTER` | Compact with mouse |
| `HIDDEN_HANDLE` | Compact, no handle |
| `relaxWhileEditing` | Make the line I am editing roomier |
| `tapToEdit` | Tap text to edit while reading |

---

## Pattern Decisions

Approaches considered: (A) token set plus pure resolver (chosen: per-token control, testable; weakness: many literals to move); (B) scale `LocalDensity` (strength: a few lines; weakness: shrinks text); (C) a separate dense `BlockList` for reading (strength: default code untouched; weakness: two renderers that drift).

| Component | Pattern Chosen | Source | Alternative Rejected | Reason |
|---|---|---|---|---|
| Spacing | Value object `BlockMetrics` | type-driven design | `LocalDensity` scale | Shrinks text; no touch/pointer split |
| Spacing delivery | `compositionLocalOf` | Compose, repo precedent `LocalTablePreferences` | Parameter threading | Touches every screen signature |
| Choosing metrics | Pure function over sum types | type-driven design | `if (format == ...)` in composables | Untestable, scattered |
| Formats | Enum with exhaustive `when` | type-driven design | Sliders / raw strings | Untested combinations |
| Rendering | One renderer, different tokens | GoF Strategy as data | Second dense `BlockList` | Behaviour drifts |
| Read-only gate | `PageIntentGate` decorator over the UI's user-edit port | GoF Decorator, ports already in `BlockEditorPorts.kt` | Check inside `BlockStateManager` | The manager cannot tell a user edit from capture, flashcard or archive writes, and several writers bypass it |
| Drag coordinates | One frame: root Y in, list-local at the boundary | existing lasso path | Accumulating deltas from handle-local Y | Wrong origin and loses touch slop |
| Block bounds | Plain `LinkedHashMap`, pruned | — | `Map` copy per row; `SnapshotStateMap` | Quadratic; drop math needs stable order |

---

## Tech Debt Disposition

| Area | Existing Issue | Disposition | Justification |
|---|---|---|---|
| `UI/components/BlockList.kt:483`, `BlockGutter.kt:122` | Suspected: drag starts from handle-local Y, compared with list-local bounds (read from code, not run) | Refactor-first (0.2.1) | Dense rows make a wrong target more likely |
| `UI/components/BlockGutter.kt:85` | Checkbox replaces the 48dp handle, rows resize mid-drag (inferred) | Refactor-first (0.2.2) | Breaks "no reflow during gesture" |
| Spacing literals in block, page, journal, reference composables | Scattered duplicated values | Refactor-first (1.1–1.3) | Formats would multiply them |
| `BlockEditor.kt:174` vs `HeadingBlock.kt` | Edit and view styles differ | Refactor-first (1.4.1) | Text jumps on focus in dense rows |
| `BlockList.kt:575` `blockBounds` | Never pruned; copied per row | Refactor-first (1.2.4) | Quadratic on a page-wide reflow |
| `PageView.kt` single lazy `item {}` | No block-level scroll state | Isolate via seam (`DensityAnchor`) | Making blocks lazy items is a separate rewrite |
| User writes from `PageView`, `JournalsView`, `EditorToolbar`, references, annotation, shell | Dispersed; several skip any single entry point | Refactor-first (3.2.1a) | Read-only needs one port for user intents |
| `BlockStateManager.kt` (large) | One more responsibility would grow it | Isolate via seam (`PageIntentGate`); only `toggleTask` is added | The gate stays outside the manager |
| `StelekitViewModel.kt` (large) | Would gain preferences, commands, mode and Back logic | Isolate via seam (`DensityController`) | The view model only exposes it |
| `BlockList.kt:414` `blocks.forEach` without `key()`, gutter `pointerInput` keyed only on long-press | Stale per-row gesture closures after reorder (inferred) | Refactor-first (0.2.1) | Per-row metrics add positional state |

---

## Observability Plan
- **Logs**: one `Logger` info line per format or mode change (old, new, trigger: settings, top bar, shortcut, back).
- **Metrics**: none added.
- **Alerts**: no new alerts required.

## Risk Control
- **Feature flag**: not gated. The default format reproduces today's layout; other behaviour needs a user choice.
- **Rollback procedure**: choose Comfortable in Settings; or revert the PR. Stored keys are ignored by older builds.
- **Staged rollout**: full on merge, in three slices (below). The web app deploys on every push to `main`, so each slice merges only after it passes the Story 4.2.1 checks for what it contains.

## Delivery slices

Slicing changes the merge order, not the scope: every story ships.

| Slice | Contents | Gates | Checks before merge |
|---|---|---|---|
| (a) Drag fix and tokens | 0.1.1, 0.2.1, 0.2.2, Phase 1 | G13, G14 | Comfortable captures unchanged (except G13/G14 states), tests, detekt, web build |
| (b) Formats and Settings | 0.3.1, Phase 2 (including the phone check 2.2.4); 4.1.1, 4.1.2 and 4.2.1 for the four formats | G0, G1, G3, G12, G17 (G10, G11, G15 keep their defaults) | Format matrix, renders, contrast, frame times, web, 2.2.4 recorded |
| (c) Mode, read-only, auto-relax | Phase 3; the rest of 4.x | G2, G4–G10, G16, G18 | Full Story 4.2.1 including the device pass |

Until slice (c) lands, Settings shows the format radios only (no switch that does nothing), and the criteria that need Editing mode, read-only or auto-relax (in 2.2.2, 2.4.1, 2.4.2) are verified with slice (c). "Compact, no handle" has no drag in slice (b); reorder is by toolbar and screen-reader actions.

## Unresolved Questions
- [ ] Gates G0–G18 above — owner: Tyler
- [ ] Can a post-layout scroll correction hold the anchor without a visible bounce in the single-item `LazyColumn`? — blocks 2.4.2, 3.1.3, and the release of held rows in 3.3.1 (which has a no-scroll fallback) — resolved by spike 0.3.1
- [ ] Do Material3 `Checkbox` and `IconButton` reserve 48dp inside rows? — blocks 2.2.1 — resolved by 0.1.1
- [ ] Do expanded hit areas of short rows cause mis-taps on a real phone? — blocks Phase 3 (Story 2.2.4) and the sign-off of 4.2.1 — owner device pass

## Dependency Visualization

```
0.1.1 measure ──┐
0.2.1 drag bug ─┼─> 1.1.1 tokens ─> 1.2 rows ─┬─> 1.3 page/journal ─┐
0.2.2 checkbox ─┘                             └─> 1.4 parity ───────┤
0.3.1 anchor spike ──────────────────────────────────────────┐      v
                                        G0 mockups ──────────┼─> 2.1 prefs ─> 2.2 formats ─> 2.3 settings
                                                             │                     │
                                                             └─> 2.4 runtime switch┤
                                                                                   v
                                                   3.1 mode button ─> 3.2 read-only ─> 3.3 auto-relax
                                                                                   v
                                                                   4.1 format tests, perf ─> 4.2 web + device
```

---

## Phase 0: Measure, reproduce, spike

### Epic 0.1: Measured baseline
**Goal**: replace computed row heights with measured ones before any change.

#### Story 0.1.1: Row heights and baseline captures
**As a** maintainer, **I want** measured heights per block type, **so that** token values and the 1.5x target rest on evidence.
**Acceptance Criteria**:
- A test reports row pitch for one, two and three lines, H1–H3, code fence, quote, ordered item, thematic break, and selection mode, at font scale 1.0 and 2.0.
  - *Given* a `BlockList` of five one-line blocks at `w360dp-h780dp-xxhdpi`, *When* the test reads the tops of consecutive "Drag to move" nodes, *Then* it asserts the pitch (expected 52dp; if it differs, record the value and update the token table and ADR-002).
- Comfortable is captured before any refactor.
  - *Given* the unchanged code, *When* `scripts/screenshots.sh record android` runs, *Then* committed PNGs show a page with headings, nesting, wrapped text, a code block and a journal day.
- A mixed long-note fixture (synthetic: H1–H3, two-to-four-line paragraphs, nesting to level 3 or deeper, ordered items, a code fence) is measured beside the one-line page.
  - *Given* the fixture at 360x780dp and at 1280x800dp in Comfortable, *When* measured, *Then* the test records the fully visible text lines and the split of viewport height between row chrome, text padding, heading space, header spacers, text and toolbar. The numbers go to the owner for G12 and G17.
**Files**: `AUT/ui/components/BlockRowHeightTest.kt`, `AUT/ui/components/LongNoteFixture.kt`, `AUT/ui/components/PageDensityBaselineRenderTest.kt`, `AUT/AllAndroidUnitTests.kt`

##### Task 0.1.1a: Measurement test (S)
- Mount `BlockList` with fixed blocks; assert pitch per block type and in selection mode; record text column width; build the long-note fixture and record its lines and height split.
- Files: `AUT/ui/components/BlockRowHeightTest.kt`, `AUT/ui/components/LongNoteFixture.kt`, `AUT/AllAndroidUnitTests.kt`

##### Task 0.1.1b: Baseline captures (S)
- `GraphicsMode.NATIVE` Roborazzi test on the `PhoneMenuEntryTest.kt` pattern; open the PNGs before committing.
- Files: `AUT/ui/components/PageDensityBaselineRenderTest.kt`, `AUT/AllAndroidUnitTests.kt`, `kmp/src/androidUnitTest/snapshots/images/`

### Epic 0.2: Drag geometry
**Goal**: drag reorder targets the row under the pointer, independent of row height.

#### Story 0.2.1: Drop target under the pointer
**Acceptance Criteria**:
- A test fails on current code before any fix.
  - *Given* ten one-line blocks "b1".."b10" in a `BlockList`, *When* the handle of "b5" is long-pressed, moved down to the lower quarter of "b7" and released, *Then* `onMoveSelectedBlocks(null, "b7")` is received. If the current code already passes, stop: record that the suspicion is wrong and keep the test.
- The same holds after a reorder and in a scrolled list.
  - *Given* the order changed to put "b9" second, *When* the second row is dragged, *Then* the dragged set is {"b9"} (guards a possible stale `pointerInput` capture; inferred).
- The ghost sits at the pointer.
  - *Given* a drag held over "b7", *When* the ghost bounds are read, *Then* its vertical centre is within one row of the pointer.
**Files**: `AUT/ui/components/BlockListDragGeometryTest.kt`, `UI/components/BlockGutter.kt`, `UI/components/BlockList.kt`, `UI/components/BlockItem.kt`, `UI/components/BlockRenderer.kt`

##### Task 0.2.1a: Failing test first (S)
- Write the three cases; run; paste the failure output in the commit message or PR.
- Files: `AUT/ui/components/BlockListDragGeometryTest.kt`, `AUT/AllAndroidUnitTests.kt`

##### Task 0.2.1b: Root-coordinate drag (M)
- Wrap each row in `key(block.uuid)` in `BlockList`; confirm with the reorder case.
- State the root cause confirmed by 0.2.1a. `BlockGutter` reports root Y (`handleCoords.localToRoot(change.position)`, as the lasso does); `BlockList` subtracts `columnCoords.positionInRoot().y`; callbacks become `onDragStart(uuid, rootY)`, `onDrag(rootY)`. Restart or `rememberUpdatedState` the gesture callbacks if the stale-capture case fails.
- Re-run `DragDropReorderTest`, `JournalsViewUITest`, `BlockListDropZoneTest`.
- Files: `UI/components/BlockGutter.kt`, `UI/components/BlockList.kt`, `UI/components/BlockItem.kt`, `UI/components/BlockRenderer.kt`

#### Story 0.2.2: Rows do not resize when selection starts (gate G13)
**Acceptance Criteria**:
- *Given* five one-line blocks with measured tops, *When* dragging "b3" enters selection mode, *Then* every row top and text left edge is unchanged within 1dp.
**Files**: `UI/components/BlockGutter.kt`, `AUT/ui/components/BlockListDragGeometryTest.kt`

##### Task 0.2.2a: Checkbox in the handle slot (S)
- Failing test first, then center the checkbox in a box of the handle's size.
- Files: `UI/components/BlockGutter.kt`, `AUT/ui/components/BlockListDragGeometryTest.kt`

### Epic 0.3: Anchoring spike

#### Story 0.3.1: Prove block-anchored scroll
**Acceptance Criteria**:
- *Given* a page of 100 blocks scrolled so "b40" is at root y=300dp, *When* row padding of every row changes, *Then* "b40" text top is at 300dp ±1dp after idle, and the spike states how many frames showed it elsewhere.
- The result picks the mechanism (correction via `dispatchRawDelta` in the same pass, a custom layout that offsets, or per-block lazy items) and is recorded in ADR-003.
- *Given* scroll offset 0, "b5" grown below its text, *When* "b12" is tapped, *Then* holding b5's height leaves b12's text unmoved; the spike also runs the same move at an offset larger than the height delta, where b5 shrinks and scroll compensates.
- *Given* two successive focus moves downward, then blur, *Then* the spike records every position change.
- *Given* the list within the height delta of its end, *When* a row below the tapped one shrinks by more than the tapped row grows, *Then* the spike records whether the tapped line moves, confirming or correcting the hold rule in 3.3.1.
- Fallback if compensation shows the line elsewhere for any frame: auto-relax never shrinks a row until editing ends (needs no scroll correction); page-wide switches correct after layout and may show one frame.
**Files**: `AUT/ui/screens/DensityAnchorSpikeTest.kt`, `project_plans/page-density/decisions/ADR-003-reading-editing-mode-and-relax.md`

##### Task 0.3.1a: Spike (M)
- Toggle in the test harness over `PageContent` in a `LazyColumn`. Padding is a literal (`BlockItem.kt:332`), so use a temporary token there and do not commit it.
- Files: as above

---

## Phase 1: One metrics object (Comfortable unchanged)

### Epic 1.1: Tokens

#### Story 1.1.1: `BlockMetrics` and resolver
**Acceptance Criteria**:
- *Given* `resolveMetrics(COMFORTABLE, COARSE, READING, IDLE, true)`, *When* evaluated, *Then* handle is 48x48, row padding 2, text padding 4, indent 24, page padding 24.
- *Given* any format, *When* `mode = EDITING`, *Then* the result equals `BlockMetrics.Comfortable`.
- *Given* any format and pointer class, *When* comparing `IDLE` and `FOCUSED` in Reading, *Then* all horizontal and top tokens are equal; only handle height, row min height and bottom space may differ (property test).
**Files**: `UI/density/BlockMetrics.kt`, `UI/density/ResolveMetrics.kt`, `CT/ui/density/ResolveMetricsTest.kt`, `UI/density/PointerClass.kt` plus `jvmMain`, `androidMain`, `iosMain`, `wasmJsMain` actuals

##### Task 1.1.1a: Types and resolver (S)
- Include the starting token sets from the token table for every format, so Phase 1 tests can resolve dense metrics; nothing selects them in the app until Phase 2, and G12 only tunes the values.
- Enums, `BlockMetrics`, `HandleSpec`, `resolveMetrics`, `DensityContext` and `LocalDensityContext` (with a `CompositionLocalAllowlist` suppression reason), tests. `ui/density/` is a new directory that the sync script will not assign: add every file and actual to `ui_main` in `kmp/modules_manifest.bzl` by hand (same for new files in 1.1.1b, 2.1.1a, 2.4.2a, 3.2.1a).
- Files: `UI/density/BlockMetrics.kt`, `UI/density/ResolveMetrics.kt`, `CT/ui/density/ResolveMetricsTest.kt`, `kmp/src/commonTest/kotlin/BUILD.bazel`, `kmp/modules_manifest.bzl`

##### Task 1.1.1b: Pointer class (S)
- `expect fun primaryPointerClass()`: Android, iOS `COARSE`; JVM `FINE`; wasm from `webMediaQueryMatches("(pointer: coarse)")`. Do not reuse `useLongPressForDrag()`. Verify `bazel build //kmp:web_app`.
- Files: `UI/density/PointerClass.kt` and its four actuals, `kmp/modules_manifest.bzl`

### Epic 1.2: Block rows read tokens

#### Story 1.2.1: Rows, gutter, text
**Acceptance Criteria**:
- *Given* the Comfortable default, *When* the 0.1.1 tests and captures run, *Then* every height assertion and PNG is unchanged.
- *Given* a provided `DensityContext` with format `COMPACT` in Reading (the starting token set), *When* a one-line block renders, *Then* row pitch is 32dp ±1.
**Files**: `UI/components/BlockItem.kt`, `BlockGutter.kt`, `BlockViewer.kt`, `BlockEditor.kt`, `HeadingBlock.kt`

##### Task 1.2.1a: `BlockItem` and `BlockGutter` (M)
- Row padding, indent step, handle size, checkbox slot, caret and bullet slots; derive indent-guide offset, drop-divider indent and bullet top padding from tokens.
- Files: `UI/components/BlockItem.kt`, `UI/components/BlockGutter.kt`

##### Task 1.2.1b: Viewer, editor, heading (S)
- Text vertical padding from one token.
- Files: `UI/components/BlockViewer.kt`, `UI/components/BlockEditor.kt`, `UI/components/HeadingBlock.kt`

#### Story 1.2.2: Other block types
**Acceptance Criteria**:
- *Given* Comfortable, *When* captures run, *Then* unchanged. *Given* row padding 0 and block-type outer padding 2, *When* a quote, rule, code fence, ordered item, image, Mermaid and query block render, *Then* each is shorter than in Comfortable and no content overlaps (opened PNG). Table cell padding is untouched.
**Files**: listed per task

##### Task 1.2.2a: Code, quote, ordered, rule (S)
- Files: `UI/components/CodeFenceBlock.kt`, `BlockquoteBlock.kt`, `OrderedListItemBlock.kt`, `ThematicBreakBlock.kt`

##### Task 1.2.2b: Image, Mermaid, query (S)
- Outer padding only; images are not resized. `MermaidBlock.kt` is in the `mermaid` module (`deps: []`) and cannot import `ui/density` (`ui_main`): add `contentPadding: Dp = 12.dp` to `MermaidBlock` (replacing the card's literal) and pass the token from `BlockItem.kt:454`, as for the code-fence fallback.
- Files: `UI/components/ImageAnnotationBlockItem.kt`, `MermaidBlock.kt`, `BlockItem.kt`, `QueryBlock.kt`

#### Story 1.2.3: Heading spacing
**Acceptance Criteria**:
- *Given* dense metrics, *When* an H2 follows a bullet, *Then* the space above the H2 is larger than between two bullets (heading top token > bullet padding).
**Files**: `UI/components/HeadingBlock.kt`, `UI/density/BlockMetrics.kt`

##### Task 1.2.3a: Heading top and bottom tokens (XS)
- Files: as above

#### Story 1.2.4: Drop zones and bounds
**Acceptance Criteria**:
- *Given* a 32dp row and child floor 8dp, *When* `computeDropTarget` gets y at 5dp, 16dp and 27dp into the row, *Then* ABOVE, CHILD, BELOW.
- *Given* a collapsed parent, *When* a drag passes its former children's area, *Then* no hidden uuid is returned.
**Files**: `UI/components/BlockList.kt`, `JT/ui/components/BlockListDropZoneTest.kt`, `AUT/ui/components/BlockListDragGeometryTest.kt`

##### Task 1.2.4a: Floor token, ghost offset, pruned bounds (M)
- `minChildZonePx` and ghost offset from tokens; `blockBounds` a remembered `LinkedHashMap`, entries removed when a row leaves composition; keep iteration order.
- Files: as above

### Epic 1.3: Page, journals, references

#### Story 1.3.1: Page chrome tokens
**Acceptance Criteria**:
- *Given* Comfortable, *When* `jvm_screenshot_tests` run, *Then* existing goldens are byte-unchanged.
- *Given* dense metrics, *When* two journal days render, *Then* the chrome between them is smaller than in Comfortable.
**Files**: `UI/screens/PageView.kt`, `UI/screens/JournalsView.kt`, `UI/components/PageContent.kt`, `UI/components/ReferencesPanel.kt`

##### Task 1.3.1a: Page, journals, tail and empty state (M)
- Page padding, header gaps, day separator, date header, tail add-block height (never under 32dp on `COARSE`).
- Files: `UI/screens/PageView.kt`, `UI/screens/JournalsView.kt`, `UI/components/PageContent.kt`

##### Task 1.3.1b: References panel (S)
- Files: `UI/components/ReferencesPanel.kt`

### Epic 1.4: View and edit parity

#### Story 1.4.1: Text does not move on focus (gate G14)
**Acceptance Criteria**:
- *Given* an H1 "Plan" and a paragraph, in each of two metric sets, *When* each block enters edit, *Then* its text left and top are unchanged within 1dp and the H1 keeps 22sp (phone) in the editor.
**Files**: `UI/components/BlockEditor.kt`, `UI/components/BlockItem.kt`, `UI/components/HeadingScale.kt`, `AUT/ui/components/ViewEditParityTest.kt`

##### Task 1.4.1a: Editor uses the viewer's style (M)
- Failing parity test first; pass the heading style into `BlockEditor`. Code and quote editors show raw text: match padding and left edge only; line count may differ.
- Files: as above

---

## Phase 2: Formats, Settings, runtime switching (after G0)

### Epic 2.1: Persisted choice

#### Story 2.1.1: `DensityPreferences`
**Acceptance Criteria**:
- *Given* no `page_density_format` key, *When* read, *Then* format `COMFORTABLE`, `relaxWhileEditing` true, `tapToEdit` true, mode `READING`.
- *Given* stored value "cozy", *When* read, *Then* `COMFORTABLE`.
- *Given* `update { copy(format = COMPACT) }`, *When* a new instance reads the same `Settings`, *Then* `COMPACT`, and an open page repaints without restart.
- *Given* a `Settings` write that fails, *When* a format is picked, *Then* the choice holds for the session, the failure is logged and nothing crashes.
**Files**: `UI/density/DensityPreferences.kt`, `UI/density/DensityController.kt`, `UI/StelekitViewModel.kt`, `UI/GraphContentActiveShell.kt`, `CT/ui/density/DensityPreferencesTest.kt`, `kmp/src/commonTest/kotlin/BUILD.bazel`, `kmp/modules_manifest.bzl`

##### Task 2.1.1a: Persist and provide (S)
- Provide `LocalDensityContext` beside `LocalTablePreferences`, around page content only (the Settings preview provides its own); log changes.
- Files: as above

### Epic 2.2: The four formats

#### Story 2.2.1: Compact and Tight on pointer
**Acceptance Criteria**:
- *Given* `COMPACT`, *When* 100 one-line blocks render, *Then* row pitch is 32dp ±1 and the handle hit box is 32x32.
- *Given* `TIGHT_ON_POINTER`, *When* `pointerClass = COARSE`, *Then* the handle is 48x48 and pitch equals Comfortable; *When* `FINE`, *Then* the handle is 24x24 and pitch is 28dp ±1.
- *Given* dense metrics and selection mode, *When* measured, *Then* the pitch is unchanged (Material minimum size does not reopen the row).
**Files**: `UI/density/ResolveMetrics.kt`, `UI/components/BlockGutter.kt`, `UI/components/QueryBlock.kt`, `AUT/ui/components/BlockRowHeightTest.kt`

##### Task 2.2.1a: Token sets and Material containment (M)
- Tune the starting values from the gate table (G12); scope any `LocalMinimumInteractiveComponentSize` override to block rows only, and only if 0.1.1 showed it is needed.
- Files: as above

##### Task 2.2.1b: Caret, bullet and checkbox hit boxes (S)
- The collapse caret is an 18dp clickable `Icon`. Give it, the bullet's lasso target and the selection checkbox a hit box of at least 24x24dp in every format. A layout modifier measures 24dp and reports today's size, so no text or row moves. Test the measured hit bounds, not Compose's touch expansion.
- Files: `UI/components/BlockGutter.kt`, `AUT/ui/components/BlockRowHeightTest.kt`

#### Story 2.2.2: Hidden handle with other ways to reorder
**Acceptance Criteria**:
- *Given* `HIDDEN_HANDLE`, `COARSE`, `READING`, *When* a page renders, *Then* no "Drag to move" node exists and pitch is 28dp ±1.
- *Given* the same, *When* `EDITING`, *Then* handles are 48x48.
- *Given* a focused parent with two children, *When* toolbar Move Down is tapped, *Then* the parent and both children move together (verifies the existing button; fix if not).
- *Given* any format and a screen reader, *When* a row's actions are listed, *Then* Move up, Move down, Indent, Outdent are present and work.
- *Given* the first sibling (Move Up) or last sibling (Move Down), *When* the toolbar button or screen-reader action is used, *Then* nothing moves and "No sibling to move past" is shown and announced.
- *Given* `HIDDEN_HANDLE`, *When* Settings or the first switch to it is shown, *Then* the text says where reordering went.
- *Given* `HIDDEN_HANDLE`, *When* selection mode starts, *Then* each checkbox replaces the bullet and no text left edge or row top moves more than 1dp.
- *Given* `HIDDEN_HANDLE` and auto-relax on, *When* "b10" is focused in Reading, *Then* the row is at least 48dp, grown below the text, with no handle and unchanged wrapping.
**Files**: `UI/components/BlockGutter.kt`, `BlockItem.kt`, `MobileBlockToolbar.kt`, `AUT/ui/components/HiddenHandleReorderTest.kt`

##### Task 2.2.2a: Handle visibility (S)
- Visibility comes from metrics; the handle node is never added or removed while a gesture runs.
- Files: `UI/components/BlockGutter.kt`, `UI/density/ResolveMetrics.kt`, `CT/ui/density/ResolveMetricsTest.kt`

##### Task 2.2.2b: Accessibility actions and toolbar check (M)
- `customActions` on the row in all formats; test subtree movement.
- Files: `UI/components/BlockItem.kt`, `UI/components/MobileBlockToolbar.kt`, `AUT/ui/components/HiddenHandleReorderTest.kt`

#### Story 2.2.4: Owner phone check (gate G18, blocks Phase 3)
Runs after Story 2.2.2; it also needs the Settings section (2.3.1) so formats can be picked. No Phase 3 story starts until it is recorded as passed.
**Acceptance Criteria**:
- *Given* an APK and a web build from the branch, *When* the owner reads and edits real long notes on a phone in Compact and in "Compact, no handle", *Then* `owner-verification.md` records: wrong-line taps, accidental drags, long-press drag to the intended spot (Compact), toolbar reorder (no handle), and whether the notes are noticeably easier to read.
- *Given* a failed item, *Then* tokens are changed and the check repeated.
**Files**: `project_plans/page-density/implementation/owner-verification.md`

##### Task 2.2.4a: Build and checklist (S)
- `bazel build //androidApp:android_app --config=android`, `scripts/serve-web.sh`, the checklist above. Wall-clock blocker: the owner.
- Files: as above

#### Story 2.2.3: The density target holds
**Acceptance Criteria**:
- *Given* 100 one-line blocks in `PageView` at 360x780dp, *When* fully visible blocks are counted in `COMFORTABLE` and in `HIDDEN_HANDLE` reading, *Then* the ratio is at least 1.5 (also asserted for `COMPACT`).
- *Given* a 1280x800dp desktop window with `FINE`, *When* counted, *Then* `COMPACT` is at least 1.5x `COMFORTABLE`.
- The metric is stated at font scale 1.0; at 2.0 the test asserts only that no text is clipped.
- *Given* the long-note fixture (0.1.1) at both sizes, *When* each format renders, *Then* the test reports fully visible text lines per format and asserts the densest meets the G17 target. This is separate from the one-line 1.5x criterion.
**Files**: `AUT/ui/screens/PageDensityCountTest.kt`, `AUT/ui/components/LongNoteFixture.kt`

##### Task 2.2.3a: Phone and desktop count tests (M)
- Desktop case runs in Robolectric at `w1280dp-h800dp` with `DensityContext(pointerClass = FINE)`.
- Files: as above, `AUT/AllAndroidUnitTests.kt`

### Epic 2.3: Settings

#### Story 2.3.1: "Page density" section
**Acceptance Criteria**:
- *Given* Settings > Editor, *When* opened, *Then* a radio row per shipped format (labels from the glossary) with a one-line effect description ("More blocks per screen; smaller drag targets"), switches "Make the line I am editing roomier" and "Tap text to edit while reading" (from slice (c)), and a preview of nested, heading, wrapped and task rows.
- *Given* the section, *Then* "Compact" and "Compact, no handle" each show "Touch targets below 48dp." and the other two do not.
- *Given* the preview, *When* Compact is picked, *Then* preview and open page change at once; table density is unchanged.
**Files**: `UI/components/settings/EditorSettings.kt`, `DensitySettingsSection.kt`, `SettingsDialog.kt`, `AUT/ui/components/settings/DensitySettingsTest.kt`

##### Task 2.3.1a: Section, preview, wiring (M)
- Preview uses the real row composable. Do not copy the no-op "Wide Mode" row.
- Files: as above

### Epic 2.4: Switching from the page

#### Story 2.4.1: Quick switch and commands
**Acceptance Criteria**:
- *Given* an open page, *When* the top-bar density menu (compact and desktop layouts) picks "Compact", *Then* the page changes without opening Settings.
- *Given* the command palette, *When* "Page density: Compact" runs, *Then* the same.
- *Given* default settings, *When* the top bar renders, *Then* existing goldens are unchanged (the entry lives in the overflow menu on compact windows and the View menu on desktop, which has no overflow).
- *Given* persisted mode `EDITING`, *When* any format is picked (Settings, menu or palette), *Then* mode becomes `READING` and the page shows the picked format. Text focus is kept if Reading allows edits, else cleared.
**Files**: `UI/components/TopBar.kt`, `UI/StelekitViewModel.kt`, `AUT/ui/DensityQuickSwitchTest.kt`

##### Task 2.4.1a: Menu and commands (M)
- Files: as above

#### Story 2.4.2: A switch keeps your place
**Acceptance Criteria**:
- *Given* "b40" first visible, *When* the format changes, *Then* its text top is unchanged ±1dp; same in Journals across a day boundary; at the list ends it is as close as scroll limits allow.
- *Given* a drag in progress, *When* a format or mode change is requested (Settings, menu, palette, button, shortcut or Back), *Then* it applies on release (`MetricsFreeze`), after the drop has completed under the state the drag started in.
**Files**: `UI/density/DensityAnchor.kt`, `UI/screens/PageView.kt`, `UI/screens/JournalsView.kt`, `UI/components/BlockList.kt`, `AUT/ui/screens/DensityAnchorTest.kt`

##### Task 2.4.2a: Anchor controller (M)
- `DensityController.requestDensityChange` with the mechanism from spike 0.3.1; add `LazyListState` to `PageView`; anchor on the nearest surviving block if the anchor disappears.
- Files: `UI/density/DensityAnchor.kt`, `UI/density/DensityController.kt`, `UI/screens/PageView.kt`, `AUT/ui/screens/DensityAnchorTest.kt`, `kmp/modules_manifest.bzl`

##### Task 2.4.2b: Journals and freeze (M)
- Files: `UI/screens/JournalsView.kt`, `UI/components/BlockList.kt`, `AUT/ui/screens/DensityAnchorTest.kt`

---

## Phase 3: Reading, Editing, relax while editing

### Epic 3.1: Mode and button

#### Story 3.1.1: Mode state and opened-for-editing (gate G9)
**Empty page**: decided once per visit, only after the page's content has loaded (`isContentLoaded`, not in `loadingPageUuids`, and `BlockStateManager.blocks` has an entry for it). Empty means no blocks, or a single block with blank content and no children (one blank bullet). Until then the page is not flagged.
**Acceptance Criteria**:
- *Given* a non-empty page whose blocks have not loaded yet, *Then* it is not flagged, before or after they arrive. *Given* a page whose only block is a blank bullet, *Then* it is flagged.
- *Given* mode `EDITING` persisted and tap-to-edit on, format not Comfortable, *When* the app restarts, *Then* `EDITING`. *Given* tap-to-edit off, *Then* `READING`.
- *Given* `COMPACT`, `READING`, tap-to-edit off, *When* an empty new page, an empty today's journal or quick capture opens, *Then* a tap on it types, spacing stays Compact, the stored mode stays `READING`, and no keyboard opens until the tap.
- *Given* that page, *When* the first text is typed, *Then* the flag holds for the rest of the visit; it is dropped on leaving the page.
- *Given* a non-empty today's journal, *Then* it is not opened for editing.
- *Given* the journals view with an empty today, *Then* only today's entry has the flag and every entry uses the picked format.
- *Given* format picked as Comfortable with tap-to-edit on (button hidden), *Then* persisted mode is set to `READING`.
- *Given* the journals view, *When* more days load after a switch, *Then* they use the current mode.
**Files**: `UI/density/DensityPreferences.kt`, `UI/density/DensityController.kt`, `UI/density/InteractionCapabilities.kt`, `UI/screens/PageView.kt`, `UI/screens/JournalsView.kt`, `CT/ui/density/DensityPreferencesTest.kt`

##### Task 3.1.1a: State, `effectiveInteraction` and defaults (S)
- Files: as above

#### Story 3.1.2: Button, shortcut, exits (gates G7, G8)
**Acceptance Criteria**:
- *Given* format `COMPACT`, *When* the page renders at 360dp and on desktop, *Then* a toggle "Editing mode" (constant label, pressed state = persisted mode) is in the top bar: a 48dp target on compact windows; on desktop an icon-and-label button 32dp high after the navigation buttons, in the 40dp row. A wide window with a `COARSE` pointer raises that row to 48dp while the button is shown.
- *Given* `COMFORTABLE` and tap-to-edit on, *When* it renders, *Then* no button (goldens unchanged).
- *Given* focus in a block and no autocomplete open, *When* Escape is pressed, *Then* the field blurs and mode stays. Today Escape only closes autocomplete (`BlockEditor.kt:307`), so this is new behaviour.
- *Given* `EDITING` entered in this session with the button visible, no focus, *When* Escape or Android Back is used, *Then* mode becomes `READING`. *Given* a mode restored from disk, *Then* Escape and Back are not intercepted and Back navigates.
- *Given* the editor is focused, *When* the button is tapped, *Then* mode goes to `READING`, not back to `EDITING`; the keyboard hides and `requestEditBlock(null)` ran.
- *Given* Ctrl/Cmd+Alt+E or the palette command, *Then* the mode toggles; the change is announced to screen readers.
- *Given* mode `EDITING`, *Then* a 2dp accent line shows under the top bar as well as the pressed button; in `READING` there is none.
- *Given* `EDITING`, or a focused block, *Then* the block toolbar (`EditorToolbar`, pages and journals) has a "Done" button. In `EDITING` it sets `READING` and clears focus; in `READING` it only clears focus. Pending text is kept.
**Files**: `UI/components/TopBar.kt`, `UI/components/MobileBlockToolbar.kt`, `UI/components/EditorToolbar.kt`, `UI/screens/PageView.kt`, `UI/GraphContentActiveShell.kt`, `UI/StelekitViewModel.kt`, `AUT/ui/InteractionModeButtonTest.kt`

##### Task 3.1.2a: Button and indicators (M)
- Pressed state plus a 2dp accent line under the top bar while Editing (handles alone are no cue: Reading formats show them too); not colour alone.
- Files: `UI/components/TopBar.kt`, `UI/screens/PageView.kt`, `AUT/ui/InteractionModeButtonTest.kt`

##### Task 3.1.2c: Done button (S)
- Files: `UI/components/MobileBlockToolbar.kt`, `UI/components/EditorToolbar.kt`, `AUT/ui/InteractionModeButtonTest.kt`

##### Task 3.1.2b: Shortcut, command, Escape and Back (M)
- Failing test first for Escape. `BlockEditor` calls `requestEditBlock(null)` and returns focus to the page root; `onGraphKeyEvent` (`App.kt`) handles the later Escape, so it does not depend on `PageView.onKeyEvent`.
- Back handler ordered after `goBack`, before dialog handlers, enabled only under the condition above; verify the chord is free and listed in the shortcut help.
- Files: `UI/components/BlockEditor.kt`, `UI/App.kt`, `UI/GraphContentActiveShell.kt`, `UI/StelekitViewModel.kt`, `UI/screens/PageView.kt`

#### Story 3.1.3: Mode switch keeps text and place
**Acceptance Criteria**:
- *Given* "hello" typed and the mode switched at once, *When* the debounce elapses, *Then* disk and repository contain "hello"; undo history is intact.
- *Given* "b40" being edited at y=300dp, *When* switching mode, *Then* its text stays at 300dp ±1dp, or as close as scroll limits allow (leaving Editing near the top of a page).
- *Given* a pending disk conflict, *When* switching, *Then* it is still shown.
**Files**: `UI/density/DensityAnchor.kt`, `UI/StelekitViewModel.kt`, `AUT/ui/ModeSwitchSafetyTest.kt`

##### Task 3.1.3a: Anchored, lossless switch (M)
- Do not cancel pending saves; clear focus before changing mode (IME composing, open autocomplete).
- Files: as above

### Epic 3.2: Read-only Reading (`tapToEdit` off, gate G2)

#### Story 3.2.1: User edits go through one gated port
**Acceptance Criteria**:
- *Given* `ReadOnly`, *When* edit, delete, cut, move, split, merge, indent, outdent or reorder is requested through `PageIntentGate`, *Then* content is unchanged, a `Job`-returning call gets an already completed `Job`, and the "Turn on Editing mode to make changes" hint is posted.
- *Given* the same, *When* undo, redo, the new-block command (`addNewBlock`), paste or file drop on the page is invoked, *Then* mode switches visibly to `EDITING`, then the command runs.
- *Given* the same, *When* flashcard review, camera, voice, attachment, sync or share writes, *Then* the write succeeds.
- *Given* a focused block, *Then* window-level commands (toolbar, shortcuts, palette) pass, whichever page it is on.
- The app gate computes `effectiveInteraction` with the flag of the page on screen (journals: today's entry), so on an opened-for-editing page undo, palette commands and table controls work without a mode switch.
- Tables are gated when editing opens (inline edit, sheet, Maximize, "edit as markdown"), never at commit: `TableCommitter` and the table undo host take the ungated adapter, so a typed cell is not dropped if the mode changes while it is open.

**Write entry points** (paths under `UI/`, found by search, not by running):

| Entry point | Disposition |
|---|---|
| `addBlockToPage`, from the tail area and "Click to write..." (`components/PageContent.kt:89,152`; `PageView.kt:506`, `JournalsView.kt:248`) | Blocked in `ReadOnly` (hint, completed `Job`): a tap, not a command. It passes on an opened-for-editing page, which is not `ReadOnly` |
| `screens/PageView.kt` row callbacks (`:506-537`), key handlers (`:250-270`), suggestion navigator (`:579`), tag accept (`:628,:635`) | Gated (page's gate) |
| `screens/JournalsView.kt` row callbacks, today through `JournalsViewModel` (`:225-248`; `screens/JournalsViewModel.kt:153-193` calls the manager directly), navigator (`:310`), tag accept (`:353-360`) | Gated (per-day gate): each day entry calls the `PageIntents` built for its page, not the view model; delegated edit methods left without a caller are deleted |
| `components/EditorToolbar.kt` (takes `PageIntents` instead of `BlockStateManager`) | Gated (app gate) |
| Global undo/redo (`GraphContentActiveShell.kt` key handlers), palette undo/redo/format/todo (`StelekitViewModel.kt:286,292,2435,2442`), `CommandManagerCoordinator.kt:33` | Gated (app gate; switch then run for undo/redo) |
| Table commit queue, table undo host, sheet port, "edit as markdown" (`GraphContentActiveShell.kt:343,356,809`, `components/sheet/TableCommitter.kt`); Maximize (`components/TableBlock.kt:88-90`) | Gated at open: controls hidden in `ReadOnly` (inline edit off, no sheet owner, no Maximize). Commits and table undo from an already open editor are not gated |
| Archive URL (`GraphContentActiveShell.kt:311-316`), annotate inline image (`annotate/ExistingImageAnnotationOpener.kt:121`) | Hidden in `ReadOnly` (the `Local*Action` is null) |
| References "Link" (`components/ReferencesPanel.kt:195`, writes directly) | Hidden when the page is `ReadOnly` |
| Image and sketch-embed removal (`components/BlockItem.kt:559-649`) | Hidden; they call `onContentChange`, which is also gated |
| File drop (`GraphContentCameraCapture.kt` `onFileDrop`, attached in `PageView.kt`) | Switch then run |
| Camera, voice, attach, sketch capture (`GraphContentCameraCapture.kt`, `GraphContentBootstrapEffects.kt:92`) | Exempt: explicit add-content commands |
| Unlinked-reference suggestions: `proposeLlmSuggestion` from the page scan (`screens/PageView.kt:170-200`) and `TagSuggestionViewModel` (`GraphContentTagVoiceSetup.kt:95`, incl. the `JournalsView` scan banner); accept writes through `llmSuggestionWriter` (`LlmSuggestionCoordinator.kt`) | Exempt: proposing is in memory only; accept happens on its own review screen |
| `FlashcardsScreen.kt:45,53`, `screens/GlobalUnlinkedReferencesViewModel.kt:189`, annotation editor, conflict resolution | Exempt: their own screens or dialogs, not page reading |
| `StelekitViewModel.requestEditBlock`, `addNewBlock` and the other block methods (`:1117-1290`) | Not gated: no UI caller found; they write `uiState.editingBlockId`, not the manager's focus. 3.2.1a re-checks and stops if a caller exists |

**Files**: `UI/state/PageIntents.kt`, `UI/state/PageIntentGate.kt`, `UI/density/InteractionCapabilities.kt`, `UI/state/BlockStateManager.kt`, `CT/ui/state/PageIntentGateTest.kt`, `AUT/ui/ReadOnlyWriteGateTest.kt`

##### Task 3.2.1a: Port and gate (M)
- `PageIntents`, an adapter over `BlockStateManager`, `PageIntentGate`; each method is one of pass, block, or switch-then-run; test every method in the three `Interaction` states.
- Files: `UI/state/PageIntents.kt`, `UI/state/PageIntentGate.kt`, `UI/density/InteractionCapabilities.kt`, `CT/ui/state/PageIntentGateTest.kt`, `kmp/src/commonTest/kotlin/BUILD.bazel`, `kmp/modules_manifest.bzl`

##### Task 3.2.1b: Wire the callers (M)
- Route every "Gated" row of the table through a gate. `JournalsView` takes an `intentsFor(pageUuid): PageIntents` factory and calls the gate itself for user edits; `JournalsViewModel` keeps loading, selection and focus.
- Files: `UI/screens/PageView.kt`, `UI/screens/JournalsView.kt`, `UI/screens/JournalsViewModel.kt`, `UI/components/EditorToolbar.kt`, `UI/GraphContentActiveShell.kt`, `UI/StelekitViewModel.kt`, `UI/CommandManagerCoordinator.kt`, `AUT/ui/ReadOnlyWriteGateTest.kt`

#### Story 3.2.2: Gestures and controls in read-only Reading
**Acceptance Criteria**:
- *Given* read-only Reading, *When* a link, caret, or text selection/copy is used, *Then* it works; *When* body text is tapped, *Then* a message "Turn on Editing mode to make changes" appears and nothing focuses; there is no drag handle.
- *Given* a block selection, *When* the page becomes read-only, *Then* the selection clears.
- *Given* the same, *When* a suggestion "Link", table inline edit, table Maximize or "edit as markdown", image removal or annotation, URL archive or unlinked-reference "Link" is tried, *Then* it is hidden or does nothing.
- *Given* a screen reader, *When* a row's actions are listed, *Then* "Edit" switches to Editing and focuses that block.
**Files**: listed per task

##### Task 3.2.2a: Rows and keys (M)
- Files: `UI/components/BlockList.kt`, `UI/components/BlockItem.kt`, `UI/screens/PageView.kt`, `AUT/ui/ReadOnlyWriteGateTest.kt`

##### Task 3.2.2b: Tables, images, references, shell (M)
- Files: `UI/components/sheet/InlineTableBlock.kt`, `UI/components/TableBlock.kt`, `UI/components/BlockItem.kt`, `UI/components/ReferencesPanel.kt`, `UI/GraphContentActiveShell.kt`

#### Story 3.2.3: Empty pages
**Acceptance Criteria**:
- *Given* read-only Reading and a page opened while empty (3.1.1), *Then* "Click to write..." shows as today and the tail area adds a block.
- *Given* read-only Reading and a page that becomes empty during the visit without the flag (external reload, tap-to-edit switched off), *Then* "Empty page" and an Edit button; the tail area creates no block (`addBlockToPage` is blocked, 3.2.1).
**Files**: `UI/components/PageContent.kt`, `AUT/ui/ReadOnlyWriteGateTest.kt`

##### Task 3.2.3a: Empty and tail states (S)
- Files: as above

#### Story 3.2.4: Tick a task in read-only Reading (gate G10)
**Control** (new; today the marker is coloured text, `MarkdownEngine.kt:251`): in `ReadOnly` only, a leading `TODO`, `DOING` or `DONE` marker is not drawn as text and a checkbox takes its place before the first line: a drawn 16dp glyph (checked for `DONE`, unchecked otherwise) in a 24x24dp hit box with `Role.Checkbox`, 4dp before the text. Not Material `Checkbox`, which may reserve 48dp. 24dp fits the 28dp one-line row. Other markers stay as text. Entering or leaving `ReadOnly` may rewrap the line.

**Acceptance Criteria**:
- *Given* `HIDDEN_HANDLE` metrics, *When* a one-line task renders in `ReadOnly`, *Then* the row pitch stays 28dp and the hit box is at least 24x24dp.
- *Given* a block "TODO buy milk" in read-only Reading, *When* its checkbox is tapped, *Then* content becomes "DONE buy milk", it saves, undo restores it, the mode stays `READING`, and the row height is unchanged.
- *Given* any other state, *Then* the block renders as today.
**Files**: `UI/components/BlockViewer.kt`, `UI/components/MarkdownEngine.kt`, `UI/state/BlockStateManager.kt`, `AUT/ui/ReadingTaskToggleTest.kt`

##### Task 3.2.4a: Write path and checkbox (M)
- `PageIntents.toggleTask`, allowed in `ReadOnly`: does not depend on an editor's `textFieldValue` and uses the same version, debounce and undo pipeline.
- Files: as above, `UI/state/PageIntentGate.kt`

### Epic 3.3: Relax while editing

#### Story 3.3.1: Focused row gets larger targets (gates G4–G6)
**Rules**: the focused row grows only below its text top. A row that was relaxed shrinks in the same pass as the focus move only if that cannot move the tapped line. Above the tapped line: the scroll offset is at least the height it loses, so scroll compensates exactly. Below it: the scroll offset is 0, or the remaining forward scroll plus any height gained in the same pass is at least the height released (otherwise `LazyColumn` clamps at the end and the line moves down; inferred from layout, for spike 0.3.1). Otherwise it stays relaxed (held) and is re-checked on later focus moves; editing ending releases all.
**Acceptance Criteria**:
- *Given* `COMPACT`, `READING`, auto-relax on, *When* "b10" is focused, *Then* its handle height is 48dp, all other rows stay 32dp pitch, and b10's text left, top (±1dp) and wrapping are unchanged.
- *Given* scroll offset 0 and focus on "b5", *When* "b12" below is tapped, *Then* b12's text does not move and b5 stays relaxed. Also on a page shorter than the viewport.
- *Given* an offset larger than the delta, the same move, *Then* b5 returns to 32dp and b12's text does not move.
- *Given* focus on "b12", a non-zero offset and at least the delta of forward scroll left, *When* "b5" above is tapped, *Then* b12 shrinks and b5's text does not move.
- *Given* the list scrolled to within the height delta of its end and a focus move that would release more height below the tapped line than it gains, *Then* the row is held and the tapped line does not move.
- *Given* Enter or arrow navigation or an autocomplete popup, *When* focus moves, *Then* no frame shows all rows dense in between. A move between rows swaps in one pass; only focus going to none (from `editingBlockUuid`) waits about 300ms before restoring.
- *Given* editing ends near the top or end of a page, *Then* rows may move by up to the released height; no pointer is down and nothing is being aimed at.
- *Given* a pointer down (drag, lasso, selection), *Then* no metrics change until release.
- *Given* auto-relax off or format Comfortable, *Then* nothing moves on focus.
- Changes are instant, no animation.
- *Given* the keyboard or block toolbar would cover the focused line, *Then* the page scrolls up just enough to show it; this overrides the no-movement rules.
**Files**: `UI/components/BlockList.kt`, `UI/density/DensityAnchor.kt`, `UI/density/DensityController.kt`, `UI/density/ResolveMetrics.kt`, `AUT/ui/components/RelaxWhileEditingTest.kt`

##### Task 3.3.1a: Per-row override (M)
- `BlockList` calls `resolveMetrics(context, FOCUSED)` for the edited and held rows; test root positions first.
- Files: `UI/components/BlockList.kt`, `AUT/ui/components/RelaxWhileEditingTest.kt`

##### Task 3.3.1b: Hold and release, debounce, freeze (M)
- Cases at scroll offset 0 and two-row moves; include the keyboard-opening case on the phone render; `MetricsFreeze` in `DensityController` for all gestures.
- Files: `UI/density/DensityAnchor.kt`, `UI/density/DensityController.kt`, `UI/components/BlockList.kt`, `AUT/ui/components/RelaxWhileEditingTest.kt`

---

## Phase 4: Verify

### Epic 4.1: Every format keeps behaviour

#### Story 4.1.1: Behaviour matrix
**Acceptance Criteria**:
- *Given* each of the four formats, *When* edit, reorder of row 5, collapse, selection and lasso are exercised, *Then* each gives the same result as in Comfortable. Reorder is by drag where a handle shows, and by toolbar and screen-reader actions in every format; "Compact, no handle" is not required to drag while Reading (G16).
- One phone and one desktop-size capture per format, plus Editing mode; wrapped, heading, deep-nested (level 8), large-font (2.0) and RTL cases opened and checked.
**Files**: `AUT/ui/components/DensityBehaviorMatrixTest.kt`, `AUT/ui/components/PageDensityRenderTest.kt`, `JT/ui/screenshots/MobileScreenshotTest.kt`

##### Task 4.1.1a: Parameterised behaviour tests (M)
- Keep the 48dp assertion for Comfortable.
- Files: as above plus `AUT/AllAndroidUnitTests.kt`

##### Task 4.1.1b: Renders (S)
- `scripts/screenshots.sh record android`; open every PNG; confirm existing desktop goldens unchanged. Re-record the 0.1.1 baselines if G13 or G14 changed a captured state, and say which.
- Files: `AUT/ui/components/PageDensityRenderTest.kt`, `kmp/src/androidUnitTest/snapshots/images/`

##### Task 4.1.1c: Contrast test (S)
- Compute text and icon contrast from the theme colours, at least 4.5:1 in light, dark and stone, including on the focused-row tint. A failing pair is fixed in the tint or colour, not the threshold.
- Files: `CT/ui/density/DensityContrastTest.kt`, `kmp/src/commonTest/kotlin/BUILD.bazel`

#### Story 4.1.2: Long pages
**Acceptance Criteria**:
- *Given* 2 000 blocks, *When* the format switches and when focus moves between rows, *Then* times are recorded before and after this feature, focus moves recompose only the two affected rows (recomposition report), and the bounds map is not copied per row.
- *Given* the same page, *When* scrolled by the same script on desktop (`./dev.sh`, JFR) before and after the feature, *Then* Comfortable p95 frame time is within 5% of the pre-feature run, and Compact p95 is within 10% of Comfortable or under 16.7ms. Thresholds are planner-chosen; medians of three runs. Robolectric is not used for frame time. `BlockList` is a plain `Column`, so record the draw cost difference.
- *Given* the same page, *When* focus moves, *Then* the handler to next idle takes under 100ms in the same harness.
**Files**: `AUT/ui/components/DensityLargePageTest.kt`

##### Task 4.1.2a: Measure and fix (M)
- Recomposition and bounds-copy checks in this test; frame times from the desktop JFR run, recorded in `implementation/owner-verification.md`.
- Files: `AUT/ui/components/DensityLargePageTest.kt`

### Epic 4.2: Real platforms

#### Story 4.2.1: Web and device
**Acceptance Criteria**:
- *Given* `scripts/serve-web.sh`, *When* viewed at 390px and desktop width in each format, *Then* screenshots show no clipping and the pointer class is right.
- *Given* the owner's phone or `Pixel_Fold`, *When* using Compact and Hidden handle, *Then* the owner records mis-taps, long-press drag, keyboard with relax, Back, and TalkBack move actions. iOS is owner-only.
- README and `bazel test //kmp:detekt`, `//kmp:jvm_tests`, `android_unit_tests`, `bazel build //kmp:web_app` pass.
**Files**: `project_plans/page-density/implementation/owner-verification.md`

##### Task 4.2.1a: Web check and device checklist (S)
- Files: as above

---

## Effort estimate

Bands and weights INFERRED (ESTIMATION.md); output share assumed 12%, so CU is about raw x 1.5 (in + 5 x out, ignoring cache discounts, so an upper figure).

| Stories | Tasks | Classes | Raw tokens | CU | Wall-clock blocker |
|---|---|---|---|---|---|
| 0.1.1 | 2 | S, S | 0.11M | 0.16M | |
| 0.2.1, 0.2.2 | 3 | S, M, S | 0.24M | 0.36M | G13 |
| 0.3.1 | 1 | M | 0.13M | 0.20M | |
| 1.1.1 | 2 | S, S | 0.11M | 0.16M | |
| 1.2.1–1.2.4 | 6 | M, S, S, S, XS, M | 0.45M | 0.67M | |
| 1.3.1, 1.4.1 | 3 | M, S, M | 0.31M | 0.46M | G14 |
| 2.1.1 | 1 | S | 0.06M | 0.09M | G0 mockups |
| 2.2.1–2.2.4 | 6 | M, S, S, M, M, S | 0.57M | 0.85M | G1, G3, G12, G17; G18 owner phone check |
| 2.3.1, 2.4.1, 2.4.2 | 4 | M, M, M, M | 0.52M | 0.78M | |
| 3.1.1–3.1.3 | 5 | S, M, M, S, M | 0.51M | 0.76M | G7–G9 |
| 3.2.1–3.2.4 | 6 | M, M, M, M, S, M | 0.71M | 1.06M | G2, G10 |
| 3.3.1 | 2 | M, M | 0.26M | 0.39M | G4–G6 |
| 4.1.1, 4.1.2, 4.2.1 | 5 | M, S, S, M, S | 0.43M | 0.64M | owner device pass |
| **Total** | **46** | | **4.41M** | **6.6M** | |

With the verification multiplier (x1.5–2): **10–13M CU, Large band**. The added editing modes and four formats put it in Large, as `requirements.md` now records.

- **Critical path (agent waves)**: 0.x in parallel → 1.1 → 1.2 → 1.3/1.4 → 2.1 → 2.2 → 2.3/2.4 → owner phone check (2.2.4) → 3.1 → 3.2 → 3.3 → 4.x (11 waves). `BlockList.kt`, `BlockGutter.kt` and `BlockItem.kt` tasks run one at a time.
- **Overrun checkpoint**: report if spend exceeds completed stories' estimate by 25%.
- **Wall-clock blockers**: owner mockup review and gates (Tyler); device and iOS checks (Tyler); CI runs.
