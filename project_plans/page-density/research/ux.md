# UX research: page density

Date: 2026-12-29. Planning only. Labels: VERIFIED (source or code opened), SEARCH (search-result summary, page not opened), INFERRED, PROPOSAL (design suggestion, needs mockups or owner choice).

Code paths below are relative to `kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/`.

## 0. Current behaviour that constrains the design (VERIFIED, read, not run)

- Handle: 48dp box, `components/BlockGutter.kt`. Its "ux.md criterion 19" comment points to [rich-editing-experience/design/ux.md:436](../../rich-editing-experience/design/ux.md): the drag handle's hit area is at least 48dp. `docs/ux/block-reorder-permutations.md` section 7 says no canonical `docs/ux.md` exists.
- Body text in rows is `bodyMedium`, 14sp with 20sp line height (`theme/Theme.kt:156`): ratio 1.43.
- Long-press starts drag on Android and iOS; immediate drag on desktop and web (`useLongPressForDrag` actuals).
- Non-drag reorder exists only while editing: toolbar Move Up / Move Down (`components/MobileBlockToolbar.kt`, `structuralActions`) and Alt+Up/Down, Tab/Shift+Tab (`components/BlockEditor.kt`).
- The bullet (6dp) is the lasso-drag origin, next to an 18dp collapse caret.
- Reduced-motion signals already exist: `platformReducedMotion()` (sketch v2) and `TableVisualPrefs.reducedMotion`.

## 1. Jobs to be done (PROPOSAL)

| When... | I want to... | So that... |
|---|---|---|
| reviewing a long note | see more blocks at once | I keep the structure in view and scroll less |
| reading on a phone | scroll and follow links without opening the keyboard | I do not edit by accident |
| editing or restructuring | have bigger targets | I put the cursor and drop blocks where I mean to |
| switching between the two | change with one action and keep my place | I do not lose my line |
| using large text or assistive tech | keep spacing and targets usable | density never locks me out |

## 2. Settings patterns

