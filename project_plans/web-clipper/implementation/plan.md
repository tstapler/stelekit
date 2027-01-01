# Implementation Plan: web-clipper

**Feature**: save a page, a link or selected text from Chrome's right-click menu to today's journal
**Date**: 2027-01-01
**Status**: Ready for review
**ADRs**: ADR-001 (native messaging, built), ADR-002 (one write path for captures from other programs, new)

A first version is in #876. This plan keeps its boundary (menu, native messaging, formatting inside the app) and replaces
what the research showed to be wrong: how a capture reaches the journal, what the notices claim, and how every surface
looks and reads. Status per story: **built**, **change**, **new**.

---

## Approaches considered

1. **Patch the built path**: keep "database first, render the whole page", add `id::` and a few checks. Smallest change, but
   keeps two writers with different rules, which is where the data loss comes from.
2. **One route, folder first** (chosen): every capture from another program is a file in `pending-captures`, and one
   drainer writes it through the `TargetWriterRouter` that shares already use. One path to reason about; costs a rewrite of the
   listener and the poller.
3. **Write the journal file from the host**: no app needed. Breaks "never write markdown of the active graph behind
   `GraphWriter`" and would fight the editor.

## Domain Glossary

| Term | Definition | Notes |
|---|---|---|
| `WebClip` | What the extension sends: kind, address, title, text | Raw, untrusted |
| `WebClipFormatter` | Turns a `WebClip` into the markdown of one block | Pure, in `commonMain` |
| `PendingCaptureFile` | One capture from another program, on disk until it is in the notes | Exists; `captureId` is a UUIDv7 and becomes the block's `id::` |
| `PendingCaptureDrain` | The one place that turns a `PendingCaptureFile` into a journal block | New; replaces the write half of listener and poller |
| `DrainResult` | `Written(graphName?)`, `Waiting(reason)` or `Refused(reason)` | Sealed; what the socket answers |
| `WaitReason` | `NotReady`, `PageBusy`, `UnreadDiskChange`, `OtherInstance` | Goes away by itself |
| `RefuseReason` | `EncryptedGraph`, `NoGraph`, `Unwritable` | Needs the user |
| nudge | The socket message "drain this id now" | Carries no text |
| `BrowserClipReply` | What the host answers the extension: `written`, `queued` or an error, plus graph name and reason | |
| unread disk change | A block that is in the page's file and not in the database | The case that lost notes |

## Pattern Decisions

| Component | Pattern | Source | Alternative rejected | Reason |
|---|---|---|---|---|
| Extension to app | Adapter: native messaging host | GoF | Local HTTP port, custom link | ADR-001 |
| Delivery | Write-ahead queue with an idempotent consumer | Outbox | Payload over a socket, file as fallback | A lost reply or crash then needs no second path |
| Writer choice | The existing `TargetWriterRouter` | PoEAA Service Layer | A second writer for the open graph | "One router, one lock" (CLAUDE.md) |
| `DrainResult` | Sealed interface | Type-driven design | Boolean `isSafe` | The boolean is what made "queued" read as "saved" |
| One drainer per machine | OS file lock on the folder | n/a | Renaming files to claim them | The system frees the lock after a crash; a renamed file would be stuck |
| Journal day | Derived from `captureId` | n/a | Day of the drain | A replay after midnight finds its own block; same rule as other graphs |
| Notices | One function per result, in `lib/clip.js` | n/a | Text from the app | Chrome shows them even if the app never answered |

## Tech Debt Disposition

| Area | Existing issue | Disposition | Justification |
|---|---|---|---|
| `JournalAppender`, `CaptureWriter` for captures from other programs | Renders the page from the database over the file; no `id::` | **Refactor-first** (Story 1.1) | Every save from Chrome would inherit the loss |
| The same path for the hotkey popup and Android sharing into the open graph | Same defect | **Not touched here**; its own fix, raised with the owner | It ships to phones and needs the editor's post-save edits; a separate change keeps both reviewable |
| `desktop/Main.kt` | Four command-line modes in `main()` | **Isolate via seam** (Story 1.4) | The next mode then costs one line |
| `GraphWriter.kt` (852 lines) | Hotspot | **Isolate via seam** | The unread-change check goes in `ActiveTargetWriter`, not here |
| `InlineParser` | Exponential on unclosed emphasis | **Refactor-first** (Story 2.1) | A web page can choose the text |
| `CaptureSocketListener`, `PendingCapturePoller` | No owner check on the socket, endless log lines | **Refactor-first** (Story 1.2) | They are rewritten by the chosen approach anyway |

