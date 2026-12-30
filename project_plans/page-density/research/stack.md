# Stack research: page-density

Paths are relative to `kmp/src/commonMain/kotlin/dev/stapler/stelekit/` unless they start with `kmp/` or a repo-root file.
VERIFIED = read or run here. INFERRED = from framework knowledge, not run.

## Verdict

No new dependency. Use an immutable token data class, a CompositionLocal, and the existing `Settings` interface.

## Versions (VERIFIED, `MODULE.bazel`; Bazel only)

| Artifact | Version |
|---|---|
| Kotlin and Compose compiler plugin | 2.4.10 |
| JetBrains Compose ui / foundation | 1.10.3 |
| JetBrains material3 (desktop) | 1.9.0 |
| androidx compose ui (Android) | 1.10.6 |
| androidx material3 (Android) | 1.4.0 |

iOS and wasm klibs resolve Compose 1.10.3 / material3 1.9.0 (`third_party/kmp_klibs/`).

## Where the height comes from (VERIFIED by reading; not measured on screen)

- `ui/components/BlockGutter.kt`: handle `Box` is `.padding(end = 4.dp).size(48.dp)`; bullet has `padding(end = 12.dp, top = 10.dp)`, 6dp.
- `ui/components/BlockItem.kt:332`: row padding `top = 2.dp, bottom = 2.dp`, indent `level * 24`, `Alignment.Top`.
- `BlockViewer.kt:257`, `BlockEditor.kt:221`, `HeadingBlock.kt:88`: `padding(vertical = 4.dp)`.
- `ui/theme/Theme.kt`: `bodyMedium` is 14sp / 20sp. `HeadingScale.kt` holds heading metrics.

Arithmetic at font scale 1.0: today `max(48, 20+8) + 4 = 52dp`. The 1.5x target needs a row of at most 34.6dp.

| Row | Height | Gain |
|---|---|---|
| Handle not driving height, padding unchanged | 32dp | 1.6x |
| Same, inner 2dp + outer 1dp | 26dp | 2.0x |

The handle must be no taller than the row, or removed from it. Padding changes alone gain nothing.

The handle also costs width: 48+4 (handle) + 18+4 (caret slot) + 6+12 (bullet) = 92dp per row before indent. The indent guide (`BlockItem.kt:296`, `level * 24 + 30`) and bullet `top = 10.dp` are hardcoded to this geometry and need to become tokens.

## Tokens

```kotlin
@Immutable data class BlockDensity(
    val rowVerticalPadding: Dp, val textVerticalPadding: Dp,
    val handleSize: DpSize, val showHandle: Boolean, val indentStep: Dp,
    val bulletTopPadding: Dp, val pageHorizontalPadding: Dp,
    val bodyLineHeight: TextUnit,
)
val LocalBlockDensity = staticCompositionLocalOf { Comfortable }  // today's values
```

- `staticCompositionLocalOf` suits a rarely changed value: a change recomposes the whole provided subtree, and reads cost nothing to track. That matches live switching. This is INFERRED runtime behavior; `LocalWindowSizeClass` and `LocalStelekitColors` already use it.
- Provide it next to `LocalTablePreferences` in `ui/GraphContentActiveShell.kt:425`.
- A new `CompositionLocal` may trip the repo's `CompositionLocalAllowlist` lint; `TablePreferences.kt` suppresses it with a reason.
- Do not override `LocalDensity` to shrink layout. It scales text too, which the requirements reject.
- `BlockViewer` and `BlockEditor` (and `HeadingBlock`) must read the same tokens, or text jumps on focus.

## Minimum interactive size

Two separate mechanisms:

1. **Layout size (material3).** `Modifier.minimumInteractiveComponentSize()` and `LocalMinimumInteractiveComponentSize: ProvidableCompositionLocal<Dp>` exist in material3 1.9.0 (VERIFIED, `javap`). M3 `Checkbox`, `IconButton` etc. reserve 48dp of layout. Providing `Dp.Unspecified` or a smaller value turns that off (INFERRED).
   - The selection-mode `Checkbox` in `BlockGutter.kt` uses `Modifier.size(18.dp)` with a non-null `onCheckedChange`, so rows would likely grow back to 48dp in selection mode. Wrap block rows in a provider for dense formats. Test this.
   - The handle's 48dp is an explicit `size`, so the local does not affect it.
