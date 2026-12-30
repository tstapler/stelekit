# UX design: page density

Date: 2026-12-29. Planning only. Interactive companion: [mockups.html](mockups.html) (open in a browser, no network). Inputs: [requirements.md](../requirements.md), [research/ux.md](../research/ux.md), [research/architecture.md](../research/architecture.md), [research/pitfalls.md](../research/pitfalls.md).

Items marked OWNER are open choices. The wireframes show the recommended default for each.

## 0. Surfaces

| # | Surface | Type |
|---|---|---|
| 1 | Page block list in each format | interactive |
| 2 | Settings: Page density | interactive |
| 3 | Reading/Editing button, phone and desktop | interactive |
| 4 | Relax while editing | behaviour |
| 5 | Reorder without a handle | interactive |
| 6 | Journals view | interactive |
| 7 | Empty, error and edge states | interactive |
| 8 | Stored preferences | non-interactive |

## 1. Formats

| Format (label) | Handle w x h | Row pad | 1-line row | Gain | Notes |
|---|---|---|---|---|---|
| Comfortable (default) | 48 x 48 | 2 | 52dp | 1.00 | today |
| Compact | 32 x 32 | 0 | 32dp | 1.63 | 32dp touch floor proposed in research |
| Compact with mouse | mouse 24 x 24, touch 48 x 48 | 0 / 2 | 28 / 52dp | 1.86 / 1.00 | misses the 1.5x phone metric by design |
| Compact, no handle | none | 0 | 28dp | 1.86 | needs surface 5 |

Text stays 14sp/20sp with 4dp padding in all formats. The mockup keeps indent at 24dp; the plan proposes 20dp in Compact, to be tuned (G12).

Blocks fully visible in the mockup (Chromium, 360x800 phone frame; computed layout, not measured in the app):

| Content | Comfortable | Compact | Mouse (on phone) | No handle |
|---|---|---|---|---|
| 100 one-line blocks | 9 | 15 (1.67x) | 9 | 17 (1.89x) |
| Long note with headings and wrapping, top of page | 8 | 11 (1.38x) | 8 | 13 (1.63x) |

The 1.5x metric is defined on one-line blocks. On a mixed note, Compact gains less. Fixed chrome (title row, divider, toolbar, bottom bar) does not shrink in any format.

```
Comfortable            Compact               No handle
 =   v . Soil          = v. Soil             v. Soil
                       =    . Test pH          . Test pH
 =       . Test pH     = v. Last reading     v. Last reading
                       =      . Add lime         . Add lime
 =     v . Last        =      . Retest           . Retest
```

Flow: the user picks a format; the page goes to Reading if it was in Editing, so the pick is visible; rows change in place with no animation or restart; the first visible block keeps its screen position.

Errors: an unknown stored value shows Comfortable. A failed write keeps the choice for the session.

## 2. Settings: Page density

In `EditorSettings`, above the table density switch, which stays independent.

```
Page density
 +----------------------------------------+
 | preview: heading, nested rows, wrapped |   real row composable
 +----------------------------------------+
 (o) Comfortable        Today's spacing
 ( ) Compact            More blocks; smaller drag handles
 ( ) Compact with mouse Compact with a mouse; touch unchanged
 ( ) Compact, no handle Most blocks; reorder with arrows
                        Touch targets below 48dp.   <- only under formats that have them
 [x] Make the line I am editing roomier   <- relaxWhileEditing
 [x] Tap text to edit while reading       <- tapToEdit
```

Flow: selecting a radio updates the preview and the page at once. There is no Save button.

OWNER: how many formats ship. Recommendation: two or three, after comparing.

## 3. Reading/Editing button

```
Phone, top bar (recommended)              Phone, floating
[=][<][>]        [pencil][+][gear][:]     [=][<][>]           [+][gear][:]
----------------------------------        ...page...
page                                                         ( pencil )
                                          [undo][redo]
Desktop
[=] File Edit View Help [<][>]        [pencil  Editing mode][+][gear]
```

State is shown two ways: a filled button, and a 2dp accent line under the top bar. A `Done` button also appears in the block toolbar while editing.

| Step | System response |
|---|---|
| Press the button in Reading | Whole page uses 48dp handles and Comfortable row padding; the first visible block stays put as far as scroll limits allow; no keyboard opens |
| Tap a line in Editing | Caret appears, keyboard opens |
| Press Done or the button, or Escape/Back twice | Focus clears, pending text is kept, page returns to the chosen format. Escape/Back leave the mode only if it was entered in this session with the button visible |
| Tap text in Reading with tap-to-edit on (default) | Edits as today |
| Tap text in Reading with tap-to-edit off | Message "Turn on Editing mode to make changes"; links, collapse, scroll and selection still work |

