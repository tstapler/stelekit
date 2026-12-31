# Research: Features (page-density)

Date: 2026-12-29. Labels: VERIFIED = file or page opened; SEARCH = search-result summary only; INFERRED = reasoned, not run. Nothing was measured on screen.
Code paths are relative to `kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/`.

## 1. Comparable apps

| App | Density control | Evidence |
|---|---|---|
| Gmail | Named presets (Default / Comfortable / Compact), global | SEARCH [GRCC KB](https://supportdesk.grcc.edu/TDClient/53/Portal/KB/Article/1065/Change-Display-Density-Settings-for-Your-Gmail-Inbox), [Google support](https://support.google.com/a/users/answer/11339703) |
| Notion | Per-page "Small text" (shrinks text) and "Full width" (shrinks margins); no row-spacing control described | VERIFIED [help page](https://www.notion.com/help/customize-and-style-your-content). Desktop/web only: SEARCH |
| Obsidian | "Readable line length" toggle and a per-device font size; row spacing is left to CSS | VERIFIED [settings help](https://obsidian.md/help/settings); CSS: SEARCH [forum](https://forum.obsidian.md/t/spacing-between-list-items/73513) |
| Logseq | Wide mode (`t w`) and `custom.css`; no compact preset found (absence in one search, not proof) | SEARCH [forum: width](https://discuss.logseq.com/t/using-all-of-page-width/9206), [forum: line spacing](https://discuss.logseq.com/t/changing-line-spacing-just-for-certain-tagged-blocks/17892) |
| Roam | User CSS in the `roam/css` page | SEARCH [spacing gist](https://gist.github.com/kjprince/639c2d7209de649560bc3b1a1cf8d1b2) |
| Material Design | 48dp is the default; denser components are opt-in | SEARCH [applying density](https://m2.material.io/design/layout/applying-density.html) (page body did not load) |

Takeaways (INFERRED):
- Named presets fit the request better than sliders.
- Row density, text size and content width are separate axes elsewhere. Keep them separate here.
- Among the note apps above, none was found to ship a row-density preset.

## 2. This codebase

- `TableDensity { COMPACT, COMFORTABLE }` with `TablePreferences` (`components/TablePreferences.kt`): persisted `Settings` key, Compose state, `CompositionLocal`, repaints open pages without restart. VERIFIED. This is the pattern to copy. Its UI is a switch (`components/settings/EditorSettings.kt:82`), which does not extend to 3+ formats.
- Whether page density also drives table density, or the two stay independent, needs a decision. Independent is the least surprising for existing users (INFERRED).
- `components/HeadingScale.kt` already varies heading metrics by `WindowSizeClass`. VERIFIED.
- `components/MobileBlockToolbar.kt:438-443` already has Move Up / Move Down buttons for the editing block: an existing non-drag reorder path for a hidden-handle format. VERIFIED. It moves one step at a time and needs edit mode; it does not replace long-distance drag.
- `useLongPressForDrag()` is true on Android and iOS, false on JVM and web. VERIFIED. It is a compile-time platform split, not an input-device check, so "pointer devices only" misclassifies touch laptops, mobile browsers and tablets with a mouse.
- The sketch code already has a pointer-type-dependent touch floor (`sketch/v2/tools/HandleLayout.kt:29`). VERIFIED (comment only).

## 3. Row-height arithmetic (INFERRED from code; confirm by UI test)

Row = 2 + max(gutter handle, content) + 2. Content for one line = 4 + 20 + 4 = 28dp at font scale 1.0 (assumes block text uses `bodyMedium`).

| Handle height | Row | Gain over 52dp |
|---|---|---|
| 48 (today) | 52 | 1.00x |
| 32 | 36 | 1.44x (misses 1.5x) |
| 30 | 34 | 1.53x |
| 28 or less, or hidden | 32 | 1.63x |
| hidden, content padding 1dp | 26 | 2.0x |

- A "keep 48dp on touch" format cannot meet the 1.5x target on phone (at most 52/48 = 1.08x). The requirement "densest format, desktop and phone" therefore needs a sub-31dp or hidden handle on phone.
- **Font scale**: at 2.0, content is about 48dp and both today's row and the 32dp-handle row are about 52dp, so the gain is nearly zero unless text padding also shrinks. Android non-linear font scaling may change the figure. The metric should state its font scale (1.0).

## 4. Edge cases

| Case | What the design must handle |
|---|---|
| Multi-line blocks | Handle floor stops mattering; only padding and line height count. Long paragraphs gain little from any format. If line height shrinks, keep continuation lines distinct from the next block. |
| Headings | `HeadingBlock.kt:88` adds 4dp vertical. Keep more space above headings than between bullets, or section structure disappears. Do not shrink heading fonts by default. |
| Bullet alignment | `BlockGutter.kt` hardcodes bullet `top = 10.dp`, tuned to 4dp padding and a 20sp line. It must be derived per format. It is likely already off for headings and large fonts (INFERRED). |
| Collapse caret | 18dp clickable, below any minimum already. Do not shrink it; tighter rows make neighbouring carets easier to mis-hit. Leaf rows reserve the same width, keep that. |
| Deep nesting | Indent is 24dp per level (`BlockItem.kt`), with guides at `level*24+30`. Guide offset, drop-divider indent and gutter width are coupled constants; a narrower indent or handle must move all of them. At level 8 on a 360dp phone, indent plus page padding takes 240dp of 360 (before the gutter). |
| Images | `ContentScale.Fit`; density must not resize them. Only surrounding gaps change. Excluded from the 1.5x metric. |
| Code fences / Mermaid | 12dp inner padding. Can tighten; keep monospace size. |
| Tables | Own density setting. The maximize button is `heightIn(min = 48.dp)` (`TableBlock.kt:90`). |
| Quote, rule, query, ordered list | Own paddings (4dp, 8dp, 2-10dp) and a 32dp number column; include or deliberately exclude each. |
| View vs edit | `BlockEditor.kt:221` and `BlockViewer.kt:257` both pad 4dp. One shared token, or text jumps on focus. |
| Drag and drop | `computeDropTarget` (`BlockList.kt:87`) gives the CHILD zone at least 12dp. A 32dp row leaves 10dp each for ABOVE and BELOW, a 26dp row 7dp. Hard with a finger. The drag ghost offset `-24.dp` (`BlockList.kt:594`) assumes a 48dp-class row. |
| Lasso | Starts on a 6dp bullet; nearest-row hit testing adapts to any height. |
| Selection mode | The 48dp handle is swapped for an 18dp Checkbox, so today rows likely already shrink and shift horizontally on entering selection (INFERRED). Each format should give both states the same gutter width and height. |
| Long-press | On Android the handle claims long-press for reorder. Hiding it frees or reassigns that gesture; define which. |
| Debug mode | `L$level` label widens the gutter. It may stay unoptimised, but must not raise row height or enter the metric test. |
| RTL | The Android manifest sets `supportsRtl="true"`; `padding(start=)` mirrors. Check the caret icon (already auto-mirrored), indent guides and drop dividers in one RTL screenshot. |
| Accessibility | WCAG 2.2 SC 2.5.8 (AA) asks for 24x24 CSS px or adequate spacing: SEARCH [W3C](https://www.w3.org/WAI/WCAG22/Understanding/target-size-minimum.html). A 28-32dp handle clears it but not Material's 48dp. SC 1.4.12 requires no loss of content when users widen spacing: SEARCH [W3C](https://www.w3.org/WAI/WCAG22/Understanding/text-spacing.html). Never use fixed row heights. |
| Compose minimums | Material components may reserve 48dp independently. `LocalMinimumInteractiveComponentSize` = 0.dp turns it off: SEARCH [Android reference](https://developer.android.com/reference/kotlin/androidx/compose/material3/package-summary). The custom handle `Box` is not affected. |
| Journals, references | Journals have their own headers and 24dp spacers; linked references should follow the same format, or the page looks mixed. |

The "criterion 19" 48dp rule is `project_plans/rich-editing-experience/design/ux.md:436`. VERIFIED.

## 5. Unstated needs (INFERRED; confirm with owner)

1. Horizontal space too: 24dp page padding, 48+4dp handle and 24dp indent cause wrapping on phones, which costs rows. Narrowing these is density.
2. On wide desktop windows the reverse problem appears: tighter rows with very long lines are harder to read. A max content width may matter as much as row spacing. "Easier to read long notes" is the goal; blocks per screen is a proxy.
3. Fast switching (command palette or shortcut), for comparing formats and for reading vs editing.
4. Per-device setting: phone and desktop want different formats.
5. Keep the reading position when switching live (anchor the top visible block).
6. A preview in Settings so the choice does not require closing the dialog.
7. Scannable hierarchy: once rows are tight, a little extra gap before top-level blocks may read better than uniform compression.
8. A discoverable reorder path in any handle-less format, including for screen readers (custom accessibility actions "Move up" / "Move down").
