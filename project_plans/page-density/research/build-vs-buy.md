# Build vs buy: layout density

Date: 2026-12-29. SaaS is not applicable. VERIFIED = source opened or command run; INFERRED = reasoned, not run.

**Recommendation:** build a small in-repo token set on a CompositionLocal. Adopt no library. Do not override `LocalDensity`.

## Repo facts (VERIFIED)

- Compose Multiplatform 1.10.3, material3 1.9.0, Kotlin 2.4.10, built with Bazel (`MODULE.bazel`).
- The repo already uses CompositionLocals for UI preferences, e.g. `LocalTablePreferences` with `TableDensity { COMPACT, COMFORTABLE }` (`kmp/src/commonMain/kotlin/dev/stapler/stelekit/ui/components/TablePreferences.kt:13`, `:78`).
- The 48dp row floor is a hand-written `.size(48.dp)` on the drag handle (`ui/components/BlockGutter.kt`), not a Material default.

## Option 1: Material3 built-in facility

- The material3 1.9.0 desktop jar has no class with "density" or "spacing" in its name (`unzip -l` on the jar). Its only related classes are the minimum-interactive-size ones. The [material3 API reference](https://developer.android.com/reference/kotlin/androidx/compose/material3/package-summary) showed no density or spacing API in the part read (first 100k of 142k characters).
- What exists is [`LocalMinimumInteractiveComponentSize`](https://developer.android.com/reference/kotlin/androidx/compose/material3/package-summary), where `0.dp` turns off enforcement for Material components.
- The [Material density guidance](https://m3.material.io/foundations/layout/grids-spacing/density) is a design spec (page text did not render on fetch). A [Flutter issue](https://github.com/flutter/flutter/issues/195973) summarises it as levels of 4dp per step.
- Google's own guidance for extra theme values is a [custom CompositionLocal wrapping `MaterialTheme`](https://developer.android.com/develop/ui/compose/designsystems/custom).

**Pros:** no dependency; standard switch for Material controls.
**Cons:** no spacing or density tokens; does not affect the custom drag-handle `Box`.
**Verdict:** not sufficient. Use it only if a Material control inside a block row holds the row open.

## Option 2: third-party library

| Library | State on 2026-12-29 (`gh api`) | Fit |
|---|---|---|
| [Kompound](https://github.com/KloosTech/Kompound) | 0 stars, created 2026-10-02, alpha `0.1.0-alpha03` | Has Compact/Comfortable/Spacious, but it is a whole component theme needing CMP 1.12.1+ and Kotlin 2.4.20+, both newer than ours |
| [appdimens-kmp](https://github.com/bodenberg/appdimens-kmp) | 1 star, release 3.2.0 (2026-08-30) | Scales dp/sp to screen size; a different problem from a user density choice |
| [Compose Unstyled](https://github.com/composablehorizons/compose-unstyled) | 1292 stars, release 2.11.0 (2026-12-11), MIT | Maintained design-system layer; no density setting found in one search (not an exhaustive check) |
| [Miuix](https://github.com/YuKongA/Miuix) | 18 stars, pushed 2026-12-25 | A full HyperOS-style UI kit; density support not checked |
| [Astryx Compose](https://github.com/astryx-compose/.github) | org lists 0 public repos; fetch returned 404 | Not usable |

**Pros:** prebuilt levels (Kompound).
**Cons:** none found is a maintained, spacing-only library. Adopting a component theme means restyling the app, plus Bazel dependency pinning on every target (JVM, Android, wasm, iOS). None can know this app's gutter, indent or drop-zone math.
**Verdict:** reject. This is one targeted search pass, not proof that no library exists.

## Option 3: in-repo CompositionLocal token set

Sketch: an `@Immutable data class BlockDensity(handleWidth, handleHeight, rowVerticalPadding, textVerticalPadding, indent, pageHorizontalPadding, ...)`, one instance per format, provided through `LocalBlockDensity` and chosen in Settings.

**Pros:**
- Follows the [official extension pattern](https://developer.android.com/develop/ui/compose/designsystems/custom) and the repo's own `TableDensity` precedent. No dependency.
- Shrinks spacing and leaves text size alone.
- Expresses per-input formats (tight on pointer, 48dp on touch) and a hidden handle, which a scale factor cannot.
- Comfortable can copy today's literals, so the default layout is unchanged.
- View and edit modes read the same tokens, so their metrics match.

**Cons:**
- Hardcoded `.dp` literals must be moved into tokens: `.dp` appears on 30 lines across `BlockItem`, `BlockViewer`, `BlockEditor`, `BlockGutter` and `BlockList` (`git grep -c`), plus page and journal margins. Not all are density-related.
- Each format adds screenshot goldens.
- We own the accessibility decisions.

Use `compositionLocalOf` if the value changes live and only readers should recompose; `staticCompositionLocalOf` recomposes the whole provided subtree on change.

**Verdict:** adopt.

## Option 4: override `LocalDensity` (global scale)

The [official guide](https://developer.android.com/develop/ui/compose/accessibility/scalable-content) says density scaling changes "All visual elements: Text, components (buttons, icons), images, and layout spacing". Its sample notes typical minimum and maximum of about 0.75x and 3.5x.

**Pros:** a few lines; applies live; no per-component edits.
**Cons:**
- Shrinks text, which works against the readability goal (already rejected in `requirements.md` as global zoom).
- The 1.5x blocks-per-viewport target needs a scale of about 0.67 or lower if rows scale uniformly (INFERRED: 1/1.5). That takes 48dp targets to about 32dp and is below the guide's 0.75x typical minimum.
- Cannot treat touch and pointer differently.
- Also rescales sidebar, dialogs and sketch canvas unless scoped, and popups need checking (INFERRED).

Scaling only `fontScale` is no better: the 48dp handle still sets the row height.

**Verdict:** reject for density. An app-wide zoom could be a separate accessibility feature.

## Planning constraint: hit area versus layout size

Compose [expands the touch target of a small clickable beyond its bounds](https://developer.android.com/develop/ui/compose/accessibility/api-defaults) without taking layout space. A shorter handle may therefore keep a larger touch area, but adjacent rows' areas would overlap. That this applies to the handle's raw `pointerInput` drag detector is INFERRED and needs a test on a device.