- Named presets, not sliders (PROPOSAL). Sliders multiply untested combinations and goldens. Material expresses density as discrete steps ([Material density](https://m2.material.io/design/layout/applying-density.html), SEARCH: the page body did not load).
- 2 or 3 user-facing presets; the mockups can compare more candidates than ship. Describe each by effect ("More blocks per screen; smaller drag targets").
- Live preview: a few sample rows (nested, heading, wrapped line, task) above the radio group, using the real row composable. Apply immediately, no Save button.
- Put it beside the existing table Comfortable/Compact switch, and say whether that switch follows page density. Recommendation: independent.
- Store per device. A phone and a desktop want different values.
- Density changes spacing, not font size. Text size stays with the OS or a separate control. Larger text reads better ([Rello et al., CHI 2016](https://researchr.org/publication/RelloPM16), SEARCH), so shrinking it works against the goal.

## 3. Reading comfort evidence

- Line height: WCAG 1.4.8 (AAA) asks for at least 1.5 within paragraphs, paragraph spacing 1.5 times the line spacing, and lines of at most 80 characters (40 CJK). A user-accessible way to get these is sufficient ([Understanding 1.4.8](https://www.w3.org/WAI/WCAG22/Understanding/visual-presentation.html), VERIFIED). Today's 1.43 is already slightly under 1.5, so compact presets should not reduce line height (PROPOSAL).
- Line spacing has a weaker effect than size; both extremes (0.8, 1.8) did worse on comprehension ([Rello et al. slides](https://www.slideshare.net/slideshow/make-it-big-the-effect-of-font-size-and-line-spacing-on-online-readability-62004998/62004998), SEARCH).
- Line length: 50-75 characters ([Baymard](https://baymard.com/blog/line-length-readability), VERIFIED as their recommendation). On screen, longer lines can be read as fast or faster while readers prefer shorter ([Dyson 2004](https://gwern.net/doc/design/typography/2004-dyson.pdf), SEARCH). So a max content width helps long desktop notes; do not shrink side margins into very long lines.
- Paragraph spacing: no good empirical source found. In an outliner, the gap between blocks does that job: keep it visibly larger than the leading inside a wrapped block, or blocks merge visually (INFERRED).

## 4. Accessibility

- [2.5.8 Target Size Minimum (AA)](https://www.w3.org/WAI/WCAG22/Understanding/target-size-minimum.html) (VERIFIED): 24x24 CSS px, or a 24px-diameter circle on the target that intersects no other target or undersized target's circle. Equivalent-control, inline, user-agent and essential exceptions also apply. Treating CSS px as dp on native is an approximation.
- [2.5.5 Enhanced (AAA)](https://www.w3.org/WAI/WCAG22/Understanding/target-size-enhanced): 44x44 (SEARCH). Android guidance is 48dp with 8dp separation ([Google](https://support.google.com/accessibility/android/answer/7101858), SEARCH). Apple's 44pt is commonly cited; the HIG page did not load.
- Proposed floors: touch reading rows at least 32dp high with full-row tap; pointer controls at least 24dp; touch editing controls 48dp. Below 48dp on touch contradicts criterion 19, so it must be an explicit choice with that stated in the UI.
- Caret and bullet appear to fail the 2.5.8 spacing test today (18dp caret, 6dp bullet adjacent). INFERRED from modifiers; Compose may expand hit areas. Measure; a new preset is a chance to fix it.
- Compose may enforce minimum interactive sizes on Material components; test measured bounds, not declared sizes (from requirements, not verified).
- [1.4.12 Text Spacing](https://www.w3.org/WAI/WCAG22/Understanding/text-spacing.html) (VERIFIED): no loss of content or function when the user sets line height 1.5x, paragraph spacing 2x, letter 0.12x, word 0.16x. It applies to markup-based content, so formally at most the web build (and canvas-rendered Compose is doubtful). Good practice anyway: minimum heights, never fixed; test font scale 2.0 in every preset.
- [2.5.7 Dragging Movements (AA)](https://www.w3.org/WAI/WCAG22/Understanding/dragging-movements.html) (VERIFIED): every drag needs a single-pointer alternative without dragging. Keyboard alone is not enough, and a swipe cannot be the only alternative.

## 5. Touch reorder without a visible handle

| Option | Discoverable | Notes |
|---|---|---|
| Move Up/Down and indent/outdent in the editing toolbar | Good | Already exists. Satisfies 2.5.7. Check that it moves the subtree (unverified) |
| Long-press row, then drag | Poor | Collides with text selection and link long-press |
| Long-press menu: Move up, Move down, Move to..., Select | Medium | Single-pointer path; needs a first-use hint |
| Handle appears in Editing mode or on the focused block | Good | Fits the mode button; recommended |
| Explicit "Reorder" mode with large handles | Good | One more mode |
| Swipe to indent/move | Poor | Not sufficient alone |
| Screen reader custom actions (Move up/down/indent/outdent) | AT only | Add in all presets; no `customActions` seen in the block files searched |

Long-press or swipe alternatives used by other outliners were only partly checked: Obsidian plugins offer long-press drag and a Move up/down menu ([SixDots](https://community.obsidian.md/plugins/six-dots), [Dragger](https://community.obsidian.md/plugins/dragger), SEARCH).

## 6. Edit-aware density

### Runtime toggle
- One action on the page toggles between the reading preset and the editing preset; the preset choice itself stays in Settings and an overflow menu. Add a command-palette entry and shortcut.
- Pinch to change density: not proposed (hidden, conflicts with zoom).

### What relaxes

| Scope | Movement | Verdict (PROPOSAL) |
|---|---|---|
| Hit areas only, no layout change (overlay handle/toolbar) | None | Mock first; overlaps neighbours |
| Focused block only | Small | Best automatic default |
| Focused block plus neighbours | Moderate | Little gain over focused only |
| Whole page | Large, everything moves | Only on an explicit mode switch or selection mode |

### What counts as editing
- Text focus: relax the focused block.
- Selection mode: relax the list once, on entry.
- Drag: metrics must be settled before pickup. Never reflow during a drag; `BlockList.kt` drop-zone math depends on row positions. If the handle is hidden while reading, drag starts from Editing mode or a menu, not from a press that resizes the row under the finger.
- Hover, scrolling, following a link, ticking a task: not editing.

### Avoiding jumps
1. Anchor the tapped or caret line: record its screen Y, apply new metrics, scroll by the difference in the same frame.
2. Resolve the tap to a cursor offset on the tight layout first, then relax.
3. Keep font size, line height and horizontal positions identical so text never rewraps. Change vertical padding and gutter overlays only. If the gutter width changes, rewrapping is likely.
4. Moving focus between blocks: collapse the old and expand the new in one pass, anchored on the new one.
5. Debounce restore (about 300ms, tune) so Enter, block-to-block navigation, dialogs, autocomplete and keyboard hide/show do not pump the layout.
6. Restore with the same anchoring. At the top or end of a list the scroll cannot fully compensate; accept it at the edges and test it.
7. Keyboard opening resizes the viewport at the same moment; test both together.

[3.2.1 On Focus](https://www.w3.org/WAI/WCAG22/Understanding/on-focus.html) (VERIFIED) forbids a change of context on focus; substantial page rearrangement is one. A small local expansion is unlikely to count; whole-page reflow on focus is riskier (INFERRED).

### Motion
- Default to an instant change. If animated, keep it short (100-150ms), and apply the scroll compensation per frame or not at all.
- With reduced motion: instant, anchoring still applied. Reuse `platformReducedMotion()`. [2.3.3 (AAA)](https://www.w3.org/WAI/WCAG22/Understanding/animation-from-interactions.html) says interaction-triggered motion can be disabled (VERIFIED). Compose animations honour Android's animator scale ([DEV article](https://dev.to/eevajonnapanula/android-animations-and-reduced-motion-2em2), SEARCH); check iOS, desktop and web separately.

## 7. Reading and Editing modes

### How others do it

| App | Separation | Source |
|---|---|---|
| Obsidian | Reading and editing views; switcher top right, status bar, More menu, Ctrl/Cmd+E; new tabs open in editing by default, configurable | [help](https://obsidian.md/help/edit-and-read) (VERIFIED) |
| Google Docs Android | Opens in viewing mode; pencil button bottom right; chosen to avoid accidental edits | [community thread](https://support.google.com/docs/thread/277069592/google-docs-on-android-defaults-to-viewing-mode-for-every-file?hl=en) (SEARCH, not authoritative) |
| Logseq | Block-level editing on click; `t d` toggles document mode, which hides bullets and is not a read-only lock. Users have requested a Read/Edit toggle | [t d](https://discuss.logseq.com/t/toggle-edit-view-mode/6624), [request](https://discuss.logseq.com/t/add-a-read-edit-mode-toggle-usability/35147) (SEARCH) |

Notion page lock, Apple Notes and Bear were not checked.

### Model choice (owner decision)

- A. Mode changes density only; tap still edits (today's behaviour). No mode errors of consequence, no accidental-edit protection. Reading-mode tap expands that block.
- B. Reading is non-editing: scroll, links, collapse, text selection, task ticking; editing needs the button. Protects touch reading; adds a step to every quick fix.
- C. Per platform: B on touch, A on desktop.

Recommendation (PROPOSAL): A as default, B as an opt-in "Tap to edit: off". It preserves the "default unchanged" success metric. In B, offer double-tap to edit at that position as a shortcut, never the only path.

Compatibility with auto-relax: Editing mode = whole page at editing preset (one explicit, anchored reflow). Reading mode with auto-relax on = only the focused block relaxes.

### Placement
- Phone: top app bar icon beside the overflow, or a bottom-right FAB like Google Docs. The FAB is thumb-reachable but covers dense text and competes with the editing toolbar; hide it while the keyboard is up and give "Done" in the toolbar. Mock both.
- Desktop/web: page header or top bar, top right as in Obsidian, plus a shortcut. Check Ctrl/Cmd+E against existing bindings.
- At least 48dp on touch in every preset.

### Mode confusion
[NN/g](https://www.nngroup.com/articles/modes/) (VERIFIED) defines mode slips as acting without knowing the active mode and recommends at least two indicators.
- Indicators: labelled or filled button state, plus visible handles/bullet affordances in Editing. Not colour alone.
- A tap in non-editing Reading must give feedback ("Tap the pencil to edit"), not nothing.
- Keyboard up always means Editing; Escape or Back leaves the text field first, the mode second.
- Persist one global mode per device rather than per page. Restarting in the last mode is least surprising; reset-to-Reading is the safer option under model B.
- New and empty pages, today's journal and quick capture open in Editing.
- Ticking a task and collapse work in Reading; they are deliberate, small and undoable (confirm undo).

### Accessibility
- One toggle with a constant name ("Editing mode") and pressed/checked state (Compose `toggleable` + state description). The [ARIA APG](https://www.w3.org/WAI/ARIA/apg/patterns/button/) (VERIFIED) says a toggle's label must not change with state; the alternative is a changing action label without pressed state.
- Announce the change politely. Keep focus and scroll position on switch.
- Keyboard: focusable, visible focus, shortcut listed in the tooltip.
- Screen reader users must be able to reach any block and edit it without the double-tap shortcut: per-block "Edit" action.

## 8. Edge and error states

| Case | Expected behaviour |
|---|---|
| Switch mode or preset while editing | Commit text, keep cursor, selection and undo history |
| Switch during drag or lasso | Block the switch until release |
| Switch with selection active | Keep selection; if Reading is non-editing, exit selection first |
| Save failure or disk conflict while leaving Editing | Do not drop the edit; keep it visible with the error |
| External reload while anchored block disappears | Anchor on nearest surviving block; no jump to top |
| Empty page in Reading | "Empty page" with an Edit button |
| Font scale 2.0 | Rows grow; presets converge; say so rather than clip |
| Wrapped, heading, image, table, code blocks | Preset changes padding only; no overlap |
| Deep indent on phone | Indent step may shrink in compact; levels stay distinct |
| RTL | Gutter and button mirror |
| Unknown or corrupt stored preset | Fall back to current layout |
| Settings write fails | Keep the in-session value |
| External keyboard or mouse on tablet | Touch floors follow the preset choice, not the OS name (pointer detection unverified) |
| Journals view | One mode and preset for all days; anchor across day boundaries |
| Very long pages | Preset switch keeps the first visible block; only visible rows recompose |

## 9. Test ideas for mockups and validation

- 100-block viewport count per preset (requirement: 1.5x).
- Anchor test: tapped line's Y unchanged (within 1px) after relax, restore and mode switch.
- Target bounds and 2.5.8 spacing per preset.
- Owner device pass: mis-taps, FAB versus top bar, TalkBack.

## Open questions for the owner

1. Model A, B or C for tap-to-edit?
2. Is below-48dp acceptable in an opt-in touch preset?
3. Auto-relax on or off by default in compact presets?
4. Button: top bar or FAB on phone?
