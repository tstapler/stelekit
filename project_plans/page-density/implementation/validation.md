# Validation Plan: page-density

**Date**: 2026-12-29
**Status**: design only; no test has been written or run.

## Happy Path Scenario
Given a page of 100 single-line blocks in today's layout (48dp handle box, about 52dp per row), when the user picks a compact format in Settings, then the open page repaints without restart, shows at least 1.5x as many blocks, and tapping a line still edits it without the text moving.

## Placement rules (repo `CLAUDE.md`)

| Alias | Directory | Used for | Registration |
|---|---|---|---|
| `CT/` | `kmp/src/commonTest/kotlin/dev/stapler/stelekit/` | Pure logic; property tests use `kotest-property` in `kotlin.test` functions | `commonTest/kotlin/BUILD.bazel` entry, then `scripts/kmp-module-tests-sync.py` |
| `AUT/` | `kmp/src/androidUnitTest/kotlin/dev/stapler/stelekit/` | Compose behaviour and phone or desktop-size renders (Robolectric) | List in `AUT/AllAndroidUnitTests.kt` |
| `JT/` | `kmp/src/jvmTest/kotlin/dev/stapler/stelekit/` | Only extending existing desktop goldens and drop-zone tests | A new `androidx.compose.ui.test` import needs `// jvmTest-reason:` |

No new `Thread.sleep` or real-clock `delay`: the 300ms restore and 500ms save debounce use the test clock.

## Requirement to Test Mapping

Requirement IDs are assigned here from `requirements.md`. "Unit" is a pure function or a single component; "Integration" crosses `Settings`, the repository, disk, or a whole screen.

