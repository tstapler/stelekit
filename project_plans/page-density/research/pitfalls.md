# Pitfalls: page-density

Read from source on 2026-12-29; nothing was built or run. **[code]** = seen in the cited source. **[inferred]** = follows from the code or from Compose behavior, needs a test or device check.

Paths: `UI` = `kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui`.

## Findings that change the design

1. **The whole page is one lazy item.** `PageContent` is a single `item {}` (`UI/screens/PageView.kt:491-492`), and `BlockList` is a plain `Column` (`UI/components/BlockList.kt:413`). Journals put each day in one item. [code] A `LazyColumn` keeps `(item index, pixel offset)`, so after a live density change the same pixel offset shows a different block. [inferred] Scroll anchoring has to be block-based and written by us.
2. **Reorder drop math looks wrong today.** `dragState.pointerOffsetY` starts as the pointer's y *inside the drag handle* (`BlockGutter.kt:122-125`, `BlockList.kt:483-486`) and is compared with `blockBounds`, which are relative to the whole `Column` (`BlockList.kt:308-311, 571-575`). No row-top offset is added. [code] Dragging any block but the first would resolve targets as if the drag began at the top of the list. [inferred] The drag test found uses the first block (`JournalsViewUITest.kt:265-273`). Reproduce with a test that drags row 5 before attributing drag bugs to density.
3. **Rows already reflow mid-drag.** Dragging an unselected block enters selection mode (`BlockList.kt:480-481`), which swaps every other row's 48dp handle for an 18dp checkbox (`BlockGutter.kt:85-90`). [code] Rows shrink under the pointer while the drag runs. [inferred]

## Minimum interactive size

- The 48dp on the handle is our own `.size(48.dp)` (`BlockGutter.kt:106`), not a framework floor. [code]
- Compose expands pointer hit bounds of small targets to `ViewConfiguration.minimumTouchTargetSize` (48dp) without changing layout. A 24dp handle in a 24-28dp row gets hit areas overlapping the rows above and below; direct hits win, otherwise the nearest target. [inferred] A tap near a row edge can hit the neighbor's handle, and a touch scroll can start a drag (long-press on Android and iOS limits this).
- `assertHeightIsAtLeast` checks layout size, not the expanded hit area, so it neither proves nor disproves touch safety. [inferred]
- Material3 `Checkbox` with a click handler applies `minimumInteractiveComponentSize()`, but `.size(18.dp)` on it (`BlockGutter.kt:89`) constrains it. `IconButton(Modifier.size(32.dp))` in `QueryBlock.kt:146` is the same case. [inferred]
- The caret (18dp, `BlockGutter.kt:158-163`) and bullet (6dp with a lasso drag detector, `:175-197`) are already small targets whose expanded areas collide more as rows shrink.
- **Do not** set `LocalMinimumInteractiveComponentSize` or change the theme globally. It would shrink targets in settings, dialogs, table strips and sync UI, which many tests pin at 48dp. Scope density to a block-metrics `CompositionLocal` provided around the block list.

## View/edit metric mismatch

- Editing any block swaps in `BlockEditor` (`BlockItem.kt:363-365`), which always uses `bodyMedium` (`BlockEditor.kt:174`). Headings view at up to 28sp/34sp (`HeadingScale.kt`), so they already jump on focus. [code]
- The viewer renders markdown; the editor shows raw syntax. Wrapping and line count differ for links and emphasis. Code fences, tables, images and queries change height far more. [inferred]
- The 4dp vertical padding is duplicated (`BlockViewer.kt:257`, `BlockEditor.kt:221`, `HeadingBlock.kt:88`). Read all of these from one metrics object, or one gets missed.

## Edit-aware density

**Layout shift.** Relaxing the whole page moves the tapped line by (rows above x height delta): 20 rows x 24dp is about 480dp, enough to push it off a phone screen. Relaxing only the focused row moves nothing above it. [inferred arithmetic]

- Relax the focused row only, or prove block-anchored scroll compensation first. Within that row, keep the text's top edge fixed and add space below; rows are already `Alignment.Top` (`BlockItem.kt:333`).
- Whole-page relax: record the focused block's root y before the change and apply the delta in the same frame. Compensating in a later `LaunchedEffect` shows a visible bounce.

**Tap on the wrong line.**
- A tap starts editing with no character offset (`BlockViewer.kt:246`, `onClick()`), so placing the caret usually takes a second tap, which lands after the reflow. [code for the missing offset]
- With focused-row relax, tapping a row below the edited one collapses the old row and moves the target up. A quick second or double tap then hits the next line. [inferred]
- Never change metrics while a pointer is down. Apply on release or gesture end.

**Focus churn.** `onStopEditing` fires on focus loss (`BlockEditor.kt:213-215`). Enter, merge, autocomplete's filter field and toolbar actions move focus around. [code] Drive density from `editingBlockUuid` state, not focus events, and delay the restore briefly so block-to-block moves do not flash compact.

