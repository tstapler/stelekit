# Implementation Plan: web-clipper

**Feature**: save a page, a link or selected text from Chrome's right-click menu to today's journal
**Date**: 2027-01-01
**Status**: Built; waits for the look of every surface and the merge
**ADRs**: ADR-001 (native messaging, built), ADR-002 (one write path for captures from other programs, new)

A first version is in #876. This plan keeps its boundary (menu, native messaging, formatting inside the app) and replaces
what the research showed to be wrong: how a capture reaches the journal, what the notices claim, and how every surface
looks and reads. Status per story: **built**, **change**, **new**.

---

## Approaches considered

1. **Send captures for the open graph through `TargetWriterRouter`**, as shares into other graphs go. First choice; rejected by the reviews. Its writer
   refuses a whole page when any old bullet reads back differently (a quote, `---`, a numbered list), so one such bullet would block every save
   of that day, and the check against unread disk changes would never clear for ordinary headings.
2. **Write the way the editor writes, once the app has read the file** (chosen): take the editor's own `GraphWriter` and file tracking, and wait until the app's own
   watcher has read the journal if it changed on disk, then add the bullet. Nothing new to refuse, no second opinion about the page's content, no second reader.
3. **Write the file from the host**: breaks "never write markdown of the active graph behind `GraphWriter`" and would fight the editor.
4. **Put the file first and use the socket only to wake the app**: nicer, but not needed once a repeat is harmless. Left out as scope drift.

## Domain Glossary

| Term | Definition | Notes |
|---|---|---|
| `WebClip` | What the extension sends: kind, address, title, text | Raw, untrusted |
| `WebClipFormatter` | Turns a `WebClip` into the markdown of one block | Pure, in `commonMain` |
| `PendingCaptureFile` | One capture from another program, as JSON: on the socket, or on disk until it is in the notes | Exists; `captureId` is a UUIDv7 |
| `ExternalCaptureWriter` | The one place that turns a `PendingCaptureFile` into a journal bullet | Built; its insides change |
| `ActiveWriteBinding` | The open graph's editor-side objects: writer, dirty check, and now its loader and repositories | Exists, two fields added |
| `OpenGraphCaptureWriter` | Adds one capture to a journal of the open graph, as the editor would | New |
| `CaptureDelivery` | `Written`, `Waiting(reason)` or `Refused(reason)`, each with the graph's name if there are several | Sealed; also the socket's answer |
| `WaitReason` | `NOT_RUNNING`, `NOT_READY`, `PAGE_BUSY`, `UNREAD_DISK_CHANGE`, `NEEDS_OPEN_GRAPH`, `FOLDER_UNAVAILABLE`, `WRITE_FAILED` | The capture waits as a file in the waiting folder |
| `RefuseReason` | `ENCRYPTED_GRAPH`, `NO_GRAPH` | Needs the user |
| `BrowserClipReply` | What the host answers the extension: `written`, `queued` or an error, plus graph name and reason | |
| unread disk change | The page's file holds something the app has not read into the database | The case that lost notes |

## Pattern Decisions

| Component | Pattern | Source | Alternative rejected | Reason |
|---|---|---|---|---|
| Extension to app | Adapter: native messaging host | GoF | Local HTTP port, custom link | ADR-001 |
| Delivery | Socket, else file, with an idempotent consumer | Outbox | File first, socket as a wake-up | A repeat is harmless with `id::`, so the second route costs nothing |
| Writer for the open graph | The editor's `GraphWriter` through `ActiveWriteHooks` | Seam that shares already use | A private `GraphWriter`; the router's page writer | The private one is invisible to the file tracking; the router's refuses pages (approach 1) |
| `CaptureDelivery` | Sealed interface | Type-driven design | Boolean `isSafe` | The boolean is what made "queued" read as "saved" |
| One consumer at a time | A mutex in the app, plus an OS file lock between programs | n/a | Renaming files to claim them | The system frees the lock after a crash; a renamed file would be stuck |
| Journal day | From `captureId` (`OffGraphCapture.journalDateFor`) | n/a | Day of the drain | A repeat after midnight finds its own bullet; same rule as other graphs |
| Notices | One function per result, in `lib/clip.js` | n/a | Text from the app | Chrome shows them even if the app never answered |

## Tech Debt Disposition

