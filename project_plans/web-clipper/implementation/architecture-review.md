# Architecture Review: web-clipper
**Date**: 2027-01-01
**Verdict**: BLOCKED

The direction is right: file first, one drainer, one router, native messaging at the edge. The plan fails in the details of the write path. As
written, some ordinary journals would never accept a save, and the drain cannot tell why.

**How this was checked.** *Ran*: expressions against the compiled classes of a released package, in memory, with sample pages sent through the real
parser, serializer and `RoundTripGuard`. The database's loss of heading level, list number, code language and query text was simulated from
`model/BlockTypeMapper.kt`. No real database and no app were run. The parser, serializer and `merge/` classes are unchanged on this branch.
*Read*: traced in the code at `e59b2a8`. *Inferred*: not checked. `kibitzer` is not installed and there is no `ADR-000` constitution, so both steps
were skipped. Paths are under `kmp/src/commonMain/kotlin/dev/stapler/stelekit/` unless they start with `jvmMain` or `jvmCommonMain`.

## Blockers

- [ ] **B1. Task 1.1a: the unread-change check refuses forever for ordinary pages** (ran). Parsing both sides does not keep quirks out, because the
  database side has already lost data: every heading is stored as level 1 and every list number as 1 (`BlockTypeMapper.kt:26,29`, `BlockMarkup.kt:10`).

  | In the file | Plan's check | Comparing with the database rows |
  |---|---|---|
  | `- ## Head`, or `## Head` with no bullet | file-only block, refused | passes |
  | `- 1. one`, `- 2. two`, `- 3. three` | two file-only blocks, refused | passes |
  | two bare `> ` lines | file-only block, refused | passes |
  | properties, `id::`, CRLF, tables, code fences, empty bullets, `SCHEDULED`, skipped indent, bare `key::` lines | passes | passes |

  Reading the page again does not help, so the capture waits for ever. The same check would also make copies and image shares into any loaded page with a
  `##` heading fail, and those work today. **Remedy**: convert the file the way the loader would store it (`parseMarkdown`, then
  `blockTypeFromString(type.toDiscriminatorString())`, then `toMergePage`). A block is unread only if it is in neither the database rows nor the re-parsed
  render of those rows. The second set covers text typed in the editor that the parser would store differently. Count duplicates. Compare with
  `existing.tree`, not with a new query: an unloaded stub has no rows, and most pages that copies go to are stubs. Add a property test: for generated
  pages, load, save and check again must report nothing.

- [ ] **B2. Stories 1.1 and 1.3: a page that can't be rendered back has no result, and the text can be deleted.** With `- > one` anywhere in
  today's journal, `ActiveTargetWriter.write` refuses every save that day (ran: `InsertedContentChanged`, from the guard at `ActiveTargetWriter.kt:113`). The
  refusal is right, because rendering that bullet gives `- > one` and a second bullet `- one`. But it is a new failure for `--capture-text` and the browser, and
  `RouterOffGraphRoute.kt:140` marks it permanent, while neither `WaitReason` nor `RefuseReason` has a case for it. Task 1.3a then removes the file on `Refused`. Three more
  gaps in the same place: `Unwritable` is a `RefuseReason` in the glossary but Story 1.3's first criterion answers `queued`; nothing says what happens when the 5 s
  poll gets `Refused` for a file whose sender was told "queued"; and nobody would tell the user. **Remedy**: make the quote-bullet fix a prerequisite of
  Story 1.1. Add `RefuseReason.PageNotRewritable`. Move `Unwritable` to `WaitReason`. Rule: only the host that is still waiting for the answer may remove a refused
  file. On the poll path the file stays, and the app shows one notice per file and reason, in its own notification area.