**IME and scroll.** Both screens apply `imePadding()` (`PageView.kt:238`, `JournalsView.kt:141`), and the focused text field brings its cursor into view. A density change on the same tap is a third movement. Do not animate density; apply it once, then let bring-into-view run. On exit, anchor on the edited block if visible, otherwise on the first visible block. Scrolling should not end edit mode.

**Drag starting mid-change.**
- Relaxing at drag start reflows under the finger, and `blockBounds` lag until each row re-reports position.
- If the change adds, removes or re-parents the handle node, its `pointerInput` is disposed and the drag is cancelled without `onDragEnd`; the comment at `BlockGutter.kt:78-84` records this exact failure (#238).
- Lasso hit-tests the live pointer against row bounds (`BlockList.kt:541-556`), so rows moving under a still pointer change the selection.
- Freeze density for the duration of any reorder, lasso or text-selection drag. For "drag counts as editing", use a reorder or selection mode entered *before* the drag, or enlarge only drop indicators and hit zones.

## Explicit Reading/Editing mode

**Decide what Reading means first.** "Dense layout" and "read-only" are different features. Many paths reach editing or mutate content without a text tap:

| Path | Where |
|---|---|
| Empty-page and trailing-area tap creates a block | `PageContent.kt:89, :152` |
| Undo/redo, Enter, split, merge, link insert call `requestEditBlock` | `BlockStateManager.kt:973` and its callers |
| Table "edit as markdown" | `GraphContentActiveShell.kt:809` |
| Page keys: Ctrl+V paste, Delete/Backspace and Ctrl+X on a selection | `PageView.kt` `onKeyEvent` |
| Drag reorder, long-press select, lasso | `BlockGutter.kt`, `BlockViewer.kt:268-293` |
| Tapping a page-name suggestion can rewrite the block while viewing | `BlockItem.kt:580-582` |

- If Reading is read-only, gate mutations in the state/ViewModel layer, not only the tap handler. A blanket no-op in `requestEditBlock` is not enough: `addBlockToPage` would still write a block, and undo would change content invisibly.
- If an edit command (shortcut, undo, "new block") may run in Reading, have it switch to Editing visibly, then run. Do not leave a focused editor in a page labelled Reading.
- External intents (share, voice capture, sync) write blocks without the user editing; keep them working.

**Unsaved edits and debounce.** Text is pushed to the state manager on each change (`BlockItem.kt:253-254`, `BlockEditor.kt:137-141`), then written after a 300ms plus a 500ms debounce (`BlockStateManager.kt:1311-1345`). [code] A mode switch loses nothing if it leaves those jobs alone; no flush is needed, and none should be cancelled (`cancelPendingDiskSave` is for conflicts). Traps:
- Removing a focused `BlockEditor` from composition may not fire its focus-loss callback, leaving `editingBlockUuid` set. Then `flushDeferredForeign` (`:990`) never runs and a held external table edit stays held. The switch must call `stopEditingBlock`/`requestEditBlock(null)` explicitly. [inferred]
- IME composing text and open autocomplete at switch time: clear focus first, then change mode; test with a CJK/predictive keyboard.
- A pending `DiskConflict` must still block or survive the switch.

**Keyboard/IME.** Entering Editing with no target block should not open the keyboard. Leaving must clear focus and hide it, or the keyboard stays up over a read-only page. Tapping the mode button can itself blur the editor first, so the button may observe "not editing" and toggle the wrong way; store mode separately from `editingBlockUuid`.

**Shortcuts.** `Ctrl+Shift+E` is already export (`PageView.kt` `onKeyEvent`). Escape already exits editing, clears selection and cancels drags; if it also leaves Editing mode, order those (innermost first). A single-letter shortcut must not fire while a text field has focus.

**Quick actions.** No tappable task checkbox was found in the viewer; TODO toggling goes through `todoToggleEvents`, collected only while the block is editing (`BlockItem.kt:247-254`). [code] "Tick a task in Reading" is therefore new work: a write path that does not depend on the editor's `textFieldValue`, goes through the same version/debounce/undo pipeline, and does not switch modes. The tick target in a dense row has the same overlap problem as the handle.

**Back gesture.**
- Android: add a handler for "Editing to Reading" after `goBack` and before the dialog and sidebar handlers (`GraphContentActiveShell.kt:465-477`; last registered wins). The IME consumes the first back itself.
- Web: the dispatcher takes the last *registered* enabled entry (`PlatformBackHandler.js.kt`), so composition order matters the same way. [code]
- iOS and desktop: `PlatformBackHandler` is a no-op; the button and Escape are the only exits. [code]
- If the mode persists across pages, do not trap back: an always-enabled handler would require an extra press on every page.

**Journals.** One `LazyColumn` holds many pages but there is one `editingBlockUuid`. Make the mode per view, not per day. Today's journal may be empty: in Reading it needs either a visible "tap to write" that switches modes, or it stays editable, or daily capture gains a step. Infinite scroll loads more days after a switch; they must inherit the current mode. Scroll anchoring must work across items.

**Persistence.** A mode that survives restart can strand a user who does not notice it: taps appear to do nothing. Show the state on the page and in the empty state. Keep mode (session state) separate from the density preference (setting), and define how it combines with auto-relax: recommended, mode picks the base density and auto-relax applies only on top of Reading.

## Lazy list on live switch

The Settings switch, runtime toggle and mode button all need the block anchor from finding 1. Also: every row's `onGloballyPositioned` copies the whole map (`blockBounds = blockBounds + ...`, `BlockList.kt:575`), so a page-wide reflow is O(n^2) on long pages. [code] With page-wide edit-aware density that happens on every focus change. Another reason to relax one row; otherwise switch to a `SnapshotStateMap` and measure.

## Drag, lasso, drop zones

- Drop zones are proportional with a 12dp child-zone floor (`BlockList.kt:113-119, 285`). On a 24dp row that leaves 6dp each for ABOVE and BELOW: hard to hit by touch. [code arithmetic] Make the floor density-aware, or use a smaller share on short rows.
- `BlockDragGhost` has a fixed -24dp offset (`BlockList.kt:594`), tuned to a 48dp handle.
- There is no auto-scroll, and `userScrollEnabled = false` during drag (`PageView.kt:286`). Dense rows put more targets on screen, which helps.
- A format that hides the handle removes the only reorder gesture. Long-press on the row already means select on some platforms and text selection on others (`BlockViewer.kt:208-290`), so the replacement needs its own gesture or mode, plus semantics actions. Editing mode is a natural place to show the handle.

## Platform differences

| Platform | Drag start | Watch for |
|---|---|---|
| Android | long-press | Accessibility scanners flag targets under 48dp; TalkBack |
| iOS | long-press (`iosMain/.../ModifierExtensions.ios.kt:11`) | Keyboard inset behavior may differ; no UI test coverage found, so owner device check |
| Web/WASM | immediate (`wasmJsMain/.../ModifierExtensions.js.kt:13`), phone browsers included | `useLongPressForDrag()` is **not** a touch detector. A "48dp on touch" format needs `PointerType` or a pointer media query |
| Desktop | immediate | Touchscreens exist; cross-block drag select is mouse-only (`BlockList.kt:381`) |

Switching density on the first pointer event of a new type is itself a layout shift under the finger. Decide the pointer class at startup, or apply a change only after the gesture ends.

## Tests and goldens

Asserts 48dp on the block gutter (will constrain any smaller handle):
- `kmp/src/jvmTest/kotlin/dev/stapler/stelekit/ui/screenshots/MobileScreenshotTest.kt:119-120` (`dragHandleHitArea_should_meetFortyEightDpMinimum...`). Keep it for the default format; add per-format expectations.

Behavior tests to parameterize by format (under `kmp/src/`):
- `jvmTest/kotlin/dev/stapler/stelekit/ui/components/BlockListDropZoneTest.kt` (pure math; add short rows)
- `jvmTest/.../ui/components/BlockListLassoSelectTest.kt`, `BlockItemGestureTest.kt`
- `jvmTest/.../ui/DragDropReorderTest.kt`, `OutlinerRegressionTest.kt`, `KeyboardShortcutTest.kt`
- `jvmTest/.../ui/screens/JournalsViewUITest.kt`, `PageViewUITest.kt`
- `jvmTest/.../testing/OutlinerMonkeyTest.kt`
- `androidUnitTest/.../ui/components/CrossBlockDragSelectTest.kt` (coordinate-based)

Other 48dp assertions (table, sheet, sync, nav, console, copy, annotate, sketch tests) should be untouched if density stays scoped to block rows. `TableInlineAffordancesTest` and `TableStripFlowTest` render inside blocks, so run them.

Goldens in `kmp/src/jvmTest/snapshots/images/` that show pages: `desktop_journals_{light,dark}`, `mobile_journals_{light,dark}`, `demo_journals_{light,dark}`, `journals_reproduction`. They run verifying in `//kmp/src/jvmTest/kotlin:jvm_screenshot_tests`. The default format must leave them byte-unchanged; a visible mode button would change them, so decide whether the default shows it. For other formats add one block-list fixture per format (phone and desktop, one theme) instead of multiplying every golden. Cover edit-aware behavior with assertions on the focused text's root y before and after, not with screenshots.

Where new tests go (repo `CLAUDE.md`): Compose behavior tests that do not need real pixels belong in `androidUnitTest` (Robolectric, listed in `AllAndroidUnitTests`), not `jvmTest`. UI changes also need a phone-size render and a web check before being called done.

## Design checklist

1. Block-scoped metrics object; no global minimum-size override; default equals today's numbers.
2. Block-anchored scroll on every density or mode change.
3. Edit relax: focused row, text top fixed, no animation, never while a pointer is down.
4. Density frozen during drags; node structure stable across formats within a gesture.
5. Verify and fix the drop-math offset (finding 2) and the mid-drag checkbox reflow (finding 3) first.
6. Pick touch behavior from pointer type, not platform.
7. Define Reading as read-only or layout-only; if read-only, gate mutations below the UI. Mode state is separate from focus state and from the density setting.
8. New tests: tapped line stays within 1dp on entering and leaving edit; row-5 drag lands correctly in each format; anchor block survives a live switch; type then switch mode at once and the text reaches disk; no mutation path works in a read-only Reading mode.