## Migration Plan

- No schema change. `PendingCaptureFile` keeps its format, and old files are drained as before.
- New host with an older running app: the nudge is not JSON, the old app answers `ERR`, its poller drains the file within 5 s.
- Older `--capture-text` with a newer app: its JSON payload is refused, it falls back to a file, which is drained.
- Rollback: revert the pull request. Files still waiting are in the old format.

## Observability Plan

- **Logs**: one line per drained capture (`capture.drain id=… graph=… result=…`), and one line per waiting capture when its
  reason changes, not every 5 s. The host appends failures to `~/.stelekit/logs/browser-host.log`. No log line holds the
  page's title, address or text, and exception messages that could hold them are not logged.
- **Metrics, alerts**: none; a desktop app without telemetry.

## Risk Control

- **Feature flag**: not gated. Nothing is registered until `browser-extension install` runs; `remove` undoes it.
- **Shared code that ships to everyone**: `InlineParser` (output compared with the old one on random input and on real
  pages) and the unread-change check in `ActiveTargetWriter` (also used by shares and page copies: they get a retry instead
  of a loss).
- **Rollback**: revert.

## Unresolved Questions

- [ ] Look of every surface — blocks the merge, not the code — owner: the owner, from renders (Story 3.5).
- [ ] How a saved selection looks: link plus `> ` lines, or the whole bullet as a quote — the second needs the separate
  quote-bullet fix first — owner: the owner.
- [ ] Journal or a page of its own — built on the journal — owner: the owner.

## Dependency Visualization

```
1.1 route + unread-change check ──► 1.2 drain, lock, nudge ──► 1.3 honest results to host ──► 3.1 notices, badge ──► 3.5 renders
1.4 modes seam (independent)          2.1 parser (independent)  2.2 formatter (independent)
3.2 shortcut and button (independent) 3.3 install, help, CLI (after 1.3) 3.4 icon (independent) ─────────────────────► 3.5
4.1 docs, ADRs (last) ──► verify
```

---

## Phase 1: a save reaches the journal exactly once

### Epic 1.1: one write path

#### Story 1.1: captures go through the router — change
**As a** note keeper, **I want** a save to add one bullet and change nothing else, **so that** nothing I wrote elsewhere is lost.
**Acceptance Criteria**:
- Lines that only the file has are never erased.
  - *Given* today's journal holds "- from my phone" on disk that the app has not read, *When* a capture is drained, *Then* the
    result is `Waiting(UnreadDiskChange)`, the file is unchanged, and after the app has read the file the next drain adds the capture below it.
- The same capture is never there twice.
  - *Given* capture `0192…` was written and the journal was read again from disk, *When* the same file is drained again, *Then*
    the journal still has one block `0192…` and the pending file is gone.
- A day's journal that exists on disk but not in the database is not replaced.
  - *Given* `journals/2027_01_02.md` with two bullets and no page row, *When* a capture for that day is drained, *Then* the result is
    `Waiting(UnreadDiskChange)` and both bullets are still there.
- The editor's next save of the journal is not refused.
  - *Given* the journal is open in the editor, *When* a capture is written and the user then types in another bullet, *Then* both are saved and no
    conflict is shown.
- A capture saved at 23:59 and drained the next morning is in the journal of the day it was saved.
**Files**: `kmp/src/commonMain/.../merge/ActiveTargetWriter.kt`, `.../merge/UnreadDiskChange.kt` (new), `.../capture/ShareCaptureServices.kt`,
`kmp/src/jvmMain/.../capture/PendingCaptureDrain.kt` (new, replaces `ExternalCaptureWriter.kt`)