| Requirement | Test File | Test Name | Type | Scenario |
|---|---|---|---|---|
| R1: at least 1.5x blocks, densest format, phone and desktop | `CT/ui/density/ResolveMetricsTest.kt` | `resolveMetrics_should_ReturnDenseRowTokens_When_CompactOrHiddenInReading` | Unit | Happy |
| R1 | `CT/ui/density/ResolveMetricsTest.kt` | `resolveMetrics_should_KeepComfortableRow_When_TightOnPointerOnCoarse` | Unit | Negative: no gain claimed on touch |
| R1 | `AUT/ui/screens/PageDensityCountTest.kt` | `pageView_should_ShowAtLeast1_5xBlocks_When_DensestFormatOnPhone` | Integration | 100 blocks, 360x780dp, `COARSE`; also `COMPACT` |
| R1 | `AUT/ui/screens/PageDensityCountTest.kt` | `pageView_should_ShowAtLeast1_5xBlocks_When_EachFormatOnDesktop` | Integration | 1280x800dp, `FINE`; `COMPACT`, `TIGHT_ON_POINTER`, `HIDDEN_HANDLE` |
| R1: long notes (gate G17) | `AUT/ui/components/BlockRowHeightTest.kt` | `longNote_should_RecordLinesAndHeightSplit_When_Comfortable` | Integration | Mixed fixture, phone and desktop; numbers go to the owner |
| R1 (G17) | `AUT/ui/screens/PageDensityCountTest.kt` | `longNote_should_MeetAgreedLineTarget_When_DensestFormat` | Integration | Visible text lines per format; target not yet agreed |
| R1, R20 (gate G18) | `implementation/owner-verification.md` | `phoneCheck_should_Pass_When_Phase3Starts` | Manual | Story 2.2.4: real notes, mis-taps, long-press drag; blocks Phase 3 |
| R2: default layout unchanged | `CT/ui/density/ResolveMetricsTest.kt` | `resolveMetrics_should_EqualTodayLiterals_When_Comfortable` | Unit | Happy |
| R2 | `CT/ui/density/DensityPreferencesTest.kt` | `read_should_ReturnComfortableDefaults_When_KeyMissingOrUnknown` | Unit | Error: missing and "cozy" |
| R2 | `AUT/ui/components/PageDensityBaselineRenderTest.kt` | `render_should_MatchPreRefactorBaseline_When_NoStoredPreference` | Screenshot | Recorded before the refactor |
| R2 | `AUT/ui/components/BlockRowHeightTest.kt` | `blockList_should_KeepMeasuredPitch_When_Comfortable` | Integration | Every block type, font scale 1.0 and 2.0 |
| R2 | `JT/ui/screenshots/MobileScreenshotTest.kt` | `desktopGoldens_should_BeByteUnchanged_When_DefaultSettings` | Screenshot | Existing goldens, no re-record |
| R3: edit, reorder, collapse, selection, lasso in every format | `JT/ui/components/BlockListDropZoneTest.kt` | `computeDropTarget_should_ReturnAboveChildBelow_When_RowIs32dp` | Unit | Happy |
| R3 | `AUT/ui/components/BlockListDragGeometryTest.kt` | `drag_should_NeverTargetHiddenBlock_When_ParentCollapsed` | Unit | Error: stale bounds |
| R3 | `AUT/ui/components/BlockListDragGeometryTest.kt` | `drag_should_MoveB5BelowB7_When_PointerOverLowerQuarterOfB7` | Integration | Must be run on current code first; also scrolled and after reorder |
| R3 | `AUT/ui/components/BlockListDragGeometryTest.kt` | `selection_should_NotResizeOrShiftRows_When_DragEntersSelectionMode` | Integration | Gate G13 |
| R3 | `AUT/ui/components/DensityBehaviorMatrixTest.kt` | `blockList_should_MatchComfortableResult_When_EditReorderCollapseSelectLassoInEachFormat` | Integration | 4 formats x 5 behaviours; drag only where a handle shows, toolbar and actions in all (G16) |
| R4: no scroll frame-time regression | `AUT/ui/components/DensityLargePageTest.kt` | `focusMove_should_RecomposeOnlyTwoRows_When_2000Blocks` | Unit | Happy |
| R4 | `AUT/ui/components/DensityLargePageTest.kt` | `rowBounds_should_NotBeCopiedPerRow_When_PageWideReflow` | Unit | Error: quadratic copy |
| R4 | `implementation/owner-verification.md` | `scrollP95_should_StayWithinThreshold_When_ComparedWithPreFeature` | Manual | `./dev.sh` JFR, median of 3; Comfortable within 5%, Compact within 10% or under 16.7ms |
| R5: switching applies live | `CT/ui/density/DensityPreferencesTest.kt` | `update_should_EmitNewPrefs_When_FormatChanged` | Unit | Happy |
| R5 | `CT/ui/density/DensityPreferencesTest.kt` | `update_should_KeepChoiceForSession_When_SettingsWriteFails` | Unit | Error (ux.md surfaces 1 and 8) |
| R5 | `AUT/ui/DensityQuickSwitchTest.kt` | `openPage_should_RepaintWithoutRestart_When_FormatPicked` | Integration | Settings, menu, palette |
| R6: long pages | `AUT/ui/screens/DensityAnchorTest.kt` | `formatSwitch_should_KeepFirstVisibleBlock_When_PageScrolled` | Unit | Happy, b40 |
| R6 | `AUT/ui/screens/DensityAnchorTest.kt` | `anchor_should_FallBackToNearestBlock_When_AnchorRemovedExternally` | Unit | Error |
| R6 | `AUT/ui/components/DensityLargePageTest.kt` | `formatSwitchAndFocus_should_IdleUnder100ms_When_2000Blocks` | Integration | Times recorded before and after; the 100ms bound is for focus moves only |
| R7: selectable formats in Settings, stored per device | `CT/ui/density/DensityPreferencesTest.kt` | `update_should_RoundTripEveryFormat_When_ReadByNewInstance` | Unit | Happy |
| R7 | `CT/ui/density/DensityPreferencesTest.kt` | `read_should_DefaultEachKeyIndependently_When_ValuesCorrupt` | Unit | Error |
| R7 | `AUT/ui/components/settings/DensitySettingsTest.kt` | `settings_should_PersistAndRepaintPreview_When_RadioPicked` | Integration | Radio per format, two switches, preview |
| R8: mockups compared before implementation | `design/mockups.html` | `mockups_should_BeReviewedByOwner_When_Phase2Starts` | Manual | Gate G0 recorded |
| R9: rows, indent, headings, margins, journals | `CT/ui/density/ResolveMetricsTest.kt` | `resolveMetrics_should_TightenIndentMarginAndHeading_When_Dense` | Unit | Happy |
| R9 | `AUT/ui/components/BlockRowHeightTest.kt` | `rowsAndCards_should_NotOverlapOrClip_When_DenseAtFontScale2` | Unit | Error: quote, rule, code, ordered, image, Mermaid, query |
| R9 | `AUT/ui/screens/PageDensityCountTest.kt` | `journalsView_should_ShrinkDayChrome_When_Dense` | Integration | Two days |
| R10: change density from the page | `AUT/ui/DensityQuickSwitchTest.kt` | `topBarMenu_should_ApplyCompact_When_Picked` | Unit | Happy |
| R10 | `AUT/ui/DensityQuickSwitchTest.kt` | `requestDensityChange_should_ApplyOnRelease_When_FormatOrModeChangedDuringDrag` | Unit | Error: `MetricsFreeze`; drop completes first |
| R10 | `AUT/ui/DensityQuickSwitchTest.kt` | `formatPick_should_PersistReadingMode_When_ModeWasEditing` | Integration | Persisted mode reset |
| R11: auto-relax option, restores afterwards | `CT/ui/density/ResolveMetricsTest.kt` | `resolveMetrics_should_GrowOnlyFocusedRow_When_RelaxEnabled` | Unit | Happy, with property: horizontal and top tokens equal |
| R11 | `CT/ui/density/ResolveMetricsTest.kt` | `resolveMetrics_should_IgnoreFocus_When_RelaxOffOrComfortable` | Unit | Negative |
| R11 | `AUT/ui/components/RelaxWhileEditingTest.kt` | `focusedRow_should_RelaxThenRestoreAfterDelay_When_FocusLeaves` | Integration | Test clock; no all-dense frame between rows |
| R12: edited line stays put | `AUT/ui/components/RelaxWhileEditingTest.kt` | `tappedLine_should_NotMove_When_PreviousRelaxedRowCanShrink` | Unit | Happy: above and below, offset over delta |
| R12 | `AUT/ui/components/RelaxWhileEditingTest.kt` | `relaxedRow_should_BeHeld_When_ScrollRangeCannotAbsorb` | Unit | Error: offset 0, short page, list end |
| R12 | `AUT/ui/screens/DensityAnchorTest.kt` | `focusedLine_should_StayVisibleAndAnchored_When_KeyboardOpensAndModeSwitches` | Integration | Within 1dp, or above the IME inset |
| R13: editing includes reorder; 48dp handle while reading stays tight | `CT/ui/density/ResolveMetricsTest.kt` | `resolveMetrics_should_Return48dpHandle_When_EditingMode` | Unit | Happy |
| R13 | `AUT/ui/components/RelaxWhileEditingTest.kt` | `metrics_should_Freeze_When_PointerDownForDragOrLasso` | Unit | Error: no reflow mid-gesture |
| R13 | `AUT/ui/components/HiddenHandleReorderTest.kt` | `handle_should_AppearAt48dpAndReorder_When_EditingModeInHiddenFormat` | Integration | Explicit mode only; see coverage gap 1 |
| R14: visible mode button, state clear | `AUT/ui/InteractionModeButtonTest.kt` | `button_should_TogglePressedState_When_Tapped` | Unit | Happy |
| R14 | `AUT/ui/InteractionModeButtonTest.kt` | `button_should_BeAbsent_When_ComfortableAndTapToEditOn` | Unit | Negative |
| R14 | `AUT/ui/ModeSwitchSafetyTest.kt` | `modeSwitch_should_PersistTypedTextAndUndo_When_ToggledBeforeDebounce` | Integration | Repository and disk; disk conflict still shown |
| R15: tap edits, or read-only when "Tap to edit" is off | `CT/ui/state/PageIntentGateTest.kt` | `intents_should_PassOrSwitchThenRun_When_InteractionAllows` | Unit | Happy, every method in 3 states |
| R15 | `CT/ui/state/PageIntentGateTest.kt` | `intents_should_LeaveContentUnchangedAndPostHint_When_ReadOnly` | Unit | Error; `Job` already completed; exempt writers succeed |
| R15 | `AUT/ui/ReadOnlyWriteGateTest.kt` | `page_should_RejectEveryGatedEntryPoint_When_ReadOnly` | Integration | Each row of the plan's write-entry table, page and journals; links, copy, collapse still work |
| R16: button placement and shortcut | `AUT/ui/InteractionModeButtonTest.kt` | `shortcut_should_ToggleModeAndAnnounce_When_CtrlAltE` | Unit | Happy; palette too |
| R16 | `AUT/ui/InteractionModeButtonTest.kt` | `back_should_Navigate_When_ModeRestoredFromDisk` | Unit | Negative: Escape/Back not intercepted |
| R16 | `AUT/ui/InteractionModeButtonTest.kt` | `escapeThenEscape_should_BlurThenLeaveEditing_When_EnteredThisSession` | Integration | Fails on current code for the blur |
| R17: mode persistence; new and empty pages | `CT/ui/density/DensityPreferencesTest.kt` | `effectiveInteraction_should_AllowTapEdit_When_PageOpenedEmpty` | Unit | Happy |
| R17 | `CT/ui/density/DensityPreferencesTest.kt` | `openedForEditing_should_NotBeSet_When_ContentNotYetLoaded` | Unit | Error: slow load |
| R17 | `AUT/ui/ReadOnlyWriteGateTest.kt` | `emptyPage_should_OfferTypingOrEditButton_When_OpenedEmptyOrEmptiedLater` | Integration | Restart restores mode only with tap-to-edit on |
| R18: quick actions (tick a task) in Reading | `AUT/ui/ReadingTaskToggleTest.kt` | `checkbox_should_TurnTodoIntoDone_When_Tapped` | Unit | Happy; row height unchanged |
| R18 | `AUT/ui/ReadingTaskToggleTest.kt` | `marker_should_RenderAsText_When_NotReadOnlyOrNotTaskMarker` | Unit | Negative |
| R18 | `AUT/ui/ReadingTaskToggleTest.kt` | `toggle_should_SaveAndUndo_When_NoEditorOpen` | Integration | Repository |
| R19: button and auto-relax compatible | `CT/ui/density/ResolveMetricsTest.kt` | `resolveMetrics_should_ReturnComfortable_When_EditingModeAndFocused` | Unit | Happy |
| R19 | `AUT/ui/components/RelaxWhileEditingTest.kt` | `rows_should_ReturnToFormat_When_LeavingEditingWhileFocused` | Unit | Error: no stuck override |
| R20: under-48dp targets only by explicit choice | `AUT/ui/components/settings/DensitySettingsTest.kt` | `settings_should_WarnUnder48dp_When_FormatHasSmallTouchTargets` | Unit | Happy |
| R20 | `CT/ui/density/DensityPreferencesTest.kt` | `format_should_StayComfortable_When_NeverChosen` | Unit | Negative, both pointer classes |
| R21: view and edit share metrics | `AUT/ui/components/ViewEditParityTest.kt` | `blockText_should_NotMove_When_EnteringEdit` | Unit | Happy: H1 to H3, paragraph, two metric sets |
| R21 | `AUT/ui/components/ViewEditParityTest.kt` | `codeAndQuoteEditors_should_KeepLeftEdgeAndPadding_When_RawTextRewraps` | Unit | Error case |
| R22: reorder without a handle is discoverable and accessible | `AUT/ui/components/HiddenHandleReorderTest.kt` | `toolbarAndSemanticsActions_should_MoveSubtree_When_HandleHidden` | Unit | Happy: Up, Down, Indent, Outdent |
| R22 | `AUT/ui/components/HiddenHandleReorderTest.kt` | `moveUp_should_BeNoOpWithFeedback_When_FirstSibling` | Unit | Error (ux.md section 5) |
| R22 | `AUT/ui/components/HiddenHandleReorderTest.kt` | `hiddenFormat_should_ExplainWhereReorderWent_When_FirstSelected` | Integration | Settings or first switch |
| R23: markdown on disk and table density unchanged | `AUT/ui/ModeSwitchSafetyTest.kt` | `markdown_should_BeByteIdentical_When_FormatsAndModesCycled` | Integration | Disk |
| R23 | `AUT/ui/components/settings/DensitySettingsTest.kt` | `tableDensity_should_NotChange_When_PageDensityChanges` | Unit | Negative (gate G15) |