- [ ] **B3. Story 1.1: `Waiting(UnreadDiskChange)` cannot reach the drain** (read). `MergeError.Retryable` holds only a message (`error/DomainError.kt:332`). The
  router retries three times and then replaces it with "kept changing state" (`TargetWriterRouter.kt:69-71`). `RouterOffGraphRoute.kt:138` turns every `Retryable` into
  `target-busy`. So `PageBusy`, `UnreadDiskChange` and `NotReady` look the same, and the acceptance criteria, the log line per reason and the notice can't be built.
  **Remedy**: a new first task. Put a `RetryReason` enum in the `error` package (`DomainError` can't see `merge`), give `Retryable` a `reason` with a default, let the
  router return the last reason instead of its own text, and give `AppendOutcome.Deferred` the typed cause beside its string. Also let `UnreadDiskChange` leave the router at once: three tries
  within 150 ms can't help when the watcher looks every 5 s.

- [ ] **B4. Story 1.1: a capture can be lost after a stop in mid-write** (read). `write` saves the database row (`ActiveTargetWriter.kt:121`) and then the file (`:125`). If the
  app quits or the coroutine is cancelled in between, nothing is rolled back (`:353` rethrows), and `CaptureSurfaces.stopAll` cancels the poller on every window close. At the next
  start `RouterOffGraphRoute.kt:101` finds the id in the database, answers `AlreadyPresent`, and the drain deletes the pending file although the journal file never got the
  bullet. The next read of that journal from disk removes the row too. Today's path guards against this (`JournalAppender.confirmFlushed`); the new route drops that guard. **Remedy**:
  the drain may delete the pending file only when the page's file holds `id:: <captureId>`. Put that in the writer, under the graph lock: for an id that the database has and the file has not,
  save the page again, after the unread-change check. Run the write itself in `NonCancellable`, and let `stopAll` wait briefly for a running drain. Add a test with a row and no line in the file, and one that cancels between the two saves.

- [ ] **B5. Task 1.1b: an encrypted graph that is not open gets plain text** (read). The plan refuses only an *open* encrypted graph. The router can refuse a closed one
  (`TargetWriterRouter.kt:121`), but `createTargetWriterRouter` never passes `isEncrypted`, so the default `{ false }` applies (`ShareCaptureServices.kt:56-64`, `TargetWriterRouter.kt:44`), and a plain `.md` journal is
  written into the vault's folder. This gap is older and hits shares too. The plan makes it a normal route for web pages. **Remedy**: pass `isEncrypted` from the registry's
  `GraphInfo.isParanoidMode` and set `encrypted` on the `OffGraphTarget` in the same function. Map the refusal to `RefuseReason.EncryptedGraph`. Add a criterion and a test for a closed encrypted capture graph.

## Concerns

- [ ] **C1. Task 1.1b: the drain can run before the editor is composed** (read). Without a binding, `activeTargetWriterFor` builds a plain `GraphWriter` (`capture/ActiveWriteHooks.kt:59`) with no
  written-by-us mark, no disk-ahead check, its own mutex and a dirty check that sees nothing of the editor. The bullet gets in, and its `id::` survives the re-read, but the watcher takes the write for
  someone else's: the page is read again, "was updated from disk" can show, and a bullet that the user is typing can end in a conflict dialog. The first poll after a start is exactly this moment.
  **Recommendation**: in the drain, when the target is the open graph, answer `Waiting(NotReady)` until `readyGraph` and `ActiveWriteHooks.binding` both name it. Check this before taking the folder lock. Graphs that
  are not open need no binding. Leave the fallback in `activeTargetWriterFor` for shares on Android.

- [ ] **C2. Task 1.2a: the folder lock needs a written contract.**
  - *One JVM*: a second `tryLock` throws `OverlappingFileLockException` instead of returning null (ran). Take a `Mutex` first, then the file lock. The lock belongs to the process, not the thread, so a coroutine may resume elsewhere.
  - *POSIX*: closing any other channel on that file drops the lock. Use a file of its own (`.drain.lock`, not `*.json`), open it in one place, never read or delete it.
  - *Network home folders and odd file systems*: `tryLock` can throw `IOException`. Treating that as `OtherInstance` would wait for ever. Log once and drain with the mutex only. What is then lost is the protection for two instances with different graphs, not the one from `id::`.
  - *Windows*: the app ships there with `--capture-text`. Locks are mandatory, which is a second reason for a separate file.
  - *Order*: list the folder, take the lock, then read the file again. Otherwise the second instance writes text that the first has just drained. Don't wait for a graph switch while holding the lock; that would stop the other instance for minutes (`awaitPendingMigration`).
  - `jvmCommonMain/.../git/JavaIoLockFiles.kt:121-151` already handles the first three. Reuse its shape.

- [ ] **C3. Tasks 1.2b and 1.3a: "file is gone" has no meaning.** The poll can drain the file between the host's write and its nudge, and a nudge can time out at 5 s while the write goes on. Both end as "queued" or an error for a save that is in the journal.
  **Recommendation**: define that a pending file disappears only after a write, except when the waiting host removes it. After any answer other than written, a timeout included, the host looks once more: no file means `written`. The drain answers `Written(null)` for an id it does not find.

- [ ] **C4. Task 1.2b: the nudge has no wire format.** The migration plan's two cases hold (read: the old listener answers `ERR`, and an old sender accepts only `OK\n`). Missing is the new pair, which now carries a graph name and a reason, during an update while the app runs.
  **Recommendation**: one line `drain/1 <uuid>\n`, answered by one line of JSON with a size limit. Check that the id is a UUID before it becomes a file name; `../` must not leave the folder. An unknown reason, or a bad answer, is read as `queued`. Read a refused old payload to its end, as now, and never log it or the decoder's message, which quotes it.
  Unpacked extensions don't update with the app, so keep extension protocol 1 and only add optional fields. "Queued" also covers an app that is open but busy, and a second window without the socket, so "when SteleKit next opens" is wrong there. Send the reason to the notice.

- [ ] **C5. Glossary: "goes away by itself" is not true for `UnreadDiskChange`** (read). The app does not read the file while the journal has unsaved edits or a conflict dialog is open, never while it has git conflict markers (`GraphLoader.kt:1882`), and stops after five failed tries (`FileRegistry.kt:25`). The capture then waits silently, perhaps for days.
  **Recommendation**: after a few minutes of the same reason, show one notice in the app that says how many saves wait and for which page. Keep the file.

- [ ] **C6. Story 1.1 promises "change nothing else", and the writer can't keep it** (ran). Adding a bullet renders the whole page from the database: `## Head` becomes `# Head`, `2. two` becomes `1. two`, and bare paragraphs become bullets. Today's path and every editor save do the same, so this is older, but after B1's fix it happens on each save from Chrome.
  **Recommendation**: preferred, store the heading level and list number (they fit in the `block_type` text, no schema change; inferred) as a fix before this one. Otherwise correct the story and its criterion, and name the limit in the tech debt table.

- [ ] **C7. ADR-002, decision 4: the check covers less than it says.** It sits only in `write`. `removeBlocks` (undo of a copy) also renders the page over the file (`ActiveTargetWriter.kt:248`) and erases unread lines; call it there too. `replaceOwnedPage` has its own guard on the file's text. A line *deleted* or moved on another device is not detected, and comes back. With the editor's writer,
  such a save is refused only later, by the disk-ahead check, which also raises the conflict flow. **Recommendation**: say so in the ADR, and for the bound writer ask `GraphLoader.isDiskAheadOfDb` first, through `ActiveWriteBinding`, before any database change.

- [ ] **C8. Layers and modules.** `UnreadDiskChange` in `merge` is right. Moving `runHeadlessCapture` out of `desktop` removes the circle between `browser` and `desktop`. Open points:
  - `CaptureSocketClient` and the pending-file classes are in module `core`, the listener and poller in `app` (`kmp/modules_manifest.bzl`). The socket's answer type is used by both, so it belongs in `core`, beside `PendingCaptureFile`. `core` can't see `AppendOutcome`, so `PendingCaptureDrain` stays in `app` and maps to it. `HeadlessCapture.kt` fits in `core`.
  - `capture/` spans three modules, so set the manifest entries by hand and register the new tests (`AllJvmTests`, `commonTest` BUILD). The plan names neither.
  - Give `PendingCaptureDrain` its route, a readiness function, its folder and its clock as parameters, not a `GraphManager`. Then waiting, refusing and replay can be tested without a database.
  - No test calls `CaptureSurfaces.attachShareServices`. With this plan that line is the only way in for every capture. Add a wired test that fails without it.

## Nitpicks
- Story 2.1: "parsed by the old and the new parser" needs the old parser in the test tree. Run that once outside the repo, and keep a fixed set of inputs with expected results plus the time limit.
- Story 1.2: a Unix socket path is limited to about 100 bytes, and `dev.sh` passes a data folder of any length. Fall back to polling and log it.
- Story 1.2: do the socket probe and takeover under the folder lock, or two starts at once can delete each other's socket.
- `journalDateFor` uses the time zone at the drain. A replay after travel can look in another day's page and then fail as a uuid collision for ever. `capturedAt` is in the file but has no zone. Rare; treat that collision as "already there" when the block has the same id.
- ADR-001 still says "socket first, otherwise the folder". Story 4.1 should list that line.
- `DrainResult` and its two reason types as sealed types, the outbox with an idempotent consumer, and the modes seam are the right patterns. No pattern is there without need, and the plan follows the build-vs-buy answer. The tech debt table covers every hotspot in `research/architecture.md`.
