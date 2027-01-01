# Architecture research: page density

Sources are code reading only. Nothing was built, run or measured, so every height below is computed from code (INFERRED), not measured. Paths are relative to `kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/`. `docs/ux/block-reorder-permutations.md:180` covers the 48dp handle.

## 1. Recommendation

**Tech debt: Refactor-first, narrowly scoped.** Spacing is spread as literals over at least ten files and the drag path appears to have coordinate defects that depend on row geometry, so threading a format through the existing code would multiply both. Do three steps first: (1) a `BlockMetrics` token object whose Comfortable values equal today's (existing goldens must not change), (2) test and fix the drag geometry in section 4, (3) make view and edit modes share metrics.

## 2. Inventory

### Block row

| Where | Value |
|---|---|
| `components/BlockItem.kt:296` indent guide | start `level*24+30`, width 1dp |
| `components/BlockItem.kt:318-319` drop indent | `level*24` |
| `components/BlockItem.kt:325,600` drop divider | 2dp (adds height during drag) |
| `components/BlockItem.kt:332` row | start `level*24`, top/bottom 2dp |
| `components/BlockItem.kt:361` "Loading..." | vertical 4dp |
| `components/BlockGutter.kt:89` selection checkbox | 18dp |
| `components/BlockGutter.kt:105-106` handle box | end 4dp, **48x48dp** |
| `components/BlockGutter.kt:142` handle icon | 18dp |
| `components/BlockGutter.kt:160-162` caret | 18dp, end 4dp (inside the 18) |
| `components/BlockGutter.kt:166-167` no-caret spacers | 18dp + 4dp |
| `components/BlockGutter.kt:180-181` bullet | end 12dp, top 10dp, 6dp |
| `components/BlockViewer.kt:257`, `BlockEditor.kt:221` | vertical 4dp |
| `components/BlockViewer.kt:252`, `BlockEditor.kt:174` text style | `bodyMedium` 14sp/20sp (`theme/Theme.kt`) |

Gutter width before text at level 0: 52 (handle) + 22 (caret slot) + 18 (bullet) = 92dp for leaves, 88dp for parents. With 24dp page padding each side, a 360dp phone leaves about 220dp for text, so the horizontal gutter also costs density through wrapping. The indent guide offset (+30) does not obviously match the bullet centre (about 77dp from the row start); verify on screen.

### Block types

| Where | Value |
|---|---|
| `components/HeadingScale.kt:19-24` | size/line sp. Compact: H1 22/28, H2 20/26, H3 18/24. Wider: 28/34, 21/28, 17/24. H4 16/22, H5 15/21, H6 14/20 |
| `components/HeadingBlock.kt:88` | vertical 4dp |
| `components/CodeFenceBlock.kt` | radius 4dp, padding 12dp, language label bottom 4dp, `bodySmall` |
| `components/BlockquoteBlock.kt:45,50,54` | vertical 4dp (plus the inner `WikiLinkText` 4dp), bar 3dp, gap 8dp |
| `components/OrderedListItemBlock.kt:50` | number column 32dp, no vertical padding |
| `components/ThematicBreakBlock.kt:27` | vertical 8dp |
| `components/TableBlock.kt:90,151,288-289` | maximize button min 48dp, border 1dp, cell padding Compact 6/0, Comfortable 10/4 (existing setting, out of scope) |
| `components/sheet/InlineTableBlock.kt:390,451-452` | buttons min 48dp; same cell padding |
| `components/ImageAnnotationBlockItem.kt:63-64,69` | vertical 4dp, gap 4dp, image max 200dp |
| `components/MermaidBlock.kt:211,216` | padding 12dp, label bottom 4dp |
| `components/QueryBlock.kt:125-127,146,155,208-218` | header 10/2dp, gap 8dp, IconButton 32dp, body 10/6dp, list max 320dp, gap 2dp, rows 3dp |

### Page, journals, references

| Where | Value |
|---|---|
| `screens/PageView.kt:289,300` | horizontal 24dp; top 16dp, bottom toolbar+8dp |
| `screens/PageView.kt:465-476` | badge gap 8dp; 16dp, divider, 16dp (header also holds 48dp IconButtons) |
| `screens/PageView.kt:551-553` | 24dp, divider, 8dp before references |
| `screens/JournalsView.kt:150,160` | horizontal 24dp; top 16dp, bottom toolbar+8dp |
| `screens/JournalsView.kt:276-278` | 24dp + divider with 16dp vertical, per day |
| `screens/JournalsView.kt:477` | date header top 8dp, bottom 16dp (with a 48dp IconButton) |
| `screens/JournalsView.kt:384,411` | scan banner 4dp / 8dp |
| `components/PageContent.kt:80,90,96,151` | loading 16dp; empty state 8dp and 8/4dp; **48dp tail "add block" box after every page** |
| `components/ReferencesPanel.kt` | 8dp spacers (153, 257); section header vertical 8 (373); group card vertical 4, inner 12 (448, 453); title bottom 8 (462); row 8/4/4 (467); unlinked card 12, bottom 6/8 (309-338); buttons vertical 8 (265, 412) |