##### Task 1.1a: unread-change check (S)
- `UnreadDiskChange.find(fileText, databaseBlocks, page)`: parse the file and parse what the database would render, with the same
  parser, and report the first block that only the file has. Comparing two parses, not text with database rows, keeps parser quirks out.
- `ActiveTargetWriter.write` calls it before any change and returns `Retryable(UnreadDiskChange)`.
##### Task 1.1b: drain through the non-queuing route (S)
- `ShareCaptureServices` exposes the `RouterOffGraphRoute` it already builds for the inbox drain. `PendingCaptureDrain` resolves the target graph
  (Settings, else the open one) and calls it for every graph, the open one included. The pending folder stays the only queue for these captures.
- An open encrypted graph is refused before the route, as today: the plain writer would put plain text in it.

#### Story 1.2: one drainer, nudged — change
**As a** user with two SteleKit windows or a dev build, **I want** a save to land once, in my real notes.
**Acceptance Criteria**:
- *Given* two running instances with different graphs open, *When* one file is queued, *Then* exactly one graph has the block.
- *Given* an instance already listens, *When* a second one starts and stops, *Then* the first one still answers nudges.
- *Given* a dev build started with `stelekit.devDataDir`, *When* it polls, *Then* it uses its own folder and socket.
- *Given* the app is killed while it holds the folder lock, *When* it starts again, *Then* the capture is drained.
- *Given* a capture that has to wait, *When* 100 polls pass with the same reason, *Then* the log has one line about it.
**Files**: `kmp/src/jvmMain/.../capture/{CaptureSocketListener,CaptureSocketClient,PendingCapturePoller,PendingCapturesDirectory,CaptureSocketPath}.kt`

##### Task 1.2a: lock, drain one, drain all (S)
##### Task 1.2b: socket as nudge; probe before taking over a socket file; delete only an own socket (S)

#### Story 1.3: results that are true — change
**As a** reader, **I want** the notice to say what happened.
**Acceptance Criteria**:
- *Given* the capture graph "Work" is not the open one and its folder can't be written, *When* a page is saved, *Then* the host answers `queued`, not `written`.
- *Given* an open encrypted graph, *When* a page is saved, *Then* the host answers an error that says so, and no copy of the text stays on disk.
- *Given* two graphs, *When* a page is saved, *Then* the reply names the graph it is in.
- *Given* SteleKit is closed, *When* a page is saved, *Then* the reply is `queued`.
**Files**: `kmp/src/jvmMain/.../browser/BrowserHost.kt`, `kmp/src/jvmMain/.../capture/HeadlessCapture.kt` (moved from `desktop/CaptureCliArgs.kt`)

##### Task 1.3a: host writes the file, nudges, maps `DrainResult`; removes the file on `Refused` (S)
##### Task 1.3b: failures go to `browser-host.log`; any exception still gets an answer; an older or newer extension gets the right advice; an oversized selection is called that (S)

#### Story 1.4: command-line modes out of `main()` — change
- `desktop/HeadlessModes.kt`: `runHeadlessMode(args): Int?` for `sketch`, the browser host, `browser-extension` and `--capture-text`;
  `java.awt.headless` set for all. `desktop/CaptureSurfaces.kt` holds the class and its `remember` function.
- *Given* `main(["--capture-text", "x"])`, *When* it runs, *Then* no window, log file or OpenTelemetry start happens.
- `package-desktop.sh`: JVM warnings go to stderr, because they would corrupt the reply on stdout. (XS)

## Phase 2: text from a page stays text

#### Story 2.1: no input makes the parser hang — change
- *Given* a title of 290 characters of unclosed emphasis, *When* it is parsed, *Then* it takes under 100 ms.
- *Given* 200,000 random inputs, *When* parsed by the old and the new parser, *Then* the results are the same.
**Files**: `kmp/src/commonMain/.../parsing/InlineParser.kt`, `kmp/src/commonTest/.../parsing/InlineParserTest.kt` (S)

