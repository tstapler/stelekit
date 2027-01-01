# Adversarial Review: web-clipper, second round

**Date**: 2027-01-01
**Verdict**: BLOCKED

Two blockers, both in the repaired write path, and both fixed by a few lines in `plan.md`. The direction is now right: one writer, `id::`, and the
editor's own file tracking. Everything else is a concern or smaller.

Judged: `requirements.md`, `plan.md`, ADR-002 and `design/ux.md` at `0d62a5c`. "Ran" means run with `jshell` against compiled classes. "Read" means traced in the
code. "Inferred" means neither. The new design isn't built, so nothing here was seen in a running app. Paths are under
`kmp/src/commonMain/kotlin/dev/stapler/stelekit/` unless they start with `jvmMain`.

## Round 1 outcomes

| Item | Outcome | Why |
|---|---|---|
| B1 quote bullet blocks the day | Resolved; a new side effect is N3 | The page-comparing writer is gone; Story 1.1 tests quotes, `---` and lists |
| B2 queued, then refused in silence | Partly | The file stays and the app shows a notice (1.3). Open: waits that never end (N4), the share queue (N2), and `--capture-text` still has no criterion for what it prints |
| B3 text that freezes the app | Resolved | Story 2.1 has a time limit for every opener at full length |
| C1 half the rewrite, a third queue | Resolved | Folder-first and the move of the modes are dropped. Not taken over, and no reason given: shared code as its own pull request |
| C2 link rule in the wrong place | Accepted, with a reason | The formatter covers every form the app reads; a person's own links stay as they are. Name the five forms from round 1 in the test |
| C3 `[[Page]]` and `#tag` stay live | Accepted, with a reason | Requirement 7 says it now: as in a paste. The owner should see it with the renders, since the plan settled it "without asking" |
| C4 toolbar button | Resolved | Button saves the page, shortcut prefers the selection |
| C5 updating SteleKit | Resolved for a program that is gone | An old AppImage that is still there keeps being started (pre-mortem 4). New risk: N9 |
| C6 silent with notices off | Mostly | Pinning is in Story 3.3, but missing from the printed steps in `design/ux.md` section 5 and its "First time" flow |
| C7 day of the save | Day accepted, with a reason; time zone still open | See N7 |
| C8 lock and socket | Resolved | Mutex, `tryLock`, "no lock" still adds. A home folder shared by two computers is not mentioned |
| C9 no answer | Still open in `plan.md` | A repeat is harmless now, but the host's answer and the words for it are not defined (N5) |
| C10 readers ignore unknown fields; extension id | First half resolved | The id is still one constant in the host; only the document is corrected |
| C11 packaged program untested | Resolved | Story 4.1 |

## Every state of a save

"Told" is what the plan and `design/ux.md` say today.

| State | What happens | Told | True? |
|---|---|---|---|
| App open, journal at rest | Written once | Saved | Yes |
| App open, unsaved typing | Waits 2 s, then the folder | Queued, "as soon as SteleKit is ready" | Yes, if the order in N1 is fixed |
| App open, journal changed on disk | Read first, then written, or up to one watcher tick later | Queued for a few seconds | Yes, but N1 part 4 |
| App open, conflict dialog on that journal | The file is read over the version the dialog still holds | Saved | The save is there, **a typed edit is at risk** (N1) |
| App starting | Folder, then added | Queued, "when you next open SteleKit" if the socket isn't there yet | The result yes, the words no (N5) |
| App closed | Folder, added at the next start | Queued | Yes, unless one of the next rows applies |
| ... and the next start finds unread conflict markers, a read-only folder or a full disk | Tried again every 5 s, for ever | Nothing after "Queued" | **No** (N4) |
| ... and the graph is encrypted | File stays, app shows a notice | Queued, then the notice | Later yes, at the click no (N6) |
| ... and there is no graph | "Not ready" for ever; added when a graph is opened | Queued | Acceptable. `NoGraph` can't be reached as written (N4) |
| App quits before or during the write | No answer, so the folder; the next start reads the file first | Queued | Yes |
| App quits after the write, before the answer | Folder; the next start finds the `id::` | Queued, although it is there | Harmless |
| No answer from the app in 5 s | Folder, replay is harmless | Not defined; today "when you next open SteleKit", while it is open | Words no (N5) |
| No answer from the host in 15 s | May be there or not | "SteleKit didn't answer. It may still be saved." | Yes |
| Open graph is encrypted | Refused, nothing on disk | Couldn't save | Yes |
| Capture graph is encrypted and not open | Goes in the share queue as plain text, and into the vault as plain text later | Queued | **No** (N2) |
| Capture graph not open, can't be written | Share queue; added when that graph is opened, by the old writer, on another day's page | Queued, "as soon as SteleKit is ready" | **No** (N2) |
| Capture graph's folder is missing, for example a drive that isn't mounted | The folder is created and the journal written there | Saved to Work's journal | **No** (N8) |
| Two instances, different graphs | One of them adds it | Saved or queued | Yes. Without a chosen capture graph it can be either graph; the reply names it |
| Two instances, one encrypted | The encrypted one shows "waiting", the other adds it 5 s later | Both | Notice is briefly wrong; harmless |
| The instance with the socket was closed, another is open | Folder, added within 5 s | "When you next open SteleKit" | Words no (N5) |
| Old version still running after an update | The old writer: no `id::`, ignores the chosen graph, can erase unread lines | "Saved to today's journal" | **Not reliably** (N10) |

