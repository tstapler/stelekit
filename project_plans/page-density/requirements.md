# Requirements: page-density

**Date**: 2026-12-29
**Type**: feature addition
**Complexity**: 2 (focused feature)

## Problem Statement
Long notes in SteleKit are hard to read because pages show a lot of white space, so few blocks fit on screen. The owner wants denser pages, configurable in Settings.

## Baseline
One fixed layout. Read from code, not yet measured on screen:
- Every block row holds a 48dp drag-handle box (`ui/components/BlockGutter.kt`), plus 2dp top and bottom row padding (`ui/components/BlockItem.kt`). This implies a ~52dp minimum row, while body text has a 20sp line height (`ui/theme/Theme.kt`).
- `BlockViewer`/`BlockEditor` add 4dp vertical padding; `PageView`/`JournalsView` add 24dp horizontal padding; indent is 24dp per level.
- Tables already have a Comfortable/Compact switch (`TablePreferences.kt`, `settings/EditorSettings.kt`).

## Users / Consumers
SteleKit users reading and editing long pages and journals, on desktop, web, Android and iOS.

## Success Metrics
- In the densest format, a page of 100 single-line blocks shows at least 1.5x as many blocks per viewport as today, on desktop and phone (measured by a UI test).
- With the default setting, layout is unchanged from today.
- Editing, reorder, collapse, selection and lasso work in every format; reorder is by drag where a drag handle shows (the no-handle format shows none while Reading).

## Size
Large (10-13M CU with verification; estimate in `implementation/plan.md`), informational.

**Wall-clock blockers**: owner picks formats and default after comparing mockups; on-device check of touch behavior (owner).

## Constraints
No deadline. Today's 48dp touch target is a stated UX criterion (`project_plans/rich-editing-experience/design/ux.md` criterion 19); denser touch formats trade against it and must be an explicit user choice.

## Non-functional Requirements
- **Performance SLO**: no measurable regression in scroll frame time; switching format applies live, without restart.
- **Scalability**: long pages (thousands of blocks).
- **Security classification**: public (open-source app).
- **Data residency**: no special requirements.

## Scope
### In Scope
Owner's answer on phone rows: "some combination of each so that we can have mockups and potentially allow moving between different formats". So:
- Several selectable formats in Settings, switchable at any time. Candidates: current (Comfortable); tight rows everywhere with a smaller handle hit area; tight on pointer devices only with 48dp kept on touch; tight on phone with the handle hidden and reorder by another path.
- Mockups comparing the formats, before implementation.
- Block rows, bullets/indent, headings, page margins, journals view.

### Edit-aware density (added by owner)
"The biggest time that precision matters is when you're editing. So, it can be helpful to have it changeable at runtime and automatically decrease density when the user is trying to edit things."
- Density can be changed at runtime from the page itself, not only from the Settings dialog.
- An option automatically relaxes density (larger targets) while editing, and restores it afterwards.
- To resolve with mockups: what relaxes (focused block, its neighbours, or the whole page); what counts as editing (text focus, drag, selection mode); how the edited line stays put on screen so the text does not jump under the pointer or finger.
- Editing includes drag reorder, so relaxed metrics can restore today's 48dp handle while reading rows stay tight.

### Explicit reading and editing modes (added by owner)
"We may need a button for something similar to allow you to enter edit mode distinctly from reading mode."
- A visible button switches a page between Reading (dense) and Editing (roomier); state is always clear from the page.
- To resolve with mockups: whether tapping text in Reading mode still edits (today's behaviour) or only scrolls and follows links; button placement on phone and desktop; keyboard shortcut; whether the mode persists across pages and restarts; what new and empty pages open in; whether quick actions such as ticking a task work in Reading.
- Treat the button and the automatic relax-on-edit as compatible: the owner has not chosen one over the other.

### Out of Scope
Font family changes, themes/colors, sketch/whiteboard canvas, table density (already exists), changes to the markdown on disk.

## Rabbit Holes
- Drag, lasso and drop-zone math may assume current row heights (`BlockList.kt`).
- Compose may enforce minimum interactive sizes independently of our modifiers.
- Screenshot goldens multiply with each format.
- View and edit modes must keep identical metrics or text jumps on focus.
- Mobile reorder without a handle needs a discoverable, accessible alternative.

## Alternatives Considered
Single compact toggle (rejected: owner wants to compare several formats); global UI/font zoom (shrinks text, hurting readability); continuous spacing sliders (to be weighed in research).

## Feasibility Risks
The 48dp floor limits any density gain unless the handle layout changes.

## Open Questions
- Which formats ship, and which is the default per platform?
- Should text size/line height vary by format, or only spacing?
- Should the choice be per device or shared with the graph? Per device is the likely answer.
