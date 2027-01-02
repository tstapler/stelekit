# Architecture Review: web-clipper, second round
**Date**: 2027-01-01
**Verdict**: BLOCKED (3 blockers, all in Task 1.1a; the direction is right)

Writing through the editor's `GraphWriter` is the right choice, and it removes most of round 1. What fails is the step before it: "let the loader read the
journal first". As the code is, the app can't tell that the reading worked, the reading can delete what was just typed, and it can lose lines of an ordinary journal.

**How this was checked.** *Ran*: the real `GraphLoader`, `FileRegistry`, `SidecarManager` and `GraphWriter` classes of release 0.128.1, in memory, with the in-memory
repositories and a fake file system. Those source files are the same on this branch (`git diff v0.128.1 HEAD`). The SQL database, the app and its screens were not run.
*Read*: traced in the code at `0d62a5c`. *Inferred*: neither. Paths are under `kmp/src/commonMain/kotlin/dev/stapler/stelekit/`.

## Round 1

| Item | Now | Why |
|---|---|---|
| B1 check refuses ordinary pages | obsolete | No tree comparison any more |
| B2 pages that can't be rendered back | resolved | The router is not used for the open graph; a refused file stays, with a notice |
| B3 typed reason lost in the router | obsolete | Same |
| B4 stop in mid-write | mostly resolved | Saving again repairs it. Still to write down: `NonCancellable`, and delete the pending file only when the page's file holds the id (order below, steps 8 to 10) |
| B5 closed encrypted graph | resolved | `isEncrypted` is in Task 1.1b. Check `isParanoidMode` before the share pipeline is called, or its inbox keeps the text in plain form and retries it |
| C1 no binding yet | resolved | `NotReady`; what "ready" means is N4 |
| C2 folder lock | resolved | One condition: bounded waiting for the graph lock (N5) |
| C3 "file is gone" | obsolete | The text travels on the socket again. After a timeout the notice can say "queued" for a save that is in; harmless with `id::` |
| C4 wire format | resolved | Old and new pairs fall back to a file, which a repeat makes harmless |
| C5 waiting without end | **still open** | Task 1.3b gives a notice for `Refused` only. Conflict markers, a conflict dialog or five failed reads make a `Waiting` that lasts for days. Same notice after about 5 minutes of one reason |
| C6 page is rendered again | resolved | ADR-002 and the story now say "as an edit would" |
| C7 limits of the check | obsolete | Applied to `ActiveTargetWriter` |
| C8 wiring and modules | **still open** | See N6 |

## Blockers

- [ ] **B1. After `reloadFiles` the file tracking still says "the disk is ahead"** (ran). An apply only removes the "unapplied" flag (`GraphLoader.recordApplyOutcome`, `:1985`; `FileRegistry.markApplied`, `:254`).
  Nobody records the hash: `FileRegistry.updateContentHash` (`:311`) has no caller. Results:

  | Case | Before the read | After `reloadFiles` |
  |---|---|---|
  | App wrote the file, a phone then adds a line | ahead | **still ahead**; `savePage` refuses and raises a conflict event |
  | Not written or changed since the start | no hash, "not ahead" | **still no hash**, "not ahead" |

  So "look again; still ahead means `UnreadDiskChange`" always waits for the watcher, and the watcher starts only when the whole graph is loaded (`GraphLoader.kt:712,774`). "Never read in this run" has no test that a read
  makes true, and with no hash the editor's own guard is off. `reloadFiles` also returns nothing and swallows failures, so a refused read looks like a good one.
  **Remedy**: a new function on `GraphLoader`, `suspend fun readIntoDatabase(path: FilePath): DiskReadResult` (`InSync`, `Applied`, `Refused`, `Failed`):
  1. Read the file. Hash known, equal and not `isUnapplied`: `InSync`. Conflict markers: `Refused`, without calling the parser.
  2. Call the private `parseAndSavePage(..., forceReload = true)`, changed to return its `DiskApplyOutcome`.
  3. On `Applied`, set the hash of *exactly the text that was applied*.
  4. Read the file again. If it differs, start over once, then `Failed`. This covers a watcher read of a newer version that ran in between.

  Recording the hash also stops the watcher from reporting the same change a second time and showing "was updated from disk". Leave `reloadFiles` as it is; git sync uses it on phones.