| Area | Existing issue | Disposition | Justification |
|---|---|---|---|
| `CaptureWriter` for captures from other programs | Renders the page from the database over the file through a private writer; no `id::` | **Refactor-first** (Story 1.1) | Every save from Chrome would inherit the loss |
| The same path for the hotkey popup and Android sharing into the open graph | Same defect | **Not touched here**; its own fix, raised with the owner | It ships to phones and needs the editor's post-save edits; a separate change keeps both reviewable |
| `desktop/Main.kt` | Busy composition root | **Extend as-is** | Two lines for the new modes; moving the modes out was judged scope drift |
| `GraphWriter.kt` (852 lines) | Hotspot | **Isolate via seam** | Reached through `ActiveWriteBinding`, not changed |
| `InlineParser` | Exponential on unclosed emphasis | **Refactor-first** (Story 2.1) | A web page can choose the text |
| `CaptureSocketListener`, `PendingCapturePoller` | No owner check on the socket, endless log lines, no lock | **Refactor-first** (Story 1.2) | Small fixes in place |
| `createTargetWriterRouter` | Never says which graphs are encrypted, so an Android share could write plain text into a closed encrypted graph | **Not touched here**; raised with the owner | Captures refuse encrypted graphs before they reach it |
| Saving a page | The app's save doesn't return every quote, `---`, heading level and list number as it was typed | **Not touched here**; its own work on reading and saving | A capture adds nothing to it, and a test holds that |

## Migration Plan

- No schema change. `PendingCaptureFile` keeps its format; readers ignore unknown fields from now on, so a later field can't strand a file.
- The socket answer grows from `OK` or `ERR` to one line of JSON. A new host with an older running app understands `OK` and treats anything else as "not
  delivered"; an older `--capture-text` with a newer app does the same, writes a file, and the app finds the bullet already there.
- Rollback: revert the pull request. Files still waiting are in the old format.

## Observability Plan

- **Logs**: one line per capture with its result, and for a waiting one a line only when the reason changes, not every 5 s. The host appends failures to `~/.stelekit/logs/browser-host.log`. No log line holds the
  page's title, address or text, and exception messages that could hold them are not logged.
- **Metrics, alerts**: none; a desktop app without telemetry.

## Risk Control

- **Feature flag**: not gated. Nothing is registered until `browser-extension install` runs; `remove` undoes it.
- **Shared code that ships to everyone**: `InlineParser` (same output as the old one on 400,000 random inputs). The hotkey popup, Android sharing and page copies keep their code paths.
- **Rollback**: revert.

## Unresolved Questions

- [ ] Look of every surface — blocks the merge, not the code — owner: the owner, from renders (Story 3.5).
- [ ] How a saved selection looks: link plus `> ` lines, or the whole bullet as a quote (recommended in `design/ux.md`). The second needs the
  separate quote-bullet fix first, so the first ships now — owner: the owner.
- [ ] Journal or a page of its own — built on the journal — owner: the owner.

Settled without asking, because they follow what the app already does: a late save belongs to the day it was made (as in other graphs); page links
and tags in selected text stay live (as in a paste or an Android share).

## Dependency Visualization

```
1.1 write path ──► 1.2 lock, socket, folder ──► 1.3 results to host and app ──► 3.1 notices, badge ──► 3.5 renders
2.1 parser (independent)   2.2 formatter (independent)   3.2 button, shortcut (independent)   3.4 icon (independent)
3.3 install, help, command line (after 1.3) ──────────────────────────────────────────────────────► 3.5
4.1 package smoke test, documents (last) ──► verify
```

---

## Phase 1: a save reaches the journal exactly once

### Epic 1.1: one write path

#### Story 1.1: captures are written the way the editor writes — change
**As a** note keeper, **I want** a save to add one bullet and do nothing else that an edit in the app wouldn't, **so that** nothing I wrote elsewhere is lost.
**Acceptance Criteria**:
- Lines that only the file has are never erased.
  - *Given* today's journal has "- from my phone" on disk and the app has not read it, *When* a capture arrives, *Then* it waits, the app reads the file as always, and the
    journal ends up with "- from my phone" and, below it, the capture.