## Blockers

- [ ] **N1. Reading the journal first can destroy what it should protect** (Task 1.1a; read). Four gaps in the order of work:
  1. *Typing.* The task reads the file before it asks for unsaved edits. `reloadFiles` forces the file over the database (`db/GraphLoader.kt:979`, `forceReload = true`). An edit
     that is in the database but not yet in the file (about 0.8 s after a keystroke) is reverted. "Never read in this run" makes this happen without any change on disk.
  2. *Open conflict dialog.* The dialog cancels the pending file write (`ui/StelekitViewModel.kt`, `cancelPendingDiskSave`), so the dirty check says "clean" while the person hasn't
     chosen yet. The forced read replaces their version and marks the file as applied. "Keep mine" then restores one bullet, not the others.
  3. *Conflict markers, never read before.* "Still ahead means wait" doesn't hold here. `FileRegistry.isDiskAhead` answers false for a file without a stored hash, and a refused read
     records nothing (`recordApplyOutcome`, `Refused -> Unit`). So the second look says "fine", and the page is rendered over the file with the markers. This is the start-up case.
  4. *After a good read.* `markApplied` doesn't store the new hash, so a file that changed stays "ahead" until the watcher's next tick. Every such save answers "queued", and a save that goes on anyway is
     refused by `GraphWriter`'s own check, which raises the conflict flow.

  **Recommendation**: write the order into the task: registry checks, binding, unsaved edits or open conflict (`PageBusy`), read, unsaved edits again, write. Give the loader one
  function for the read: mark the file as unapplied first (as `beginGitMerge` does), read it, store the hash it read, and return applied or refused. Put that function in `ActiveWriteBinding` instead of
  `reloadFiles`, which returns nothing. Add "conflict open for this page" to the binding's dirty check. Tests: an edit in the database but not in the file; an open dialog with two edited
  bullets; a file with markers and no stored hash.

- [ ] **N2. The share queue brings back the old writer, and plain text in an encrypted graph** (Story 1.3, ADR-002 last line of "Decision"; read). `ShareInboxDrain` delivers only
  when that graph is the open one. Then `JournalInboxAppender` calls `JournalAppender.append`, which takes the open-graph branch: `CaptureWriter`, a private writer, no `id::`, the day of the drain, right after
  the graph opened. Those are the defects Story 1.1 removes, at their worst moment.
  For an encrypted capture graph that isn't open, the new `isEncrypted` argument makes the router refuse. The refusal is turned into `Deferred`, and `InboxFallbackAppender` queues it: plain text on disk, answer
  "queued". When the graph is opened, the drain has no encryption check (`JournalAppender` leaves that "with the caller"), and its `GraphWriter` has no key. It writes a plain `.md`, or
  plain text over the day's `.md.stek`. The criteria "a closed encrypted graph never gets a plain-text file" and "no copy of the text is on disk" both fail.
  **Recommendation**: (a) In `ExternalCaptureWriter`, refuse an encrypted target from the registry before anything else, open or not. (b) Give the drain's `JournalAppender` the new open-graph write on desktop, as
  one constructor argument, so phones keep their path. (c) Make the drain refuse an encrypted graph, on every platform: with the new argument, shares reach this too.
  (d) Word the notice for what happens: "It goes in Work's journal when you next open Work." Test each from click to file.

## Concerns

- [ ] **N3. Every save can multiply quote bullets that are already there** (Story 1.1; ran). `- > one` with a second line `> two`, read and rendered three times (without the database), grows from 2 to 14 lines. The new path reads and renders, so the first save after
  each start can do one round. An edit in the app does the same today, so the story's words hold, but "add one bullet and do nothing else" doesn't, and the criterion "it is added" would pass.
  **Recommendation**: do the separate quote-bullet fix first. If it waits, say it in ADR-002 under "Consequences", beside the numbered list, and make the criterion compare all other lines of the file.