`primaryPointerClass()` actuals have no unit test beyond the Android render; web is checked in the manual row for UX-3 and Story 4.2.1.

## UX Acceptance Tests

Criteria are `design/ux.md` section 9. Playwright cannot query the Compose/Wasm canvas by node, so web and device steps are manual screenshots.

| UX Criterion | Test File | Test Name | Tool | Steps |
|---|---|---|---|---|
| 1: change format in at most 3 actions, no Save or restart | `AUT/ui/components/settings/DensitySettingsTest.kt` | `user_should_ChangeFormatInThreeActions_When_OnAnyPage` | Robolectric | Settings, Editor, radio; page changed |
| 2: no preference, identical rows | `AUT/ui/components/PageDensityBaselineRenderTest.kt` | `rows_should_MatchToday_When_NoPreference` | Roborazzi | Fresh `Settings`, compare baseline |
| 3: each applicable compact format shows at least 1.5x | `AUT/ui/screens/PageDensityCountTest.kt`, plus `scripts/serve-web.sh` | `visibleBlocks_should_Be1_5x_When_ApplicableCompactFormat` | Robolectric and manual web | Count at phone and desktop; web at 390px and desktop checks pointer class |
| 4: enter or leave Editing in 1 action | `AUT/ui/InteractionModeButtonTest.kt` | `user_should_ToggleModeInOneAction_When_PhoneOrDesktop` | Robolectric | Both widths |
| 5: two non-colour cues for mode | `AUT/ui/components/PageDensityRenderTest.kt` | `screenshot_should_ShowTwoModeCues_When_Editing` | Roborazzi and manual | Pressed button and accent line; compare in grayscale, each format, and Comfortable with tap-to-edit off |
| 6: anchored line moves at most 1dp | `AUT/ui/screens/DensityAnchorTest.kt` | `anchor_should_MoveAtMost1dp_When_FocusModeOrFormatChanges` | Robolectric and device | Include Journals day boundary; scroll-limit exceptions asserted |
| 7: focus never rewraps or shifts | `AUT/ui/components/RelaxWhileEditingTest.kt` | `focus_should_KeepLineCountAndLeftEdge_When_RowRelaxes` | Robolectric | Wrapped block, each format |
| 8: read-only page changes only after visible switch | `AUT/ui/ReadOnlyWriteGateTest.kt` | `tapsKeysAndDrags_should_NotMutate_When_ReadOnly` | Robolectric | Tap, key, drag; message shown; undo switches mode first |
| 9: move up and down without drag in at most 2 actions | `AUT/ui/components/HiddenHandleReorderTest.kt` | `user_should_MoveBlockInTwoActions_When_AnyFormat` | Robolectric | Tap line, tap Up or Down; phone and desktop |
| 10: at least 48dp in Editing, never under 24x24 | `AUT/ui/components/DensityBehaviorMatrixTest.kt` | `targets_should_MeetMinimumBounds_When_EachFormatAndMode` | Robolectric and device | Handle, caret, task box, selection checkbox, bullet; 24x24dp measured hit bounds, not touch expansion (Task 2.2.1b) |
| 11: under-48dp stated, never auto-selected | `AUT/ui/components/settings/DensitySettingsTest.kt` | `under48dpNote_should_ShowOnlyOnAffectedFormats_When_SettingsOpen` | Robolectric | Text per radio; fresh install stays Comfortable |
| 12: button focusable, announced, sized | `AUT/ui/InteractionModeButtonTest.kt` | `button_should_ExposeNameStateAndSize_When_Focused` | Robolectric and manual TalkBack | Tab to it; "Editing mode", pressed; 48dp touch, 32dp mouse |
| 13: no clipping at font scale 2.0 | `AUT/ui/components/PageDensityRenderTest.kt` | `render_should_NotClipOrOverlap_When_FontScale2` | Roborazzi, open PNGs | Wrapped, heading, level 8, RTL, each format |
| 14: contrast at least 4.5:1 in light, dark, stone | `CT/ui/density/DensityContrastTest.kt` | `contrast_should_BeAtLeast4_5_When_TextOnFocusedRowTint` | Unit and manual icon check | Compute from theme colours (Task 4.1.1c) |
| 15: fifth or later block drops at indicator | `AUT/ui/components/BlockListDragGeometryTest.kt` | `drop_should_MatchIndicator_When_FifthOrLaterBlockDragged` | Robolectric and device | Each format with a handle |
| 16: every surface 7 state has its exit | `AUT/ui/ReadOnlyWriteGateTest.kt` | `edgeStates_should_OfferListedExit_When_Reached` | Robolectric and manual | All 8 rows of surface 7, including selection clearing |

