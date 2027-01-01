# ADR-001: Page density is a named token set on a CompositionLocal

**Status**: Proposed
**Date**: 2026-12-29

## Context
Row spacing is literals across the block, page, journal and reference composables. The owner wants several switchable formats.

## Decision
- An immutable `BlockMetrics` data class holds every spacing and target size. A pure `resolveMetrics(...)` picks one from format, pointer class, interaction mode and row activity.
- `LocalDensityContext = compositionLocalOf`, scoped to page content, carries format, pointer class, mode and the relax setting; composables resolve metrics from it, so `BlockList` can resolve `FOCUSED` for one row and tests can set the pointer class.
- No new dependency. Font size and line height are not tokens in this feature.

## Rejected
- Overriding `LocalDensity`: shrinks text, and cannot treat touch and pointer differently (research/build-vs-buy.md, option 4).
- A third-party density library: none found that is a spacing-only library compatible with the pinned versions (one search pass, research/build-vs-buy.md).
- Continuous sliders: multiply states and goldens.
- Setting `LocalMinimumInteractiveComponentSize` app-wide: shrinks targets in dialogs and settings.

## Consequences
Every block-row composable must read the tokens, or view and edit modes drift. We own the accessibility of each format.