- [ ] **N4. "Goes away by itself" isn't true for every wait, and `NoGraph` can't be reached** (glossary, Task 1.1a; read). A read-only folder, a full disk, conflict markers and a refused read last until someone acts. The app's notice covers refusals
  only. "No binding yet means `NotReady`" comes first, and without a graph there is never a binding, so the error "No graph is open" never shows. **Recommendation**: take `NoGraph` and `EncryptedGraph` from the registry, before the
  binding. Show the same in-app notice after 2 minutes with one unchanged wait reason. Give that notice `Copy text` and `Discard`: today a file that can never be added has no way out. App notices are
  drawn only inside an open graph (`ui/GraphContentActiveShell.kt`), so check that one raised on the unlock screen is still there afterwards.
- [ ] **N5. The queued notice claims a cause the host doesn't know** (Stories 1.3, 3.1; `design/ux.md` section 3). "No listener" also means starting, or a second window; "no answer in 5 s" means open and slow. **Recommendation**: one text for all of them: "It goes in
  today's journal as soon as SteleKit is open and ready." Add to Story 1.3: no answer, or an answer it can't read, is `queued`, with the file under the same id. Say what the extension does with an answer after 15 s: replace the "didn't answer" notice.
- [ ] **N6. With SteleKit closed, the host can know that the graph is encrypted** (Story 1.3, D5; read). The list of graphs, with the encryption flag, and the capture graph are in the settings the host already reads (`db/GraphManager.kt`, `graph_registry`). Yet it
  promises "queued" and leaves private text unencrypted on disk. **Recommendation**: the host resolves the target with `CaptureTargetResolver`; encrypted means the error, and no file. Keep the in-app notice for the rare change in between.
- [ ] **N7. The day still moves with the time zone, and a repeat can look on the wrong page** (Story 1.1; read). `journalDateFor` uses the zone at the drain. A save at 23:00, added three zones further east, lands a day later. A repeat after such a move looks in another day's page;
  saving the same id there takes the bullet off the first page in the database. **Recommendation**: write `capturedAt` with its offset and take the day from it, else from the id. Look for the id in the whole graph before choosing a page. No format change.
- [ ] **N8. A capture graph whose folder is gone is created anew, and the notice says "Saved"** (Story 1.3; read, `merge/MarkdownTargetWriter.kt`, `createPage`, and `createDirectory`, which makes all parents). With an unmounted drive the note lies under the mount point.
  **Recommendation**: in the capture path, a graph folder that doesn't exist is `Waiting`, with a notice. Same check for the open graph.
- [ ] **N9. The app rewrites the unpacked extension while Chrome runs it** (Story 3.3, "Updates"; inferred). Chrome keeps the old manifest until a reload but may load new script files the next time the worker starts. A new script that needs a new permission fails without a
  notice. **Recommendation**: write only when the contents differ, and say in the app that the extension needs its reload arrow. Try one update by hand before the release.
- [ ] **N10. On the day of an update the old program does the writing** (Migration Plan; read). The new host counts the old `OK` as saved. Version 0.129.0 then uses the writer that ADR-002 calls unsafe, in the open graph even if another one is chosen, and the notice can't say which. Only the
  first hours are affected, but that is when the extension is tried. **Recommendation**: a new socket name and folder (`pending-captures/v2`) for the new format; the new app still drains the old folder. The old app then can't take the save, and "queued" is true. If not, write the limit
  down and tell the owner to restart SteleKit before the first save.

## Minors
- `--capture-text` prints "Captured." whatever happened. Add a criterion: the result in words, and exit code 1 when it was refused.
- Put the pin step in the printed `install` text and in the "First time" flow of `design/ux.md`; `plan.md` already has it.
- Homebrew's self-test starts the real app, and Java ignores its `HOME`, so it shares the real queue and socket. Reading first makes that safe for the journal. Pass `stelekit.devDataDir` there too.
- 2 s of parsing for the longest selection is still a visible stop each time that day is opened. Cap one stored line at about 2,000 characters as well, if it is cheap.
- `isEncrypted` and the drain check ship to phones. List them under "Shared code that ships to everyone", with a test on the share path.
- The host accepts one extension id. Make it a list now; the store version will have another one.
- A second save of the same page after the first ended adds a second bullet. Fine for a journal; write it down.