- A day's journal that exists on disk but not in the database keeps its bullets, in the file it has (`2027-01-02.md` or `2027_01_02.md`).
- The same capture is never there twice.
  - *Given* capture `0192…` was written and the journal was read again from disk, *When* the same capture arrives again, *Then* the journal still has one bullet with
    `id:: 0192…`, and an edit the user made to it is kept.
- The editor's next save of the journal is not refused.
  - *Given* the journal is open, *When* a capture is written and the user then types in another bullet, *Then* both are saved and no conflict is shown.
- Ordinary pages are never refused.
  - *Given* a journal with a quote bullet, `---`, a numbered list, a heading and a table, *When* a capture arrives, *Then* it is added.
- If the app stops between the database row and the file, the next start ends with the bullet in the file, once.
- Unsaved typing in the journal is not overwritten: the capture waits until it is saved.
- An encrypted graph never gets a plain-text file, open or closed.
- A capture saved at 23:59 and added the next morning is in the journal of the day it was saved.
**Files**: `kmp/src/jvmMain/.../capture/ExternalCaptureWriter.kt`, `kmp/src/commonMain/.../capture/{ActiveWriteHooks,CaptureWriter,JournalAppender,ShareCaptureServices}.kt`,
`.../repository/JournalService.kt`, `.../ui/App.kt` (registers the binding)

##### Task 1.1a: `OpenGraphCaptureWriter`, in the order that ADR-002 gives (S)
##### Task 1.1b: `JournalService.ensureJournal(date)`; `GraphLoader.isDatabaseCurrent`, which only reads; `ShareCaptureServices.directRoute` (XS)

#### Story 1.2: one consumer — change
**As a** user with two SteleKit windows or a dev build, **I want** a save to land once, in my real notes.
**Acceptance Criteria**:
- *Given* two running instances with different graphs open, *When* one file is queued, *Then* exactly one graph has the bullet.
- *Given* an instance already listens, *When* a second one starts and stops, *Then* the first one still answers.
- *Given* a dev build started with `stelekit.devDataDir`, *When* it polls, *Then* it uses its own folder and socket.
- *Given* a file system that refuses locks, *When* a file is queued, *Then* it is still added, and the log says once that there is no lock.
- *Given* a capture that has to wait, *When* 100 polls pass with the same reason, *Then* the log has one line about it. No log line holds captured text.
**Files**: `kmp/src/jvmMain/.../capture/{CaptureSocketListener,PendingCapturePoller,PendingCapturesDirectory,CaptureSocketPath}.kt` (S)
- The lock is a file of its own in the folder, taken with `tryLock` inside the app's mutex, around reading, writing and deleting one file; a file that is gone by then was handled.
- The socket takes up to 1 MiB, so the longest selection fits.

#### Story 1.3: results that are true — change
**As a** reader, **I want** the notice to say what happened.
**Acceptance Criteria**:
- *Given* the capture graph "Work" is not open and its folder can't be written now, *When* a page is saved, *Then* the host answers `queued` with "Work", and the save waits in the waiting folder.
- *Given* an encrypted graph, *When* a page is saved, *Then* the host answers an error that says so, and no copy of the text is on disk.
- *Given* two graphs, *When* a page is saved, *Then* the reply names the graph it is in. With one graph it names none.
- *Given* SteleKit is closed, *When* a page is saved, *Then* the reply is `queued`, and says so.
- *Given* a queued save that is refused at the next start, *Then* the file stays and the app shows one notice that says what to do; after that is done the save is added.
**Files**: `kmp/src/jvmMain/.../browser/BrowserHost.kt`, `.../capture/{CaptureSocketClient,HeadlessCapture}.kt`, `.../desktop/{CaptureCliArgs,Main}.kt`

##### Task 1.3a: one JSON line as the socket's answer; `runHeadlessCapture` returns a `CaptureDelivery` and moves to `capture/` (S)
##### Task 1.3b: in-app notice for refused captures, and for ones that wait over 5 minutes, once per reason and run (XS)
##### Task 1.3c: host: failures to `browser-host.log` without the page's text; any exception still gets an answer; an older or newer extension gets the right advice; an oversized selection is
called that; JVM warnings go to stderr (`package-desktop.sh`); `java.awt.headless` (S)

## Phase 2: text from a page stays text