Journal chrome per day is about 8+48+16 (header) + 48 (tail) + 24 + 33 (divider) = **177dp**, over three rows of blocks. Journals density needs these as tokens too.

## 3. Row heights

`row = max(handle 48, text lines*20 + 8, bullet 16) + 4`, at font scale 1.

| Case | Today (inferred) |
|---|---|
| 1 line | 52dp |
| 2 lines | 52dp |
| 3 lines | 72dp |
| H1-H6, one line | 52dp (H1 wide is 34+8=42, under the handle) |
| Thematic break, blockquote, ordered item | 52dp |
| 1-line code fence with language | about 64dp (assumes Material default 16sp line heights) |
| 1 line in selection mode | about 32dp: the handle becomes an 18dp checkbox |

Single-line candidates against the 1.5x target (row must be at most 34.6dp):

| Handle / row pad / text pad | Row | Gain |
|---|---|---|
| 48 / 2 / 4 (today) | 52 | 1.00 |
| 32 / 2 / 4 | 36 | 1.44, fails |
| 32 / 0 / 4 | 32 | 1.63 |
| 28 / 0 / 4 | 28 | 1.86 |
| hidden / 2 / 2 | 28 | 1.86 |

Unverified: whether Material3 minimum interactive size changes the 18dp `Checkbox` or the 32dp `IconButton` layout size. The custom handle `Box` is not a Material component, so only its `size()` applies. Large font scale erodes the gain (at 2.0x one line is 48dp).

## 4. Height-dependent math

| Code | Finding |
|---|---|
| `components/BlockList.kt:87-121` `computeDropTarget` | Proportional to real bounds, except a 12dp floor for the child zone (`:285`). On a 28dp row that leaves 8dp for above and 8dp for below. |
| `components/BlockList.kt:485`, `BlockGutter.kt:125` | **Suspected bug:** drag starts with `startOffset.y` local to the 48dp handle, then is compared with bounds relative to the list column, so blocks below the top would target wrongly. `BlockItem` and `BlockRenderer` pass it through unchanged. Write a failing test before trusting or fixing this. |
| `components/BlockList.kt:575` `blockBounds` | Entries are added, never pruned, so collapsed or deleted blocks can leave stale targets. The map is also copied once per row on relayout, which is quadratic when a density switch moves every row on a long page. |
| `components/BlockList.kt:593-594` ghost | x 16dp, y minus 24dp (half the 48dp handle). |
| `components/BlockList.kt:286` | 2000dp out-of-bounds margin, unaffected. |
| `hitTestNearestBlockRow`, lasso | Converts root coordinates and is height agnostic. The 6dp bullet hit area stays. |
| `BlockGutter.kt:85` | A drag auto-enters selection mode, so other rows swap the 48dp handle for an 18dp checkbox: rows can already shrink **mid-drag**. Confirm on screen. |
| Tests | `jvmTest/.../screenshots/MobileScreenshotTest.kt:92-120` asserts the 48dp handle; `BlockListDropZoneTest` and the drag test in `JournalsViewUITest` cover targeting. |

## 5. Layering

`CompositionLocal` tokens fit, following the `LocalTablePreferences` precedent.

1. **Persisted choice:** `DensityPreferences(Settings?)` shaped like `TablePreferences` (`components/TablePreferences.kt`), held by `StelekitViewModel`, provided in `GraphContentActiveShell.kt:412-426`. `Settings` is per device. Holds `format`, `relaxWhileEditing`, mode default.
2. **Pure resolver:** `resolveMetrics(format, sizeClass, inputKind, mode, activity): BlockMetrics`, unit-testable without Compose.
3. **Delivery:** `LocalBlockMetrics = compositionLocalOf` (not `static`: it changes at runtime and only readers should recompose). `BlockList` can override it for one row, next to `LocalRenderedBlockUuid`.
4. **Tokens:** handle size and visibility, row and text vertical padding, gutter widths, indent step, heading spacing, page padding, journal separators, tail height, minimum child drop zone. Guide offset, bullet top and ghost offset are derived.

Formats are data (an enum of token sets), so adding one after mockups is a local change. Continuous sliders would multiply the states to test; not recommended.