#### Story 2.2: formatter — change
- A link in selected text with a scheme other than `http`, `https` or `mailto` doesn't open anything.
  - *Given* a selection "[invoice](file:///etc/passwd)", *When* it is saved, *Then* the journal shows that text and no link.
- Indentation of selected code is kept; a cut title doesn't split an emoji; a page without a title is labelled with its address without
  the query; tracking parameters are also removed from links inside title and text.
- `[[Page]]` and `#tag` in selected text stay live, as in a paste or an Android share. Requirement 7 says so.
**Files**: `kmp/src/commonMain/.../capture/WebClip.kt` and its test (S)

## Phase 3: every surface fits the app's standards

#### Story 3.1: notices and badge — change (see design/ux.md)
- Three results, in the app's own words, with the page's title as the second line.
  - *Given* one graph, *When* a page is saved, *Then* the notice reads "Saved to today's journal"; with several graphs "Saved to Work's journal".
  - *Given* SteleKit is closed, *Then* it reads "Queued for SteleKit" and says that the page is added to today's journal when SteleKit next opens.
  - *Given* the host is missing, *Then* it reads "Couldn't save to SteleKit", stays until dismissed, and a click opens the help page.
- The toolbar button shows the same result as a badge, so a save is confirmed with system notices off.
- A notice that fails to show never turns a save into a failure.
- A second click on the same thing while it is being saved does nothing.
**Files**: `browser-extension/background.js`, `lib/clip.js`, `tests/clip.test.js` (S)

#### Story 3.2: button and shortcut — change
- The toolbar button and `Alt+Shift+S` save the selection if there is one, else the page. Chrome lists the shortcut under
  `chrome://extensions/shortcuts`, where it can be changed.
- On a page the extension may not read (Chrome's own pages), the notice says so at once.
- A PDF tab saves the PDF's address.
**Files**: `browser-extension/manifest.json`, `background.js`, `lib/clip.js` (XS)

#### Story 3.3: install, help page, command output — change
- `browser-extension/help.html`: what the extension does, the install command with a Copy button, what to check when it fails. Light and dark, AA
  contrast, usable at 200% and by keyboard.
- `install` says: Developer mode has to stay on; how to paste the folder's path; try it. `status` says when a registered program is gone. `remove` deletes
  the unpacked copy. `--help` ends with 0. Lines fit 80 columns. Files are readable by the owner only.
- A Flatpak or Snap browser is named as not supported. Folders for Chrome's beta, dev and canary builds, and the right macOS folder for Chrome for Testing.
**Files**: `browser-extension/help.{html,css,js}`, `kmp/src/jvmMain/.../browser/{BrowserConnection,BrowserExtensionCli}.kt` (S)

#### Story 3.4: icon at 16 px — change
- *Given* the 16 px icon on Chrome's light and dark menus, *When* seen at 100%, *Then* three slabs are recognisable. Drawn from one SVG with the brand palette. (XS)

#### Story 3.5: renders for the owner — new
- One picture per surface, light and dark where colour matters, from a real Chrome and the real app; anything drawn is labelled as drawn. The answer and its date go in `design/ux.md`.

## Phase 4: documents

#### Story 4.1
- ADR-001 corrected (extension id in the store, Firefox's work, why not #232's API first, AppImage); ADR-002 written; `docs/install.md`, `README.md`,
  `browser-extension/README.md`; `validation.md` matches the tests that exist. (XS)

---

## Effort estimate

| Story | Class | Raw tokens (inferred) |
|---|---|---|
| 1.1 to 1.4 | S + S + S + S + S + XS | ~250k |
| 2.1, 2.2 | S + S | ~90k |
| 3.1 to 3.5 | S + XS + S + XS + S | ~200k |
| 4.1 | XS | ~30k |

Verification multiplier ×1.7. With an output share of about 12%, about 1M CU. Critical path: 1.1, 1.2, 1.3, 3.1, 3.5, verify. Overrun checkpoint:
25% over. Wall-clock blockers: macOS runners (CI), the owner's approval of the look, the owner's yes to merge.