## Plan criteria added after review

| Criterion | Test File | Test Name | Type |
|---|---|---|---|
| Hint reads "Turn on Editing mode to make changes" (3.2.1, 3.2.2) | `AUT/ui/ReadOnlyWriteGateTest.kt` | `textTap_should_ShowEditingModeHint_When_ReadOnly` | Robolectric |
| Selection clears in read-only (3.2.2) | `AUT/ui/ReadOnlyWriteGateTest.kt` | `selection_should_Clear_When_PageBecomesReadOnly` | Robolectric |
| Accent line only while Editing (3.1.2) | `AUT/ui/InteractionModeButtonTest.kt` | `accentLine_should_ShowOnlyInEditing` | Robolectric |
| Done button (3.1.2) | `AUT/ui/InteractionModeButtonTest.kt` | `done_should_LeaveEditingAndClearFocus_When_Tapped` | Robolectric; pages and journals |
| Keyboard-covered line scrolls into view (3.3.1) | `AUT/ui/components/RelaxWhileEditingTest.kt` | `focusedLine_should_ScrollAboveKeyboard_When_Covered` | Robolectric and device |
| Failed preference write (2.1.1) | `CT/ui/density/DensityPreferencesTest.kt` | `update_should_KeepChoiceForSession_When_SettingsWriteFails` | Unit (also under R5) |
| Move at first or last sibling (2.2.2) | `AUT/ui/components/HiddenHandleReorderTest.kt` | `moveUp_should_BeNoOpWithFeedback_When_FirstSibling` | Robolectric; also Move Down on last |
| Settings labels and below-48dp notice (2.3.1) | `AUT/ui/components/settings/DensitySettingsTest.kt` | `under48dpNote_should_ShowOnlyOnAffectedFormats_When_SettingsOpen` | Robolectric |

