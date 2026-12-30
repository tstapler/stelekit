# Page density: owner phone check (2.2.4, gate G18)

APK: `~/.cache/stelekit-page-density/stelekit-page-density-77b34c4fd.apk` (debug build). Web: `scripts/serve-web.sh`.
Pick a format in Settings > Editor > Page density, or the top bar overflow menu. Use real long notes.

| # | Check | Format | Result |
|---|---|---|---|
| 1 | Taps that landed on the wrong line | Compact, Compact no handle | |
| 2 | Accidental drags while scrolling | Compact | |
| 3 | Long-press the handle and drag to the intended spot | Compact | |
| 4 | Move a block up and down with the toolbar arrows | Compact no handle | |
| 5 | Tap the very start of a line (the bullet's hit box covers the first 4dp of text) | Compact | |
| 6 | TalkBack: Move up, Move down, Indent, Outdent actions | Compact no handle | |
| 7 | Image, diagram and query cards touching each other: acceptable? | Compact | |
| 8 | Long notes are noticeably easier to read | both | |

Passed (date, yes/no):

## Web check (4.2.1), 2026-12-30, headless Chromium

390px with touch: `pointer: coarse`; 1280px with mouse: `pointer: fine`. All four formats picked from the
menu; no clipped text seen. Compact with mouse matched Comfortable under touch. Not checked: typing, drag.

## Not measured

Desktop frame times (JFR, plan 4.1.2) and any pre-feature timing baseline.