- [ ] **B2. The order reads first and asks about unsaved typing afterwards** (ran). A forced read deletes every database row that the file doesn't have (`DiffMerge.toDelete`, `GraphLoader.kt:1792`). A bullet typed in the editor is in the database at once
  and in the file up to 0.8 s later (`BlockStateManager` 300 ms, `GraphWriter` 500 ms). In between, the plan's read deletes it from the database, and the editor then drops it from the screen (`BlockTreeAlgorithms.mergeBlocks` keeps only dirty or pending lines).
  The binding's `isPageDirty` (`App.kt:233-235`) is also weaker than what the app uses for the same decision. `StelekitViewModel.kt:1745-1752` protects a page when a block is being edited, is dirty, has a pending disk write,
  **or** the write actor is busy. And while the conflict dialog is open, the pending save was cancelled (`:1758`), so the page can look clean.
  **Remedy**: ask first, read second, and ask again right before the read. Give the binding one function for it, `hasUnsavedWork(page)`, with those four conditions. `FileRegistry.isUnapplied(path)` at the first look means the app already
  handles this change (watcher, git or dialog): answer `UnreadDiskChange` and don't read. The cursor and the busy actor matter only when a read is needed. If the file is in sync, dirty and pending writes are enough. Otherwise a cursor left in the journal would block every save.

- [ ] **B3. Reading a journal again can lose lines that are in the file** (ran). This is older than the feature, and it breaks the story's first criterion. Every file was first loaded and saved once by the app, so it has a sidecar.

  | File on disk | What the database, and so the next write, has |
  |---|---|
  | `new`, `one`, `two` (`new` added on top elsewhere) | `new`, `two` |
  | `one`, `new`, `two`, `three` (added in the middle) | `one`, `new`, `three` |
  | `one` with children `y` (new) and `x` | `one` with `y` |
  | `a`, `call`, `call`, two empty bullets, **unchanged file** | `a`, `call`, one empty bullet |
  | `color:: red` added to `one` | no `color::` |
  | `three` moved to the top | old order |
  | `new` added at the end | correct |

  Two causes. (a) Two lines get the same uuid, and the second replaces the first: the sidecar maps a text to one uuid and hands it out more than once, and a uuid made from a line's position can equal the one that the sidecar gives to a line that moved
  (`MarkdownPageParser.generateUuid`, `SidecarManager.read`). Lines with `id::`, and lines typed in the app, are safe from the second form. (b) `DiffMerge.diff` compares only the text, so a changed property, parent or order counts as "unchanged" and is marked applied.
  Today this needs a change from elsewhere, or a restart, plus an edit by the user. With Task 1.1a, a file without a hash is read by force, so **the first save from Chrome after each start can remove one of two equal bullets from an untouched journal**.
  **Remedy**, as a fix of its own before this one, because it reaches phones: use each sidecar entry once, in order; never give out a position uuid that an `id::` or sidecar entry of the same page has; let `DiffMerge` also compare properties, parent, level, block type and order. Add a property test: load, save,
  change one line at any place, load again, render: every line of the file is there. Until then the criteria "never erased" can't be promised. As a net, `readIntoDatabase` should return `Refused` when the parsed blocks contain a uuid twice, before it writes anything.
  Also avoid reads that aren't needed: with no hash, and `page.updatedAt` equal to the file's time, and the page loaded, the rows came from this version (`buildPageModel` stores that time). Then only record the hash.

## Concerns

- [ ] **N4. "Binding registered" is not "ready"** (read). On a first load or a changed folder, `StelekitViewModel.loadGraph` empties the database (`:909`, `clearPersistedCache`) after the editor is composed, without the graph lock. A capture that reads
  the blocks right then finds none, and `savePage` writes a journal with one bullet over the real file; its own safety check starts at 50 bullets. **Recommendation**: `NotReady` until `graphLoader.currentNotesPath` equals the binding's path, which is set after the wipe (`GraphLoader.kt:641`).
  And never write when the file has text but the page has no rows. Put the `RepositorySet` into the binding and compare it with `readyGraph.repoSet` by identity: after a restore the id is the same and the old writer's database is closed.
- [ ] **N5. Graph lock** (read). Holders: `switchGraph` (opening and migrations, then closing the old one), relocation's close, database restore, and each merge or copy batch. Git sync does **not** take it, and its `EditLock` has no caller of `beginEdit`, so it doesn't wait for
  the editor either. Deadlocks are possible in two ways only: calling `TargetWriterRouter` or the off-graph route inside the lock (the mutex isn't reentrant; debug builds throw), and `awaitPendingMigration()` inside it. The loader, the writer and the actor never take it, so calling them under it is safe.
  **Recommendation**: `withLockTimeout(id, 2.seconds, "capture")`, not `withLock`, because the folder lock is held meanwhile; on timeout `NotReady`. Never wait for the editor inside the lock; release, wait 200 ms, try again. `switchGraph` gives up after 10 s and closes the database anyway. Check `MoveInProgressFlag`, as the router does.
  One deadline of about 4 s for everything: the browser host waits 5 s (`BrowserHost.kt:46`). `--capture-text` waits only 200 ms (`CaptureSocketClient.kt:35`) and will often report "queued" for a save that is in; raise it.
- [ ] **N6. Wiring, modules, tests.** `desktop/Main.kt` doesn't pass `captureDeps.activeWriteHooks` to `ExternalCaptureWriter`; a second `ActiveWriteHooks()` would stay empty and every capture would wait for ever. The binding must carry *this* composition's `graphLoader`: a new one has its own tracking and locks.
  Add a wired test that fails without that line, and entries in `kmp/modules_manifest.bzl`, `AllJvmTests` and the `commonTest` BUILD file. The plan's file list contradicts its debt table: leave `CaptureWriter` and `JournalAppender` alone, since phones use them, and write a new class (`OpenGraphCaptureWriter`, in
  `capture/`). `CaptureWriter.writeCapture` with an id also *replaces* an existing bullet, which undoes the user's edit to it.
