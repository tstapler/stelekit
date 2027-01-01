# Adversarial Review: web-clipper

**Date**: 2027-01-01
**Verdict**: BLOCKED

Judged: `plan.md`, both ADRs and the code on `feat/chrome-save-extension`. "Ran" means run with `jshell` against the branch's compiled classes, without
Bazel, a browser or the app. "Read" means traced in the code. "Inferred" means neither. `design/ux.md` appeared during this review; where it
already answers a point, that is said, but `plan.md` and its acceptance criteria don't carry those answers yet.

## Blockers
- [ ] **B1. One quote bullet in today's journal stops every save of that day** (Stories 1.1, 1.3; ran). For a journal with a bullet `> one` and a second line `> two`,
  what the database would write reads back as `> one`, `> two`, `> `. Two things follow. `RoundTripGuard.verifyRendered` refuses the write for good
  (`merge/ActiveTargetWriter.kt:113`, `capture/RouterOffGraphRoute.kt:141`). Before that, the new check in Task 1.1a sees a block that "only the file has", so the result is
  `Waiting(UnreadDiskChange)`, which the glossary says "goes away by itself". It never does. The plan's claim that comparing two parses "keeps parser quirks out" is
  wrong. 27 other common forms passed (fences, tables, page properties, prose, CRLF, a clip with `id::`). The built version does save in this case, so this is a
  regression, and option C for selections would trigger it with the first saved quote.
  — **Recommendation**: fix the quote bullet first, as its own pull request, and add "a journal that has a quote bullet takes a save" to Story 1.1. In the check, compare the file with
  what the app last read from it, not with a new render; or compare the page's losses before and after the new bullet. Test the check on a real graph
  before shipping, as the splice guard was. It also decides whether shares and page copies on phones are refused.
- [ ] **B2. A save announced as queued can be refused later, and nobody is told** (Story 1.3, glossary; read). With SteleKit closed the host can only say "queued". The graph
  may then turn out to be encrypted, missing, not writable, or refused as in B1. The plan only says what the *host* does with `Refused`, and by then there is no host. This
  breaks the second success metric. Three parts of the plan also disagree:
  - Story 1.3 says a folder that can't be written gives `queued`; the glossary makes `Unwritable` a refusal; Task 1.3a deletes the file on a refusal. Together they delete the save.
  - `DrainResult` has no value for "this page can't be written without changing it" (`Deferred(permanent = true)`).
  - `--capture-text` shares this code and prints "Captured." without looking at the result (`desktop/Main.kt:95-97`).

  — **Recommendation**: a file is deleted only after `Written`, or after an error that the sender has received and shown. Everything else stays and is visible in the app. Add a story for that (see C1 for
  a surface that exists). Add the missing result, list for each reason who tells the person, and let `--capture-text` report it with an exit code. `design/ux.md` D4 and D5 propose the answers for
  the first two; D5 keeps the text on disk, which contradicts Story 1.3's "no copy of the text stays on disk". Pick one.
- [ ] **B3. Text from a page can still freeze the app at every start** (Story 2.1; ran). The story is called "no input makes the parser hang", but tests unclosed emphasis only. With the tried
  emphasis fix in place, one line of 10,000 `[` takes 1.1 s, 20,000 takes 4.5 s, 40,000 takes 19 s, and 100,000 `[`, `<` or `![` takes over 60 s. The formatter lets these lines through: a saved selection of
  20,000 `<` took 5.4 s just to read the page. The limit is 100,000 characters, and a page can change what is selected. Today's journal then hangs until the file is edited by hand.
  — **Recommendation**: cap one stored line in `WebClipFormatter` (about 2,000 characters, then a new `> ` line), and add an acceptance criterion with a time limit for the longest allowed
  selection made of each opener (`[`, `![`, `<`, `*`, `==`, `~~`) through the page parser. Making the parser linear can follow separately.

