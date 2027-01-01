# Validation Plan: web-clipper

**Date**: 2027-01-01. **For**: `requirements.md` (items 1 to 9), `plan.md` (stories 1.1 to 4.1), `design/ux.md` (UX-1 to UX-28).

**Happy path**: Given today's journal is open in SteleKit and a page is open in Chrome, when the reader right-clicks the page and chooses `Save page to SteleKit`, then within 1 s a
notice says `Saved to today's journal`, and the journal file holds all earlier lines and one new bullet `[title](address)`.

**Status**: *exists* (on the branch, passes) · *extend* (add to or change that test) · *new* · *manual* (steps M1 to M11 below). **F** marks the must-fail list: the test must be seen red on
commit `0d62a5c` before the fix. Evidence for each F is at the end.

**Built**: the tests exist. Names changed while they were written; the table "As built" at the end says where each row is held. Rows 8 and 19 changed with ADR-002
(no share queue, encrypted graphs refused in `ExternalCaptureWriter`), and the start of the app no longer refreshes the unpacked extension (row 43).

## Where tests go
| Short | File | Registered in |
|---|---|---|
| EW, JRN | `jvmTest/.../capture/ExternalCaptureWriterTest.kt`; `ExternalCaptureJournalTest.kt` (new: real SQLite, real files, the app's `GraphLoader` and `GraphWriter`) | `AllJvmTests.kt` |
| DED, SOCK, POLL, PCW | `jvmTest/.../capture/` `CaptureDeliveryDedupIntegrationTest`, `CaptureSocketListenerTest`, `PendingCapturePollerTest`, `PendingCaptureWriterTest` | there already |
| HC | `jvmTest/.../desktop/MainCliCaptureIntegrationTest.kt` (moves with `runHeadlessCapture`) | there already |
| HOST, CLI | `jvmTest/.../browser/BrowserHostTest.kt`, `BrowserExtensionCliTest.kt` | there already |
| OFF | `businessTest/.../capture/JournalAppenderOffGraphTest.kt` | there already |
| PAR | `businessTest/.../parsing/InlineParserHostileInputTest.kt` (new; timing tests stay on the JVM, so they don't run in the iOS simulator) | `AllBusinessTests.kt` |
| FMT | `commonTest/.../capture/WebClipFormatterTest.kt` | there already |
| NOT | `androidUnitTest/.../ui/WaitingCaptureNoticeTest.kt` (new, Robolectric, as `CLAUDE.md` asks for Compose behaviour) | `AllAndroidUnitTests` |
| JS, BG, HELP | `browser-extension/tests/` `clip.test.js`; `background.test.js` and `help.test.js` (new), with `fake-chrome.js` | the file list in `ci.yml:119`, **which names each file**: add both or CI skips them |
| SMK | `scripts/ci/smoke-desktop-app.sh` (deb and AppImage in `bazel-ci.yml` and `release.yml`) | |

`modules_manifest.bzl` lists main sources only; a new main file goes there, a new test class goes in the suites above. New extension files also go in `browser-extension/BUILD.bazel` and `BrowserExtensionFiles.NAMES`.

## Plan criteria to tests
| # | Story criterion | Test | Status |
|---|---|---|---|
| 1 | 1.1 lines only the file has stay | JRN `externalCapture_should_KeepLinesOnlyTheFileHas_When_JournalChangedOnDisk` | new **F1** |
| 2 | 1.1 a journal on disk but not in the database keeps its bullets and its file name (`-` and `_`) | JRN `externalCapture_should_KeepBulletsAndFileName_When_DatabaseHasNoSuchJournal` | new **F2** |
| 3 | 1.1 never twice; the user's edit is kept | DED `captureDelivery_should_KeepOneBullet_When_JournalIsReReadBeforeTheReplay`, `..._KeepTheUsersEdit_When_Replayed` | extend **F3** |
| 4 | 1.1 the editor's next save is not refused | JRN `editorSave_should_Succeed_When_ACaptureWasAddedToTheOpenJournal` | new **F4** |
| 5 | 1.1 ordinary pages are never refused | JRN `externalCapture_should_AddOneBullet_When_JournalHasQuoteRuleListHeadingTable`; asserts also that each old bullet's text is there once | new |
| 6 | 1.1 stop between row and file | JRN `externalCapture_should_RepairTheFile_When_TheAppStoppedBeforeIt`; like `JournalAppenderTest.append_should_WriteTheFile_When_RetryFollowsAFailedPageFlush` | new |
| 7 | 1.1 unsaved typing waits | EW `write_should_WaitPageBusy_When_JournalHasUnsavedTyping`; the router has `router_should_Defer_When_EditorHasUnsavedEditsOnTheJournal` | new |
| 8 | 1.1 a closed encrypted graph gets no plain-text file, in the graph or in the share queue | OFF `productionRouter_should_WriteNothing_When_TheClosedGraphIsEncrypted` | new **F5** |
| 9 | 1.1 saved 23:59, added next morning | JRN `externalCapture_should_UseTheDayOfTheSave_When_AddedLater` (id with yesterday's time); `JournalServiceTest` `ensureJournal finds or makes the page of that day` | new, extend |
| 10 | 1.1a not ready; git conflict markers | EW `before_the_app_is_ready_nothing_is_called_safe`; JRN `externalCapture_should_WaitAndLeaveTheFile_When_ItHasConflictMarkers` | extend, new |
| 11 | 1.2 two instances, one graph gets it | POLL `scanOnce_should_ReachOneGraph_When_TwoInstancesShareTheFolder` (in one JVM the lock throws `OverlappingFileLockException`: must count as taken); M10 | new **F6** |
| 12 | 1.2 a second instance starts and stops | SOCK `firstListener_should_StillAnswer_When_ASecondOneStartedAndStopped`; stale socket: existing `..._DeleteStaleSocketFileAndRebind_...` | new **F7**, exists |
| 13 | 1.2 dev build uses its own folder and socket | PCW `capturePaths_should_FollowDevDataDir` | new |
| 14 | 1.2 a file system without locks | POLL `scanOnce_should_AddTheCaptureAndLogOnce_When_LocksAreRefused` | new |
| 15 | 1.2 100 polls, one log line, no captured text in any | POLL `scanOnce_should_LogOncePerReason_And_NeverTheText` (also for broken JSON) | new |
| 16 | 1.2 a file that is gone was handled | POLL `scanOnce_should_Continue_When_AFileIsGone` | new |
| 17 | 1.2 up to 1 MiB on the socket | SOCK `listener_should_TakeTheLongestSelection` (100,000 characters, worst escaping); raise the sizes in `..._PayloadExceeds64Kb` and `..._ReplyErrWithoutReset_...` above the new cap | new, extend |
| 18 | 1.2 (tech debt row) socket and folder belong to the user | SOCK `..._SetSocketFilePermissionsTo0600_...`; SOCK `listener_should_NotListen_When_ItsFolderBelongsToSomeoneElse`; PCW `write_should_MakeTheFolderOwnerOnly` (code is there, no test) | exists, new, new |
| 19 | 1.3 the chosen graph isn't open and can't be written | EW `write_should_AnswerQueuedWithTheGraphName_When_TheShareQueueTookIt`; the save is in `ShareInbox` | new **F8** |
| 20 | 1.3 open encrypted graph: error, no copy on disk | HC `headlessCapture_should_ReturnRefusedAndLeaveNoFile_When_TheGraphIsEncrypted`; HOST `a_refused_save_says_why` | new |
| 21 | 1.3 the graph is named only if there are several | HOST `the_graph_is_named_only_when_there_are_several` | new |
| 22 | 1.3 SteleKit closed | HOST `a_closed_app_is_reported_as_queued`; HC `cliCaptureBranch_should_ReuseSameCaptureId_...` | exists |
| 23 | 1.3 refused at the next start: file stays, one notice, added once fixed | POLL `refusedCapture_should_StayAndBeAdded_When_TheTargetIsFixed`; NOT `waitingCapture_should_ShowOneNoticePerReason` | new |
| 24 | 1.3a one JSON line; old and new versions together | SOCK `newClient_should_QueueWithTheSameId_When_AnOldAppAnswersErr`, `..._AnswersOk`; `oldClient_should_QueueWithTheSameId_When_TheAnswerIsJson` | new |
| 25 | 1.3c every exception gets a reply; failures are logged without title, address or text | HOST `any_exception_gets_an_answer`, `the_failure_log_holds_no_page_content` | new |
| 26 | 1.3c versions differ; selection (or title) too big | HOST `a_newer_extension_is_told_to_update_the_app`, `an_older_extension_is_told_to_update_itself`, `an_oversized_message_is_called_too_long` (today `broken_messages_...` expects "Reload") | exists, new, extend |
| 27 | 1.3c nothing but the reply on stdout | SMK, row 47 | extend |
| 28 | Migration: waiting files of an older version, unknown fields in a newer one | POLL `scanOnce_should_AddTheCapture_When_TheFileHasUnknownFields`, `..._When_AnOlderVersionWroteIt`. No schema change, so no `migration_should_be_reversible` | new |
| 29 | 2.1 time limits, each opener and the worst mix, page and inline; 300 character title | PAR `parse_should_TakeUnder2s_When_100000CharactersAreOneOpener`, `title_should_TakeUnder100ms_When_Hostile` (warm up first; best of 3) | new **F9** |
| 30 | 2.1 200,000 random inputs, same result as the old parser | One run with a copy of the old parser, seed and count in the pull request; PAR `parse_should_MatchTheRecordedResults` keeps 2,000 of them | new |
| 31 | 2.2 only web and mail links open or load | FMT `quoted_text_has_no_link_or_image_that_is_not_web_or_mail` (`[x](file:)`, `<smb:>`, `[x](//h)`, `[x](/p)`, `![x](https:)`, `![x](file:)`; property test on the parsed nodes) | new **F10** |
| 32 | 2.2 a person's own links are untouched | `InlineLinksSpec` unchanged | exists |
| 33 | 2.2 indentation; a cut title keeps emoji whole; no title; tracking in text and title | FMT `quoted_code_keeps_its_indentation`, `a_cut_title_never_splits_an_emoji`, `tracking_is_removed_from_links_in_the_text`; `a_page_without_a_title_shows_its_address` | new, new, new, exists |
| 34 | 2.2 page links and tags in selected text stay live | FMT `page_links_and_tags_in_selected_text_stay_live` | new |
| 35 | 3.1 each result's words, in section 3 of `ux.md` | JS `each result has exactly its title and message` (table test); `no title over 40, no message over 100`; `a subject is cut at 80 and no emoji is split` | extend, new, new |
| 36 | 3.1 not connected: stays, and a click opens help | BG `a failure stays, and its click opens the right part of the help page` | new |
| 37 | 3.1 badge and button title | BG `badge and title follow every state`, `saved and queued are cleared after 10 s, a failure at the next save or when help opens` | new |
| 38 | 3.1 a notice that can't be shown doesn't make a failure | BG `a saved page stays saved when the notice fails` | new **F11** |
| 39 | 3.1 second click; 2 s; 15 s | BG `two quick clicks send one save`, `Saving shows only after 2 s`, `no answer in 15 s is its own result` | new |
| 40 | 3.2 button and shortcut | BG `the button saves the page also with text selected`, `the shortcut saves the selection, or the page when there is none or only spaces`, `Help opens the help page`; JS `the manifest offers Alt+Shift+S under its name` | new |
| 41 | 3.2 Chrome's own pages; PDF | BG `a browser page is refused without starting the host`, `a PDF tab saves its address` | new |
| 42 | 3.3 help page, this computer's command | HELP `every command and both anchors are in the page without scripts`; CLI `install_writes_the_command_that_works_here`; CLI `the_unpacked_extension_has_every_file_...` (add `help.*`, `commands`) | new, new, extend |
| 43 | 3.3 updates at start | CLI `start_refreshes_the_copy_and_repairs_a_missing_program`, `start_writes_nothing_when_no_browser_was_connected`, `a_dev_build_repairs_nothing` | new |
| 44 | 3.3 install, status, remove, `--help` | CLI `install_connects_only_the_browsers_that_are_there`, `remove_undoes_install` (folder gone too), `install_explains_what_is_missing_...`, `anything_else_prints_the_usage` (`--help` ends 0); `status_says_when_the_program_is_gone`; `every_line_fits_80_columns`; `files_are_for_the_owner_only` | extend ×4, new ×3 |
| 45 | 3.3 Flatpak and Snap; beta, dev, canary; Chrome for Testing on a Mac | CLI `a_sandboxed_browser_is_named_also_beside_a_connected_one`; `each_system_looks_where_its_browsers_look` | new, extend |
| 46 | 3.4 icon at 16 px | M9; JS `each icon file has the size the manifest says` | manual, new |
| 47 | 4.1 the packaged program as host | SMK: `install` into a made-up browser folder, start the registered path with the origin, send one frame; exactly one frame `queued` comes back, one file waits; print the time | extend |
| 48 | 3.5 and 4.1 renders, documents | M9, M11 | manual |

The wiring itself: `MainCaptureFlowTest.onGraphManagerReady_...` (*extend*) must also cover `CaptureSurfaces.attachShareServices`, `attachTargetSettings` and the new binding; today deleting those lines passes.
Kept as they are: EW `without_a_chosen_graph_...`, `the_graph_chosen_for_captures_wins_...`, `captures_arriving_together_...`; HOST `another_extension_is_refused_...`; FMT `whatever_a_page_sends_stays_one_block_...`; JS "agreement with the app".

## Requirements to tests
| Requirement | Rows | Happy path | Error path |
|---|---|---|---|
| 1 Entries, button, shortcut | 40, 41, M1, M2 | JS `a page / a link / a selection ...` (*exists*) | 41 |
| 2 What lands | 31, 33, 34 | FMT `page_becomes_a_titled_link`, `selection_is_quoted_under_the_source_link` (*exists*) | FMT `too_much_or_no_text_is_refused_...` (*exists*) |
| 3 Where it lands | 1 to 9, 19 | EW, 2 tests (*exists*) | 7, 8, 10 |
| 4 SteleKit closed | 22, 23, 28 | 22 (*exists*) | 23, M5 |
| 5 Tracking parameters | 33 | HOST `a_page_is_delivered_as_one_clean_link` (*exists*) | HOST `tracking_parameters_stay_when_the_setting_is_off` (*exists*) |
| 6 Install, status, remove | 42 to 45, 47, M8 | CLI (*extend*) | 44, 45 |
| 7 Security | 8, 18, 29, 31, 34 | JS `it asks for no site access` (*exists*) | HOST `another_extension_is_refused_...` (*exists*), M3 |
| 8 A failed save says so | 20, 23, 25, 26, 35 to 39 | 35 | 36, 38, M4 |
| 9 UX and UI | next table | M9 | M4, M6, M7 |
| Speed: notice within 1 s (AppImage 3 s) | 47, M1 | SMK prints the host's time | M1, by stopwatch |
| Logs without page content | 15, 25 | | |

## UX acceptance
| UX | Test | | UX | Test |
|---|---|---|---|---|
| 1 | M1 | | 15, 16 | M7 |
| 2 | JS `each menu item ...` (*extend*: strings, contexts, no `mailto:`), row 40 `Help`; submenu M1 | | 17 | HELP `text and edges have enough contrast in light and dark`; M9, forced colours M7 |
| 3 | 40 | | 18 | 42; BG row 36 |
| 4 | 39 and 3 | | 19 | M2 |
| 5 | 35 | | 20 | M7 |
| 6 | 35, 39, 19; HOST `each_waiting_reason_answers_queued` (*new*) | | 21, 22, 23 | 44 |
| 7 | 21, 35 | | 24 | M8 |
| 8 | 36 (own id for each failure), M4 | | 25 | M4; JS `the card has its name and description` (*new*) |
| 9, 10 | 37, 38 | | 26 | M9 |
| 11 | M6 | | 27 | FMT (*exists*), M9; no visible `id::`: M9 |
| 12 | 23, M5 | | 28 | JS, HELP, CLI `every text says SteleKit and has no dash as punctuation` (*new*); sentence case is read by eye |
| 13 | M4; row 42 | | 14 | M7 |

## Manual steps (a real Chrome, a new profile, a journal with a few old bullets; note Chrome's and the system's version)
- **M1** Save a page, a link and a three-paragraph selection with two clicks each, a linked image with three, a page with the button. Time each from click to notice. Focus, selection and scroll position stay. Open the journal file: old lines unchanged, one bullet per save.
- **M2** Without a mouse: `Alt+Shift+S` with and without a selection; Tab to a link, `Shift+F10`, arrows, Enter. Find the shortcut's name in `chrome://extensions/shortcuts`.
- **M3** On a page in a frame from another site, on a PDF and in a second extension that calls the host: the first two save, the last one is refused.
- **M4** Rename the host file, save, click the notice, press Copy, run it, save again. Then make a success after a failure: the failure notice is still there. Repeat for an encrypted graph and a browser page. No "Errors" button on the card.
- **M5** Choose an encrypted graph for captures, quit SteleKit, save, start SteleKit: its own notice appears. Choose another graph: the save is added once. Repeat with no graph, and with a journal changed by another program while SteleKit was closed.
- **M6** Notices off for Chrome: every result can be told from the badge, also in a grey-scale screenshot, on a light and a dark toolbar at 100%; `wait` isn't cut off; help is two clicks away.
- **M7** Help page: keyboard only; 200% and 320 px wide; forced colours; Orca or VoiceOver reads headings, "Copy the command for ..." and "Copied". Write down whether it reads the button's title and the system notice.
- **M8** Someone new to it follows only the printed steps, on Linux (deb, AppImage, Homebrew) and on a Mac. Move the program, run `status`, run the printed command. Then `remove`.
- **M9** Renders for the owner as listed in `ux.md` section 8. Journal entries from the app; menu, badge, notices, card and icon from Chrome. Label what is drawn. Record answer and date there.
- **M10** Two SteleKit windows with different graphs: five saves, each in one graph, once. Close the second: the next save still says "Saved".
- **M11** After the release: one page saved from the owner's everyday Chrome. Every test named here exists under that name.

## Must be seen red first (on `0d62a5c`)
Written against today's API (`ExternalCaptureWriter.write`, `scanOnce`, `WebClipFormatter.format`, `background.js` with a fake `chrome`), so that a red test means the defect and not a compile error. Bazel can't run on the planning machine: show red with the scratch runner used for
`research/architecture.md`, or with a first CI run that has the tests only. *Ran* means that the defect was reproduced in the research or reviews; *read* means traced in the code, so the red run is also the first proof.

| F | Row | What goes wrong today | Evidence |
|---|---|---|---|
| F1, F2 | 1, 2 | The journal is written from the database over the file | ran |
| F3 | 3 | No `id::`, so after a re-read the text is there twice. The existing test passes because it never re-reads | ran |
| F4 | 4 | The editor's next save is refused as a conflict | ran |
| F5 | 8 | `createTargetWriterRouter` never passes `encrypted`, so plain text is written | read |
| F6 | 11 | Both graphs get the bullet | ran |
| F7 | 12 | The second listener deletes the first one's socket file (`CaptureSocketListener.kt`, `start` and `stop`) | read |
| F8 | 19 | `isSafe` counts `Queued` as done, so the notice says "Added to today's journal". For the red run, ask the socket: today it answers `OK` | read |
| F9 | 29 | Exponential on emphasis; over 60 s for 100,000 `[`, `<` or `![`. Run each with a 10 s limit | ran |
| F10 | 31 | `file:` and `smb:` links and remote images become live | ran |
| F11 | 38 | `save()` catches the notice's error and reports "Not saved" | read |

Row 5 should be green before and after: it guards against the approach that was rejected. If its quote bullet grows on a re-read, that is the separate quote-bullet fix, which then has to land first.

## Stack, commands, targets
- `kotlin.test` with JUnit 4 and `kotest-property`: `bazel test //kmp:jvm_tests //kmp:business_tests`; `//kmp/src/androidUnitTest/kotlin:android_unit_tests --config=android`. `bun test browser-extension/tests`. No `Thread.sleep` or real `delay` (`TestHygieneAuditTest`): pass clocks and timers in.
- Coverage: `scripts/ci/bazel-diff-coverage.py --android`, 80% of changed lines, the gate that exists. `background.js` is outside it; rows 36 to 41 stand in.
- Out of reach of automation: what Chrome and the system draw, screen readers, a branded Chrome, a real second computer on the same home folder (not supported).

## As built
| Rows | Where |
|---|---|
| 1 to 6, 9, 10 | `ExternalCaptureJournalTest` (11 tests, real files and database), `CaptureDeliveryDedupIntegrationTest` |
| 7, 8, 10, 19 | `ExternalCaptureJournalTest.write_should_WaitPageBusy_...`, `ExternalCaptureWriterTest` (`an_encrypted_graph_never_gets_plain_text`, `a_closed_graph_that_cannot_take_it_now_...`, `a_missing_folder_is_not_made_anew`, `before_the_app_is_ready_it_waits`) |
| 11, 14, 15, 16, 28 | `PendingCapturePollerTest` |
| 12, 17, 18, 24 | `CaptureSocketListenerTest`, `CaptureSocketClientTest`, `PendingCaptureWriterTest` |
| 13 | `PendingCaptureWriterTest.a_development_copy_has_a_folder_and_socket_of_its_own` |
| 20, 22 | `MainCliCaptureIntegrationTest` |
| 21, 25, 26 | `BrowserHostTest` |
| 23 | `PendingCapturePollerTest.a_held_file_stays_...`, `HeldCaptureNoticesTest` (the notice itself is the app's own) |
| 29, 30 | `InlineParserHostileInputTest`; one run of 400,000 random inputs against the old parser: same nodes and ranges |
| 31 to 34 | `WebClipFormatterTest` |
| 35 to 42, 46 | `browser-extension/tests/` |
| 42 to 45 | `BrowserExtensionCliTest` |
| 47 | `scripts/ci/smoke-desktop-app.sh` |
| The wiring | `MainCaptureFlowTest.captureSurfaces_should_PassOnEveryPartOfTheApp_...` |