- [ ] **N7. A refused `savePage` is not a harmless check** (read). It raises the external-change event. If the cursor is in a line that didn't change, `StelekitViewModel.kt:1801-1806` then accepts the disk version as seen and saves the editor's page over it, and the unread line is gone. So ask `isDiskAheadOfDb` before any database
  change, and let the writer's own guard be the last resort. The same event from the watcher has this hole today; worth a fix with B3.
- [ ] **N8. Undo can remove a saved page** (read). `restorePageToSnapshot` (`BlockStateManager.kt:1599`) deletes every line that isn't in its snapshot. Split a bullet, save from Chrome, press Ctrl+Z: the bullet from Chrome goes, in the file too. Any change from elsewhere has this. Name it as a known limit or keep lines newer than the snapshot.
- [ ] **N9. A few milliseconds stay open** (read). Between the end of the editor's 300 ms timer and `queueSave`, and between `GraphWriter`'s timer and its `saveMutex`, nothing reports a pending write, but an older copy of the page is on its way. It can land after the capture and drop it from the file, while the row stays. Look at the file once more about 1 s
  after a write, before the pending file or the last copy is dropped, and save again if the id is missing. For the socket, answer first and check after.

## Recommended order of calls

Outside the graph lock: app mutex, folder lock, read the pending file, check that `captureId` is a UUID, resolve the target graph. `isParanoidMode` for **any** target: `Refused(EncryptedGraph)`. Another graph: the existing share route. For the open graph:

1. `hooks.binding.value` is there; `graphManager.readyGraph.value` has the same id and the same `repoSet`; not moving; `graphLoader.currentNotesPath == binding.graphPath`. Otherwise `NotReady`.
2. `graphWriteLock.withLockTimeout(...)`. Inside, check 1 again.
3. `blockRepository.getBlockByUuid(captureId)`. Found: work with *that block's page*, which may no longer be the journal. Not found: `OffGraphCapture.journalDateFor`, then `journalService.getPageByJournalDate(date)`.
4. Path: `page.filePath`, or else `PageFileResolver.resolveJournal(date, graphPath, stems, configEdn)` with the stems in `journals/`. A row without a path can still have a file, for example right after `ensureTodayJournal`.
5. `hasUnsavedWork` (B2): `PageBusy`, after trying for 2 s without the lock.
6. File exists and isn't blank: `isUnapplied` means `UnreadDiskChange`; otherwise `graphLoader.readIntoDatabase(path)` (B1). `Refused` or `Failed` means `UnreadDiskChange`. Blank file: there is nothing to read; record its hash, so that the guard lets the write pass.
7. Fetch the page row, its blocks and the block with `captureId` **again**; the read may have changed all three. File has text and there are no rows: `NotReady`.
8. Block is there and the file has `id:: <captureId>`: `Written`, and write nothing. Block is there, file without it: step 10 only.
9. No page: `journalService.ensureJournal(date)`, in the same mutex as `ensureTodayJournal`, and only if step 4 found no file, or a second page for the day appears. Then `writeActor.saveBlock` with the uuid `captureId`, `properties = mapOf("id" to captureId)` and a position after the last one.
10. `binding.graphWriter.savePage(page, blocks, binding.graphPath)`. Steps 9 and 10 in `NonCancellable`. `Left`, or `ClosedSendChannelException` from the actor: `WriteFailed`, and the pending file stays; the next try repairs it through step 8.
11. Read the file and look for the id, then answer `Written` and delete the pending file.

**Don't call**: `BlockStateManager.savePageNow` (it saves the editor's copy, which is stale for a page that was left), `loadFullPage` (it skips the read while the watcher runs), `acknowledgeDiskContent` (it lifts the guard without reading), `CaptureWriter.writeCapture`.

**Small traps**: the watcher needs nothing more, because `savePage` marks its own write before and after (`onPreWrite`, `onFileWritten`). The open editor updates by itself: a read sends a wildcard signal, `saveBlock` sends the new block. Each refused read logs a warning in the loader, so remember the hash that was refused, or the log gets a line every 5 s,
against Story 1.2. Saved text with `> ` lines followed by `id::` reads back correctly (ran).

## Tests to add to Story 1.1
Phone adds a line on top, in the middle and as a child (B3). Two equal bullets in an untouched journal, first save after a start. A capture 100 ms after typing a new bullet. A capture with the conflict dialog open. No watcher running. Database emptied during the capture. Cancel between steps 9 and 10. All with the real loader, tracking, sidecar and writer, not fakes.