## Concerns
- [ ] **C1. The rewrite is half needed, and it builds a third queue beside one that exists** (Stories 1.1, 1.2, 1.4; read). One writer with `id::` (1.1) is needed: every save would inherit the loss of notes. With it, a
  replay already answers `AlreadyPresent` (`research/architecture.md`, ran), so "exactly once" doesn't need the folder-first rewrite (1.2). Moving the command-line modes (1.4) isn't asked for. Meanwhile the app
  already has a durable queue for refused captures, `ShareInbox`, with retries, a start notice, a badge and a panel with Copy text, Discard and Retry (`capture/InboxFallbackAppender.kt`,
  `ui/components/ShareInboxPanel.kt`, used on desktop through `Main.kt`). The plan goes round it on purpose ("the non-queuing route"), and ADR-002 doesn't list it as an alternative.
  — **Recommendation**: send the open graph through the router, hand what can't be written now to `ShareInbox`, and answer `written` or `queued` from `AppendOutcome.Queued`, which already tells them apart. That also gives B2 its
  surface. Keep the lock for two instances. If folder-first stays, say in ADR-002 why this is not enough. Either way, ship the shared code (parser, writer, queue) as its own pull request
  before the extension: it reaches phones, and "revert the pull request" would otherwise take the parser fix and the extension away together. Drop 1.4 except `headless` and the stdout options.
- [ ] **C2. The link rule is at the wrong place** (Story 2.2; ran). The formatter is to remove links with other schemes, and its example has one form. These also become links today: `<smb://host/share>`, `<file:///etc/passwd>`,
  `[x](//host/share)`, `[x](/etc/passwd)`, `![x](file:///etc/passwd)` (an image opens on click too, `BlockViewer.kt:253`). `BlockViewer.kt:79` and `TableBlock.kt:114` open any address; `InlineTableBlock.kt:192` already checks.
  — **Recommendation**: use the rule of `isSafeCellUrl` where links are opened, which also covers Android shares, imports and old notes. Let images of the graph itself still open. A
  person's own `file:` links would stop opening, so ask the owner or show the address and ask before opening. Keep the formatter's cleaning as a second layer and test all five forms.
- [ ] **C3. `[[Page]]` and `#tag` in a stranger's text stay live, and the reason given is not true** (Story 2.2; ran). The plan says "Requirement 7 says so". Requirement 7 doesn't mention page links or tags, and the third metric says
  no page can add anything to the notes. Saving "see [[Secret Page]] and #230" creates both references. The title rule removes `#` for exactly this reason (`WebClip.kt`, comment on `linkLabel`), and
  `research/features.md` G5 recommended the opposite. — **Recommendation**: neutralise both in quoted text, or ask the owner and write the answer into requirement 7.
- [ ] **C4. `plan.md` contradicts requirement 1 on the toolbar button** (Story 3.2; read). "The toolbar button saves the page" became "the selection if there is one". With text selected the menu offers only the
  selection, so nothing could save the page. On a Mac a right-click selects a word (`research/stack.md`, defect 3), so it happens without a selection of one's own. — **Recommendation**: take over `design/ux.md` D1 (button: page, shortcut: selection
  first) and put D2 to D8 into the stories too. Implementers read the criteria in `plan.md`.
- [ ] **C5. Updating SteleKit breaks or ages the connection** (Story 3.3; read). The AppImage has its version in the file name (`.github/workflows/release.yml:501`), and its own path is what gets registered (`installedLauncher`), so a
  new download leaves Chrome with a missing or an old program. The unpacked extension never updates either. The plan offers `status`, which nobody runs before the failure. — **Recommendation**: at start, if this
  user's host file exists and names a program that is gone, the app writes its own path and refreshes the unpacked files. It stays opt-in, because nothing is written when no registration exists. Not for dev builds.
- [ ] **C6. With notices off, a failed save can be silent** (Story 3.1, scope item 8; the unpinned button is inferred). The plan says the badge confirms a save "with system notices off". Chrome shows a new extension's badge only after the button is pinned, and no step
  in `plan.md` says to pin it. — **Recommendation**: make pinning a step of `install` and the help page (the printed steps in `design/ux.md` section 5 lack it too). When `getPermissionLevel` says denied or `create` fails, open `help.html` with the
  error for a failure. System-wide "do not disturb" can't be seen from the extension: write that down as a known limit.
