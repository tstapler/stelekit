# ADR-003: Interaction mode is separate from focus; relaxing is focused-row and anchored

**Status**: Proposed (needs owner gates G2, G4, G5; anchoring depends on Story 0.3.1)
**Date**: 2026-12-29

## Decision
- `InteractionMode { READING, EDITING }` is its own state, not derived from `editingBlockUuid`.
- EDITING: the whole page uses Comfortable metrics. READING: the chosen format; with auto-relax on, the focused row grows below its text top. Picking a format sets the mode to READING.
- A page that is empty when opened is "opened for editing": a session-only, per-page flag that permits typing under read-only Reading. It changes no metrics and never writes the stored mode.
- Whether a tap edits in READING is a setting (`tapToEdit`, default true). When false, user intents are gated by `PageIntentGate`, a decorator over the UI's edit port; capture, flashcard and sync writes use the ungated manager. The entry-point list is in plan Story 3.2.1.
- A density change keeps an anchor block's text at the same screen position, as far as scroll limits allow. A focus move never moves the tapped line: a previously relaxed row above it shrinks only if scroll can absorb the loss, else it stays relaxed until it can or editing ends. No animation. No change while a pointer is down.
- Horizontal and top metrics never differ between a relaxed and a dense row of one format, so auto-relax cannot rewrap or shift text.

## Rejected
- Relax the whole page on text focus: moves the tapped line by (rows above x height change).
- Derive the mode from focus: tapping the button blurs the editor first and would toggle the wrong way.
- Read-only Reading as the only behaviour: changes today's default.
- Gating inside `BlockStateManager`: its write methods serve both user edits and capture, flashcard and archive writes, and some writers bypass it.
- Forcing empty and today's journal pages into EDITING: drops density on the journals view and persists a mode from page content.
- Compensating a shrink with a spacer above the page: shifts the title and needs its own removal rule.

## Consequences
`PageView` needs a `LazyListState` and block-based anchoring of our own, because the whole page is one lazy item. Near the top of a page several rows can stay relaxed during one editing session, and ending it moves rows below them up. Explicit mode and format switches can still move the anchor at list ends. If spike 0.3.1 cannot compensate without a visible jump, relaxed rows are held until editing ends.
