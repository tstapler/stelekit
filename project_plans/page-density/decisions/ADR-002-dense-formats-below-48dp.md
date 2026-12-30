# ADR-002: Dense formats may use layout targets under 48dp, as an explicit choice

**Status**: Proposed (needs owner gate G3)
**Date**: 2026-12-29

## Context
`project_plans/rich-editing-experience/design/ux.md:436` requires a 48dp drag-handle hit area. That floor makes a one-line row about 52dp (computed from code; Story 0.1.1 measures it). A 1.5x gain needs a row of at most about 34dp.

## Decision
- The default format (Comfortable) keeps 48dp. Criterion 19 is unchanged for anyone who does not choose otherwise.
- Other formats may shrink or hide the handle. The Settings row says that touch targets get smaller.
- Editing mode always uses Comfortable targets.
- Every format keeps a non-drag, single-pointer reorder path and screen-reader move actions.
- Compose's hit-area expansion for small targets is not counted as meeting 48dp: neighbouring rows overlap.

## Rejected
- Keep 48dp on touch in every format: the phone gain is at most 52/48, so the success metric cannot be met on phone.
- Drop 48dp globally: changes the default.

## Consequences
The existing 48dp assertion (`MobileScreenshotTest.kt:119`) stays for Comfortable; other formats get their own expectations. Mis-tap behaviour can only be checked on a device.