- Seven 48dp top-bar buttons need 352dp of a 360dp phone. It fits with 8dp to spare; a narrower screen needs the button to replace Settings or move to overflow.
- The floating button covers text, and the bottom bar already has a centred voice button. It hides while the keyboard is up.
- Shortcut: `Ctrl+E` is inline Code (`ShortcutTable.kt:41`) and `Ctrl+Shift+E` is export (`PageView.kt`), so neither is free. Ship a command-palette entry and Ctrl/Cmd+Alt+E (plan gate G8), after a conflict check.
- Mode persists per device across pages and restarts while tap-to-edit is on. With it off, restart in Reading. OWNER.
- A page that is empty when opened (no blocks or one blank bullet, judged after its content loads; new page, empty today, quick capture) lets a tap type, and undo and tables work, even with tap-to-edit off. Spacing and the stored mode do not change; "Click to write..." is the cue. OWNER.
- Desktop: the button is 32dp high in the 40dp top bar (48dp with a touch pointer); the format quick switch is in the View menu.
- If an edit command (undo, new block, paste) runs in a non-editing Reading state, switch to Editing visibly, then run it. A tap on the empty area below the blocks is not a command: it shows the message and adds nothing.
- Ticking a task (OWNER, G10): in non-editing Reading only, a 16dp checkbox in a 24x24dp hit box replaces the `TODO`/`DOING`/`DONE` text; the row height does not change.

## 4. Relax while editing

Recommended: focused block only, on by default in compact formats. The row grows below its text. The mockup also offers neighbours and whole page.

```
before                  tap "Add lime"
 = . Last reading        = . Last reading
 =   . Add lime          =   . Add lime|     <- same screen y
 =   . Retest            =                   <- extra height goes below
                         =   . Retest
```

Rules:
1. The tapped line's text top does not move. A previously roomy row shrinks only if the scroll range can absorb the difference (above the line, or near the end of the page below it); otherwise it stays roomy until it can, or until editing ends.
2. Exception: if the keyboard or toolbar would cover the line, it scrolls up enough to stay visible.
3. Text never shifts sideways or rewraps.
4. No metric changes while a pointer is down, or during drag or lasso.
5. Restore is delayed about 300ms so moving between blocks does not flash.
6. When editing ends near the top or end of a page, rows may shift by the released height. Mode and format switches may also be limited by the scroll range.

Gutter width, OWNER:

| Choice | Effect |
|---|---|
| Narrow (recommended for auto-relax) | More text width. A relaxed Compact handle is 32 wide x 48 tall, not 48 x 48. No-handle shows no handle on a relaxed row |
| Keep today's 52dp (recommended for the explicit Editing mode) | Handle can be a full 48 x 48 in Editing, including no-handle. Entering the mode may rewrap text |

In the no-handle format, selection checkboxes replace the bullet, so text does not shift.

## 5. Reorder without a handle

Visible while a block is focused:

```
[...]                    [outdent][indent][[[]]]
[undo][redo]                  [up][down][+][Done]
```

Flow: tap a block, press up or down, the block and its children move past the sibling, focus stays on it.