Delivery: criteria are verified with the slice that ships them (plan "Delivery slices"); those needing Editing mode, read-only or auto-relax run with slice (c).

## Manual-only checks (owner)
Mis-taps on expanded hit areas, long-press drag, real keyboard with relax, Android Back, TalkBack move actions, frame times, iOS. Record in `implementation/owner-verification.md`.

## Migration
N/A: `plan.md` has no Migration Plan section; only new `Settings` keys, ignored by older builds.

## Test Stack
- **Unit**: `kotlin.test` with `kotest-assertions-core` and `kotest-property`; Compose UI test under Robolectric.
- **Integration**: Robolectric screens with in-memory repositories and `Settings`, fake file system for disk assertions.
- **E2E / UX**: Robolectric and Roborazzi; manual web and device checklist.

## Coverage Targets and How to Measure

| Stack | Command | Target |
|---|---|---|
| Changed lines | `scripts/ci/bazel-diff-coverage.py --android` | at least 80% (PR gate) |
| Pure logic | `bazel test //kmp:business_tests` | pass |
| Compose behaviour | `bazel test //kmp/src/androidUnitTest/kotlin:android_unit_tests --config=android` | pass |
| Desktop | `scripts/jvm-display-check.sh -- bazel test //kmp:jvm_tests --sandbox_add_mount_pair=/tmp/.X11-unix --test_env=DISPLAY --test_env=XAUTHORITY` | pass |
| Lint and web | `bazel test //kmp:detekt`, `bazel build //kmp:web_app` | pass |

## Coverage gaps

Every requirement and UX criterion has a test or manual step above. The earlier gaps (caret target size, second mode cue, contrast test, ux.md items without a plan criterion, conflicting strings) are now covered in `plan.md` and `ux.md`. What remains:

1. **R13 is partial by design**: auto-relax triggers on text focus only (G6) and is narrow (G16), so a drag from Reading never gets a 48x48 handle; only the explicit Editing mode does. Owner should confirm at G6 and G16.
2. **Not automatable**: R4 frame time, R8 mockup review, the G18 phone check and real touch behaviour.
3. **Not yet set**: the long-note line target (G17); its test cannot assert until the number is agreed.