- [ ] **C7. The day of the save is a decision the owner hasn't been asked about** (Story 1.1, ADR-002; read). Scope item 3 says "today's journal". `research/architecture.md` says the owner should choose; "Unresolved Questions" doesn't list it. Something
  saved on Friday and added on Monday goes into Friday's page, with nothing on Monday to show it. The day is also worked out in the time zone of the *drain* (`OffGraphCapture.journalDateFor`), so a flight between save and drain can move it.
  — **Recommendation**: add the question, keep the day of the save as the default, take the local date from the save (`capturedAt` with its offset), name the date in the queued notice when it isn't today, and show one line in the app when queued saves were added.
- [ ] **C8. The folder lock and the socket have no rule for when they fail** (Story 1.2; inferred). On a network home a file lock can be refused or hang, and two computers can share one `~/.stelekit`. A probe from the second computer finds no listener
  behind the first one's socket file and would take it over. Inside one process, Java throws `OverlappingFileLockException` instead of waiting, so a nudge during a poll would fail. — **Recommendation**: a mutex in the process plus `tryLock`. If locking
  isn't supported, drain anyway and log it once (`id::` still guards the same graph). Put the socket in the per-user runtime folder when there is one. Write down that a home shared by two running computers isn't supported.
- [ ] **C9. "No answer" is missing from the results** (Story 1.3; read). The host waits 5 s (`BrowserHost.kt:46`), and the router may wait for a graph lock or a slow disk. The write can finish after the host gave up, and the poll can take the file before the nudge.
  — **Recommendation**: define it. After a timeout, or for an unknown id, the host checks the file: gone means written, there means queued. Add both as tests, and give the host one overall deadline.
- [ ] **C10. The next steps need two small things now** (ADR-001; read). (a) Both readers use strict JSON, and an unknown field turns a queued save into `.failed`, which nothing reads (`PendingCapturePoller.kt`, `research/pitfalls.md` D7). The version that ships
  now is the "old app" of the next step, so it must already ignore unknown fields; no task says so. (b) The Web Store version will have another id, but `EXTENSION_ID` is one constant in the host file and the origin check (`BrowserConnection.kt:19,64`,
  `BrowserHost.kt:72`). Story 4.1 corrects only the document. — **Recommendation**: add both to Stories 1.2 and 1.3. Each is a few lines.
- [ ] **C11. Nothing tests the real program as a host** (all phases; read). `scripts/ci/smoke-desktop-app.sh` runs `sketch` and a window. One line on stdout breaks every reply (`research/stack.md`, defect 2), and the AppImage script and the 1 s target have no check at all.
  — **Recommendation**: in the smoke test, with an empty home folder, send one framed message to the packaged launcher, then check that stdout is exactly one frame that says `queued`, that one file exists, and print the time it took.

## Minors
- Saving the same page again after the first save ended adds a second bullet. That fits a journal, but write it down; there is also no undo, unlike Android sharing.
- A page can swap or hide text in a selection just before the save. Nothing acts in the notes once B3, C2 and C3 are done, but the notice shows only a title. Show the number of characters too.
- The notice puts words chosen by the page (its title) under SteleKit's name, also on a lock screen. Put it after the app's own sentence, as `design/ux.md` does for queued saves.
- "Two clicks" is three where two entries match (linked image, selected link). Correct the metric.
- `validation.md` is named in Story 4.1 and doesn't exist yet. Every blocker above needs a test there.
- A queue file left as `.json.tmp` after a full disk or a crash keeps the text and is never removed.
- Challenged and kept: **native messaging**. It needs no open port or token, works while SteleKit is closed, and the app's MCP feature already has the same shape (a small stdio program and a Unix socket, `mcp/McpLauncherMain.kt`). Article text
  fits Chrome's 64 MiB; the host's own 1 MiB cap (`BrowserHost.kt:43`) and the text-only queue file are what images will have to change. Its real price is the install step per browser (C5). #230 expected to use #232's API; ADR-001 should say that this departs from it.
- Challenged and kept: **the journal** for links and selections. It matches the hotkey popup and Android sharing. It won't suit whole articles: import from an address already makes a page with `source::` (`ui/screens/ImportViewModel.kt`). Decide that with the article step, not now.
- Challenged and kept: **a web page can't start a save**. There is no content script and no message listener, and Chrome refused a second extension (ADR-001, Evidence). What is left is what the page can put into the text (B3, C2, C3).