- At the first or last sibling: nothing moves, and "No sibling to move past" is shown and announced.
- This is the existing toolbar; verify that it moves the subtree. It gives the non-drag path WCAG 2.5.7 asks for.
- Drag works only where a handle shows. This format shows none while Reading; in Editing mode it has one only with the "keep today's width" gutter (the plan's G16 default). Reorder by toolbar and screen-reader actions works in every state.
- Add screen-reader custom actions (move up, move down, indent, outdent) in every format.
- OWNER: should this format be offered on desktop, where drag is the usual path?

## 6. Journals

One mode and one format for all days. Day headers and separators (about 177dp of chrome per day, computed in architecture research) tighten in compact formats; the date header's button stays 48dp on touch.

```
Tuesday, December 29            [..]
 . entry
 . entry
 (48dp "add block" area)
-----------------------------------
Monday, December 28             [..]
```

Flow: relax and mode switches anchor on the block, including across day boundaries. Days loaded by scrolling inherit the mode. An empty today opens for editing (tap types) while every day keeps the picked spacing. The mockup does not draw journals.

## 7. Empty, error and edge states

| State | User sees | Exit |
|---|---|---|
| Page empty when opened (no blocks or one blank bullet, after load), or Editing, or tap-to-edit on | "Click to write..." as today | tap |
| Page emptied during the visit, non-editing Reading | "Empty page" and an Edit button | Edit |
| Disk conflict while leaving Editing | Edit stays visible; existing conflict dialog | resolve |
| Mode or format change during drag | The change applies on release, after the drop | release |
| Format change while editing | Text, caret and undo history kept | none needed |
| Selection active, switching to non-editing Reading | Selection clears | none needed |
| External reload removes the anchor block | Anchors on the nearest remaining block | none needed |
| Font scale 2.0 | Rows grow; formats converge; nothing clips | Settings |

## 8. Stored preferences (non-interactive)

Sample: `page_density_format=compact`, `page_density_relax_on_edit=true`, `page_density_tap_to_edit=true`.

- Stored per device, not in the graph; markdown on disk is unchanged.
- Missing or unknown values give Comfortable, relax on, tap-to-edit on, mode Reading (`page_density_mode`).
- A write failure is logged and the value holds for the session.

## 9. UX acceptance criteria

1. User changes format from any page in at most 3 actions (Settings, Editor, radio), with no Save and no restart.
2. With no stored preference, block rows are identical to today's.
3. On 100 one-line blocks, each compact format that applies to the platform shows at least 1.5x as many blocks as Comfortable.
4. User enters or leaves Editing mode in 1 action, on phone and desktop.
5. Mode is identifiable from a screenshot by two cues, neither colour alone.
6. Moving focus, and switching mode or format, move the anchored line's text by at most 1dp, except where rule 4.2 or 4.6 applies.
7. No focus change rewraps or shifts text. Mode and format switches may rewrap.
8. In non-editing Reading, no tap, key or drag on page content changes it without visibly switching to Editing first; a text tap shows a message. Exceptions: ticking a task (if adopted), pages empty when opened, and explicit capture commands.
9. In every format a block can be moved up and down without dragging, in at most 2 actions from Reading with tap-to-edit on.
10. The drag handle and toolbar buttons in Editing are at least 48dp high on touch (full 48 x 48 needs the wide gutter); no touch target is under 24 x 24 in any format (WCAG 2.5.8), checked on measured bounds including the caret.
11. Formats with targets under 48dp on touch say so in Settings and are never selected automatically.
12. The mode button is keyboard focusable, is announced as "Editing mode" with pressed state, and is at least 48dp on touch (32dp on desktop with a mouse).
13. Every format works at font scale 2.0 with no clipped or overlapping content.
14. Text and icon contrast is at least 4.5:1 in light, dark and stone themes, including on the focused-row tint.
15. Dragging the fifth or a later block drops it where the indicator shows, in every format with a handle.
16. No dead ends: every state in surface 7 offers the listed exit.

## 10. Decisions for the owner

1. Which formats ship, and the default per platform.
2. Relax scope: focused block (recommended), neighbours, whole page, or none.
3. Narrow gutter or today's width.
4. Tap-to-edit on (recommended) or off by default.
5. Phone button: top bar (recommended) or floating.
6. Whether the button appears when the format is Comfortable. Showing it changes today's top bar and the screenshot goldens.
7. Whether to hide the undo/redo toolbar row in Reading. It is 56dp that is always shown today (`MobileBlockToolbar.kt`), a little over one Comfortable row. Not in the mockup.
8. (Plan gate G13) Selection mode: the checkbox takes the handle's slot so rows stop resizing. This changes today's default. Not in the mockup.
9. (Plan gate G14) The editor uses the viewer's heading style so headings stop jumping on edit. This changes today's default. Not in the mockup.
10. (Plan gate G17) The target for a realistic long note. Planner's proposal: at least 1.3x Comfortable in fully visible text lines.

## 11. What the mockup does not show faithfully

- Browser fonts, so wrapping and counts differ from the app.
- Icons, keyboard (290dp assumed), status bar, sidebar and bottom bar are schematic. The desktop frame omits the app's status bar.
- Drag, selection, lasso, autocomplete, tables, code blocks, images, journals, Settings and Compose's expanded hit areas are not simulated.
- "Outline targets" draws layout boxes, not hit areas.
- The caret always sits at the end of the line; the app's tap-to-caret behaviour is different.
- Anchoring is applied synchronously in the DOM. Whether Compose can do it without a visible one-frame jump is unproven and needs a prototype.
