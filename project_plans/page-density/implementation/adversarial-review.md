# Adversarial Review: page-density

**Date**: 2026-12-29
**Verdict**: CONCERNS (re-review 2026-12-29; first pass was BLOCKED)

Method: plan read against `requirements.md`, the ADRs, research notes and source under `kmp/src/commonMain/kotlin/dev/stapler/stelekit/` (paths below are relative to it). Nothing was built or run; layout and geometry claims are from reading code.

Blockers 1 and 3 block Phase 3; blocker 2 blocks Story 3.2.1. Phases 0 to 2 can start.

## Blockers

- [x] **Persisted Editing mode and "open in Editing" rules can switch density off.** Editing always resolves to Comfortable (Story 1.1.1). G9 says new, empty and today's journal pages open in Editing, with one global mode, so read literally the Journals view (today on top) is never dense. Story 3.1.1 applies the rule only when `tapToEdit` is false, which contradicts G9. With Editing persisted, picking "Compact" from the menu (Story 2.4.1) also changes nothing. Recommendation: state one rule. Limit forced Editing to read-only Reading, decide whether it is a per-view override that leaves the stored mode alone, say what Journals does, and say what a format pick does while in Editing.
- [x] **The read-only gate in `BlockStateManager` cannot tell user edits from other writes.** Story 3.2.1 requires `edit` requested through `BlockStateManager` to be a no-op while voice, share and sync writes succeed. The same methods serve URL archiving (`appendToBlock`, `ui/GraphContentActiveShell.kt:315`), table commits (`updateBlockContent`, `:343`, `ui/components/sheet/TableCommitter.kt:88`), file drop (`addBlockWithContent`, `ui/GraphContentCameraCapture.kt:248`), attachments (`insertTextAtCursor`) and Flashcards (`updateBlockProperties`, `ui/FlashcardsScreen.kt:45`). A method-level gate either drops these silently or lets user edits through. The table sheet's Maximize button (`ui/components/TableBlock.kt:88-90`) and the tag-suggestion append and accept paths (`ui/screens/PageView.kt:579,628`) are also missing from Story 3.2.2. Recommendation: list every write entry point and classify it (user-edit or system), then gate by an explicit origin or a user-facing port the UI calls, not the shared methods. Define what a refused write returns.
- [x] **Auto-relax cannot keep the tapped line still at the top of a page.** Story 3.3.1 requires that with "b5" focused, tapping "b12" leaves b12's text where it is. Collapsing b5 pulls b12 up by the relaxed-minus-dense height (about 16 to 24dp), and compensation means scrolling back by that much, which is impossible at scroll offset 0 (short pages and the top of any page). ADR-003 admits the limit at list ends, but G4 defaults auto-relax on and the requirement asks that text not jump under the finger. Spike 0.3.1 only tests a scrolled "b40" with a page-wide change. Recommendation: pick a mechanism that works at offset 0 (keep the previous row's height until it can be removed without movement, or add compensating space above), or change the default and the AC. Add offset 0 and two-row focus moves to the spike, with a stated fallback if it fails; per-block lazy items has no story or estimate.

## Concerns

- [ ] **Hidden handle leaves selection and auto-relax undefined.** Story 0.2.2 centres the checkbox in "a box of the handle's size", which is not shown in this format, so selection either has no checkbox or shifts the text. Story 3.3.1 only specifies `COMPACT`; with no handle the focused row has nothing to grow. Recommendation: define both tokens sets and add `HIDDEN_HANDLE` acceptance criteria.
- [ ] **Escape does not leave the editor today.** The only `Key.Escape` in `ui/components/BlockEditor.kt:307` closes autocomplete. Story 3.1.2 assumes the first Escape blurs, and after blur nothing is focused, so `PageView.onKeyEvent` will not receive the second. `research/pitfalls.md` says Escape "already exits editing"; that looks wrong. Recommendation: add an explicit task with a window-level handler (`ui/App.kt`) and a test.
- [ ] **Back and Escape act on a mode the user may not see.** Mode persists across pages and restarts; the button is hidden in Comfortable with tap-to-edit on (G7). A stored Editing mode then swallows one Back with no visible effect. `research/pitfalls.md` warns against exactly this trap. Recommendation: enable the mode exit only when the button is visible and the mode was entered in this session.
- [ ] **A 48dp button does not fit the desktop top bar.** `ui/components/TopBar.kt` fixes the non-mobile row at `height(40.dp)`, and desktop has File/View menus, not an overflow menu. Story 3.1.2 and Story 2.4.1 assume otherwise. Recommendation: name the desktop location and target size.
- [ ] **Gates are not all "change a value".** Choosing "neighbours" or "whole page" (G5), a FAB (G7), per-platform defaults (G1, G2), per-page persistence (G9) or narrow Editing gutter (G16) each needs code and tests no task covers. The requirement asks mockups to resolve several of these. Recommendation: close G1 to G9 and G16 before Phase 2, or add tasks for the alternatives.
- [ ] **Default behaviour changes before the owner answers.** Stories 0.2.2 (G13) and 1.4.1 (G14) change today's behaviour on a default before any owner answer, while the header says Phases 0 and 1 need no owner input. The success metric says default layout is unchanged. Recommendation: get G13 and G14 answered first.
- [ ] **Performance requirement has no pass criterion.** Story 4.1.2 records times and "no new slow frames" without a threshold, frame source or test environment (Robolectric cannot measure frame time). `BlockList` is a plain `Column`, and dense formats put more rows on screen. Recommendation: set a number and measure with desktop JFR or a device macrobenchmark.
- [ ] **`blocks.forEach` has no `key()` in `ui/components/BlockList.kt`, and the gutter's `pointerInput` is keyed only on `useLongPress`.** Stale per-row gesture closures after a reorder are likely, not just possible, and the per-row metrics override adds positional state. Recommendation: make `key(block.uuid)` part of Task 0.2.1b and confirm with the reorder test.