#### Story 2.1: no input makes the parser hang — change
- *Given* the longest allowed selection (100,000 characters) made of any one opener (`[`, `![`, `<`, `*`, `_`, `~~`, `==`, `` ` ``, `((`, `{{`, `#`, `[a](`) or the worst mix found, *When* it is parsed as a page and inline, *Then* each takes under 2 s, and a 300 character title under 100 ms.
- *Given* 200,000 random inputs, *When* parsed by the old and the new parser, *Then* the results are the same.
**Files**: `kmp/src/commonMain/.../parsing/InlineParser.kt` and its test (S)

#### Story 2.2: formatter — change
- Nothing in selected text opens or loads anything but a web address or a mail link, in every form the app reads as a link or an image.
  - *Given* a selection with "[invoice](file:///etc/passwd)", "<smb://host/share>" and "![x](https://tracker.example/p.gif)", *When* it is saved, *Then* the journal shows that text, with no link and no image.
  - Links of this kind that a person writes in their own notes are not touched.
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
- A second click on the same thing while it is being saved does nothing. No answer in 15 s gets a notice of its own; "Saving…" shows after 2 s.
**Files**: `browser-extension/background.js`, `lib/clip.js`, `tests/clip.test.js` (S)

#### Story 3.2: button and shortcut — change
- The toolbar button saves the page. `Alt+Shift+S` saves the selection if there is one, else the page. The button's own menu has `Help`. Chrome lists the shortcut under
  `chrome://extensions/shortcuts`, where it can be changed.
- On a page the extension may not read (Chrome's own pages), the notice says so at once.
- A PDF tab saves the PDF's address.
**Files**: `browser-extension/manifest.json`, `background.js`, `lib/clip.js` (XS)

#### Story 3.3: install, help page, command output — change
- Menu, button, shortcut and card have the strings in `design/ux.md`, sections 1, 2 and 6.
- `browser-extension/help.html` as in `design/ux.md`. `install` writes the command that works on this computer next to it, and the page shows that one; without it, one
  per way of installing. Light and dark, AA contrast, usable at 200% and by keyboard.
- Updates: at each start the app connects a browser again whose program is gone (an AppImage has its version in its name). It does nothing if no browser was ever connected, and nothing in a
  development copy. It leaves the unpacked extension alone: Chrome reads those files only on a reload, so a half-new copy would be the result.
- `install` says: Developer mode has to stay on; how to paste the folder's path; try it. The help page says how to pin the button. `status` says when a registered program is gone. `remove` deletes
  the unpacked copy. `--help` ends with 0. Lines fit 80 columns. Files are readable by the owner only.
- A Flatpak or Snap browser is named as not supported. Folders for Chrome's beta, dev and canary builds, and the right macOS folder for Chrome for Testing.
**Files**: `browser-extension/help.{html,css,js}`, `kmp/src/jvmMain/.../browser/{BrowserConnection,BrowserExtensionCli}.kt` (S)

#### Story 3.4: icon at 16 px — change
- *Given* the 16 px icon on Chrome's light and dark menus, *When* seen at 100%, *Then* three slabs are recognisable. Drawn from one SVG with the brand palette. (XS)

#### Story 3.5: renders for the owner — new
- One picture per surface, light and dark where colour matters, from a real Chrome and the real app; anything drawn is labelled as drawn. The answer and its date go in `design/ux.md`.

## Phase 4: documents

#### Story 4.1
- `scripts/ci/smoke-desktop-app.sh` also starts the packaged program as Chrome does, sends one message and checks the reply byte for byte. (XS)
- ADR-001 corrected (extension id in the store, Firefox's work, why not #232's API first, AppImage); ADR-002; `docs/install.md`, `README.md`,
  `browser-extension/README.md`; `validation.md` matches the tests that exist. (XS)

---

## Effort estimate

| Story | Class | Raw tokens (inferred) |
|---|---|---|
| 1.1 to 1.3 | S + XS + S + S + XS + S | ~220k |
| 2.1, 2.2 | S + S | ~90k |
| 3.1 to 3.5 | S + XS + S + XS + S | ~200k |
| 4.1 | XS | ~30k |

Verification multiplier ×1.7. With an output share of about 12%, about 1M CU. Critical path: 1.1, 1.2, 1.3, 3.1, 3.5, verify. Overrun checkpoint:
25% over. Wall-clock blockers: macOS runners (CI), the owner's approval of the look, the owner's yes to merge.
