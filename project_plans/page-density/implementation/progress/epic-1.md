- 1.1.1a, 1.1.1b (tokens, resolver, pointer class; one commit): done, 78b89d8f2
- 1.2.1a, 1.2.1b, 1.2.3a (rows, gutter, text, heading tokens): done, 33c779e09. Includes the hidden-handle gutter (checkbox in the bullet slot) from 2.2.2a, needed to measure G17
- 1.2.2a, 1.2.2b (other block types): done, 9e1565ca3 and a0b2a61e2. Dense image, Mermaid and query blocks have no layout test or render yet
- 1.2.4a (drop-zone floor, ghost offset, pruned bounds, overlay drop indicator): done, a0b2a61e2
- 1.3.1a, 1.3.1b (page, journals, references chrome): done, b18aa4b03
- 1.4.1a (editor uses the viewer's style and inset): done, cac3bc01f
- Owner-review renders for G13 and G14: `scripts/ui-review.sh dev.stapler.stelekit.review.DensityGatesReviewRenderTest`; owner answer pending

## Token values the plan table did not set
Heading top/bottom 8/2 (dense). Code and Mermaid cards shrink vertically only (12 to 2). Chrome: see `ResolveMetrics.kt`.

## G17 (long-note fixture, fully visible text lines, Robolectric fonts, font scale 1.0)
| Format | Phone 360x780 | Desktop 1280x800 |
|---|---|---|
| Comfortable | 21 lines, 8 blocks | 15 lines, 12 blocks |
| Compact | 28 (1.33x), 12 blocks | 24 (1.6x), 19 blocks |
| Compact with mouse | as Comfortable on touch | 26 (1.73x), 21 blocks |
| Compact, no handle | 28 (1.33x), 14 blocks | 26 (1.73x), 21 blocks |

Target 1.3x is met; on phone by one line (27.3 needed). Font size unchanged.

## Verification
- android_unit_tests: 2481 pass, baseline captures unchanged
- jvm_tests: 16 of 17 targets pass; `ProcessKillOrphanLockTest` fails (`OwnerUnknown(DifferentHost)`) here and on origin/main bdc11a932
- business_tests, detekt, web_app: pass

## Found, not fixed
The blockquote accent bar has zero height inside a scrolling parent (`BlockquoteBlock` uses `fillMaxHeight` with no intrinsic height); `density-baseline-page.png` shows no bar.