"Touch or pointer" has no existing signal. `WindowSizeClass` is width; `useLongPressForDrag()` is a platform proxy (true on Android and iOS, false on JVM and wasm), which misclassifies mobile web and touch laptops.

**Settings integration:** `components/settings/EditorSettings.kt` under a new "Page density" section, wired at `SettingsDialog.kt:231`. The "Wide Mode" row there is a no-op stub; do not copy it. A runtime control belongs in `components/TopBar.kt` (separate compact and desktop layouts) plus a command and shortcut; `PageView` and `JournalsView` need no format parameters.

A hidden-handle format also needs a reorder path. `MobileBlockToolbar` already has move up and move down buttons for the edited block.

## 6. Reading and editing modes

**State:** an `InteractionMode { READING, EDITING }` in one small holder beside `DensityPreferences`, not derived from `editingBlockUuid`. Editing focus stays in `BlockStateManager` (`state/BlockStateManager.kt:309`, `requestEditBlock` at `:973`). A second `requestEditBlock` exists at `StelekitViewModel.kt:1117`; check its users so it is not a second entry point. Persistence, per-page scope and what new or empty pages open in are product choices for mockups; a global in-memory mode with a persisted default is the cheapest.

**Gating:** expose capabilities (`canEditText`, `canReorder`, `canMutate`, `tapEdits`) from the resolver and consume them at the `BlockList`/`PageContent` boundary. Gating only `requestEditBlock` is not enough, because several writes never pass through it.

| Gesture or action | Reading (strict variant) |
|---|---|
| Tap text, query block, table, `PageContent` tail and empty state | no edit (an empty page needs an explicit affordance or opens in Editing) |
| Drag handle | hidden or inert |
| Delete, cut, paste, drop, image paste (`screens/PageView.kt` key handlers) | blocked |
| Inline table edit, image or sketch removal, suggestion "Link", unlinked-reference "Link" | blocked |
| Links, collapse, scroll, text selection, block selection and copy | allowed |

Ticking a task: a search of `BlockViewer` found no task checkbox, so ticking in Reading would be new work.

The "tap still edits" variant keeps today's gestures; Reading then only selects dense metrics.

**Leaving Editing:** call `requestEditBlock(null)` (this also flushes deferred table edits) and clear selection.

## 7. Edit-aware density and runtime switching

**Combining the button and auto-relax** (two independent settings):

| State | Metrics |
|---|---|
| Editing mode | relaxed, whole page; auto-relax does nothing |
| Reading, idle | chosen format |
| Reading, tap edits, auto-relax on | focused row relaxed |
| Reading, strict | chosen format; no text editing exists to trigger relax |

**What relaxes automatically:** the focused row only. Neighbours add more movement, and a whole-page relax on focus moves the text being tapped.

**What counts as editing:** text focus only. Do not change metrics while a pointer is down, so starting a drag or lasso relaxes nothing. Selection mode should keep the current row height (give the checkbox the handle's slot, which also fixes today's shrink). A large handle for dragging comes from Editing mode or the focused row, not from the press itself.

**Invariant axis:** font size, line height, gutter width, indent step and page padding must be identical between relaxed and dense. Widening the handle from 32dp to 48dp on focus would move the text 16dp right and rewrap it. Relax vertical tokens only (handle height, row padding), or reserve the wide gutter in both states, which costs horizontal density. This is a mockup decision.

**Anchoring:** growing a row's top padding moves its text down. Moving focus from a relaxed row A to a lower row B shrinks A and pulls B up from under the finger. Procedure:

1. Before the change, record the anchor's text top in root coordinates (the focused or tapped row; for the mode button, the editing row, else the first visible block).
2. After layout, scroll the list by the difference.

`PageView` puts all blocks in one `LazyColumn` item (`PageContent`) with no `LazyListState`, so lazy-list anchoring will not help; add the state. `JournalsView` already has `listState`, but each day is likewise one item. A post-layout correction may show one frame of movement, and no correction is possible past the scroll limits; prototype this before committing to auto-relax. Do not animate the transition. A format switch from the top bar uses the same anchor.

**View/edit parity (prerequisite):** `BlockEditor` always uses `bodyMedium`, while `HeadingBlock` uses `headingSpec`, and code, quote and thematic blocks have their own padding. Today the 48dp floor hides much of this for one-line headings; in dense rows an H1 would shrink from 42dp to 28dp on focus.

## 8. Suggested test seams

- Resolver table tests for format x mode x activity.
- A UI test counting visible rows of 100 one-line blocks per format (at least 1.5x).
- A UI test asserting the focused text's root y is unchanged across focus moves and mode toggles.
- Drag tests starting from a block far down the list.
- Goldens: all formats for one representative block page only; Comfortable goldens unchanged.