## Minors

- Task 1.2.2 uses a "block padding token 2" that is not in the token table.
- Escape, Back and the shortcut work is listed under files that may not include the global key handler.
- New `ui/density/` directory needs a module assignment in `kmp/modules_manifest.bzl`; only Task 1.1.1a lists the manifest.
- `requirements.md` says Medium and the plan says Large; update one.
- Baseline captures recorded in Story 0.1.1 will need re-recording if G13 or G14 touch captured states.

## Re-review (2026-12-29)

**Verdict**: CONCERNS. All three blockers are resolved in the plan; no new blocker. Scope: the blockers and what their fixes introduced. The original Concerns and Minors were not re-checked. Checked against source by reading and search; nothing built or run.

### Blockers
1. **Editing mode switching density off: resolved.** G9, ADR-003, Stories 2.4.1, 3.1.1 and 3.2.3 and `ux.md` section 3 agree: empty pages get a session-only flag that changes no metrics, a format pick sets `READING`, restart restores Editing only with tap-to-edit on.
2. **Read-only gate: resolved.** The gate is now a UI-side decorator with a classified entry-point table (Story 3.2.1). The `BlockStateManager` callers found by search are in the table, and no outside caller of the `StelekitViewModel` block methods was found.
3. **Auto-relax at offset 0: resolved.** The row is held relaxed, with ACs, spike cases and a fallback. One mirrored case remains (first concern below).

### Concerns from the fixes (fix before the named story)
- [ ] **A shrink below the tapped line can still move it at the end of the scroll range** (3.3.1, spike 0.3.1). The rule says a row below the tapped one always shrinks safely. If the list is scrolled to within the height delta of its end, `LazyColumn` clamps and the tapped line moves down (inferred from layout, not run). Fix: also require at least the delta of remaining forward scroll, else hold; add this case to the spike and ACs.
- [ ] **The app gate has no opened-for-editing state** (3.2.1). On a flagged page the controls show, but undo, palette commands with no focus and table commits go through the app gate, which would read `ReadOnly`: undo would switch to Editing, and a table cell commit would be refused and lost. Fix: the app gate takes the current page's flag, and tables are gated when editing opens, not at commit.
- [ ] **Tail add-block is classified two ways** (3.2.1 vs 3.2.3). "New block" is switch-then-run, but the tail area on an emptied page "creates no block". State the class of `addBlockToPage` from the tail.
- [ ] **"Empty" is not tied to loaded content** (3.1.1). A page whose blocks have not loaded yet looks empty and would be flagged. Decide after load, and say whether a single blank bullet counts.
- [ ] **Unlinked-reference suggestion accept is not in the entry-point table** (`proposeLlmSuggestion`, started from the scan banner in `JournalsView`). Probably exempt as its own review surface; list it.

### Also noticed (missed in the first pass)
- [ ] `ui/components/MermaidBlock.kt` is in the `mermaid` module (`deps: []` in `kmp/modules_manifest.bzl`), below `ui_main` where `ui/density` goes. Task 1.2.2b cannot read the tokens there; apply the outer padding from `BlockItem.kt:454` or pass a parameter.
- [ ] Story 3.2.4 says "its checkbox is tapped", but the viewer draws `TODO` as coloured text (`MarkdownEngine.kt:252`); no task checkbox exists. Specify the new control: what replaces the marker, its size, and that it fits a 28dp row.