2. **Hit-test expansion (ui).** `ViewConfiguration.minimumTouchTargetSize` exists (VERIFIED, `javap`). Pointer-input nodes smaller than it get extended touch bounds without changing layout (INFERRED). Between adjacent short rows the extensions overlap and the nearest node wins, so the effective target is about the row pitch. It does not preserve a real 48dp target; do not claim it satisfies ux.md criterion 19.

The caret (18dp) and bullet (6dp) already depend on mechanism 2.

## Line height and LineHeightStyle

- `TextStyle.lineHeight` and `lineHeightStyle = LineHeightStyle(alignment, trim, mode)` are available; 1.10.3 has `Mode.Fixed`, `Minimum` and `Tight` (VERIFIED, `javap`).
- The 20sp line box already allows a 32dp row, so spacing tokens alone meet the target. Change line height only if mockups ask for it (about 18sp is a floor to mock, not a researched value).
- If line height goes below the font's natural height, `Mode.Fixed` clips or overlaps tall glyphs (emoji, CJK); check `Minimum` and `Trim` in mockups (INFERRED).
- `Trim` affects only the first line's top and last line's bottom, so on single-line blocks it changes row height directly. Set one `lineHeightStyle` for viewer and editor.
- Use `sp` for line height and `dp` for spacing, so user font scale still grows rows.

## Pointer vs touch detection

| Option | Exists | Limit |
|---|---|---|
| `useLongPressForDrag()` expect/actual (`ui/ModifierExtensions*.kt`) | Android, iOS true; JVM, wasm false | Compile-time. Calls a phone browser a pointer device and a touchscreen laptop a mouse device |
| `LocalWindowSizeClass.isMobile` (`ui/WindowSizeClass.kt`) | yes | Width, not input. A narrow desktop window counts as mobile |
| `PointerType.Mouse` / `Touch` per event (used at `BlockList.kt:381`) | yes | Known only after input; switching row height on it shifts content under the finger |
| `matchMedia("(pointer: coarse)")` via `platform/WebMediaQuery.kt` `webMediaQueryMatches` | helper exists, this query unused | wasm only |

Recommendation for the "tight on pointer, 48dp on touch" format: add a `expect fun hasCoarsePrimaryPointer(): Boolean` (Android/iOS true, JVM false, wasm media query). Do not reuse `useLongPressForDrag()`, which answers a gesture question. Do not use window width. Android with a mouse or ChromeOS would be treated as touch, which errs on the safe side.

## Settings persistence (VERIFIED)

- `platform/Settings.kt`: `getString/putString/getBoolean/putBoolean/containsKey`.
- `expect class PlatformSettings`: JVM `Properties` file, Android `EncryptedSharedPreferences`, iOS `NSUserDefaults`, wasm `localStorage` (in-memory under `EphemeralSettingsMode`). All per device, which answers the per-device vs per-graph question without new work.
- Pattern in `ui/components/TablePreferences.kt`: enum stored as lowercase name, unknown value falls back to default; an observable holder with `mutableStateOf` plus `update {}`, owned by `StelekitViewModel.kt:2190`, provided via CompositionLocal. Writes repaint open pages without restart.
- Copy it as `BlockDensityPreferences` with key `block_density`; default `comfortable`. Keep it separate from `table_density`.
- UI: a section in `ui/components/settings/EditorSettings.kt`. Existing rows are switches; several formats need a radio or segmented row (`SingleChoiceSegmentedButtonRow` is in material3, but long format names favor radio rows).
- A per-platform default, if chosen, should be resolved when `containsKey` is false, so it is not written until the user picks.

## Tests

Roborazzi 2 desktop screenshots run from `kmp/src/jvmTest/kotlin/BUILD.bazel` in verify mode, goldens in `kmp/src/jvmTest/snapshots/images`. The density success metric can be a Compose UI test asserting row node heights; it needs no new library. A JVM test sees only the desktop pointer value, so make the coarse-pointer flag a parameter of the token resolver to test the phone case.

Per the repo `CLAUDE.md`, phone-size renders (usable for mockup comparison and the phone metric) go in `kmp/src/androidUnitTest` with Robolectric `GraphicsMode.NATIVE` plus Roborazzi, as in `ui/sketch/v2/PhoneMenuEntryTest.kt`. These run headless. New classes must be listed in `AllAndroidUnitTests.kt`, and captures are committed as references. Compose UI behavior tests that need no pixels belong there too. Touch behavior still needs an emulator or device.

## Open

- Row heights above are arithmetic; measure in a UI test.
- Confirm hit-expansion behavior on an Android device.
- Drop zones: `BlockList.kt:285` has a fixed 12dp minimum child zone; check it against 26 to 32dp rows.
