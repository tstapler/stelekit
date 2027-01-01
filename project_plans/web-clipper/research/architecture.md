# Architecture research: web-clipper

**Date**: 2027-01-01. **Judged**: branch `feat/chrome-save-extension` at `ad1b0a5`.

Evidence marks. **Ran**: a scratch program against the branch's compiled classes, with a real SQLite database, real files and the real
`GraphLoader` and `GraphWriter` (kept outside the repo; Bazel cannot run here). **Read**: traced in the code. **Inferred**: not checked.

## Verdict

The boundary (native messaging, one host process, formatting inside the app) is right. The delivery behind it is not exactly-once, and it
can erase notes. The cause is older than this feature: a capture into the open graph writes the whole journal from the database through a
private `GraphWriter` that the app's file tracking knows nothing about. The extension makes that path common, and "SteleKit closed, then
started" is its worst case. Fix the write path before the merge.

## Data flow

1. `background.js:19-28` sends one raw message. Chrome starts the launcher with the extension origin as its first argument.
2. `Main.kt:87` branches to `BrowserHost`, which checks origin, protocol and size, then `WebClipFormatter` makes one block of markdown.
3. `runHeadlessCapture` (`CaptureCliArgs.kt:28`) makes a `captureId`, tries the socket (5 s), else writes `pending-captures/<id>.json`.
4. In the app, `CaptureSocketListener` or `PendingCapturePoller` (every 5 s) calls the shared `ExternalCaptureWriter` (one mutex).
5. Target resolved from Settings. **Open graph**: `JournalAppender.appendToActive` -> `CaptureWriter.writeCapture` -> database row, then
   a whole-file save. **Another graph**: `RouterOffGraphRoute` -> `TargetWriterRouter` under `GraphWriteLock` -> splice into the file.
6. `OK` goes back as `written`; anything else becomes `queued`.

The two branches of step 5 differ in every property that matters:

| | Open graph (default) | Other graph (router) |
|---|---|---|
| Graph lock | none | `GraphWriteLock` |
| `id::` line in the file | no | yes |
| Existing file content | replaced by a render of the database | spliced, other bytes kept |
| Journal day | the day of the write | the day of the save (`journalDateFor`) |

## Exactly-once, case by case

| Case | Result | Evidence |
|---|---|---|
| Reply lost, replay while the block row still has the capture's id | Once. `findBlock` answers, `AlreadyPresent` | Ran |
| Reply lost, journal re-read from disk before the replay | **Twice**, in the file and the database | Ran |
| Poller and listener hold the same id at once | Once: the mutex orders them and the second finds the row | Read |
| App starting, no graph yet | `ERR`, file kept, next poll | Read, and an existing test |
| App starting, journal changed on disk while it was closed | Clip lands, **the disk change is erased** | Ran |
| App quits before the row is written | Connection closes, host queues, next start adds it | Read |
| App quits after row and file, before `OK` | Host queues; next start re-reads the journal, so usually **twice** | Ran (the re-read), timing inferred |
| App quits after the row, before the file | Repaired by `confirmFlushed` if the row survives the start-up load | Read |
| Two app instances, different open graphs | **Both** graphs get the clip | Ran |
| Two app instances, same graph | One row; two whole-file saves race | Read |
| User edited the block, then replay | Edit kept | Ran |
| Same, but the lookup in `findBlock` fails | Edit overwritten with the original text | Ran on `writeCapture` directly; the trigger is read |
| User deleted the block, then replay | It comes back | Read |
| Clip for another graph that refuses the write | In the share inbox, but the notice says "Added to today's journal" | Read |

**Why a re-read breaks it.** An unlabelled block gets its id from its place in the file (`MarkdownPageParser.kt:39-62`). The capture never
writes `id::`, so the next parse deletes the row with the capture's id and inserts the same text under another id. A parse is normal: the
capture's writer has no `onFileWritten` (`JournalAppender.kt:80`), so the watcher takes the app's own write for someone else's, and every
start re-reads journals newer than their page row (`GraphLoader.kt:1597`). `CaptureDeliveryDedupIntegrationTest` has no re-read in it.

**Why notes are erased.** `writeCapture` renders database blocks plus the clip over the file. It reads the file only for pages marked as
stubs (`CaptureWriter.kt:64`). When another device added lines, or today's journal exists on disk but not yet in the database, they go. The
only brake is for files over 50 bullets that lose more than half (`GraphWriter.kt:514`). In the app the window lasts until the loader has
re-read the journal: seconds after a start, and up to one 5 s watcher tick later on. A queued clip is drained in exactly that window.

**The editor is hurt too.** After a clip, the editor's own next save of today's journal was refused as a conflict (ran). By the code it then
offers the disk version or a conflict dialog (`StelekitViewModel.kt:1752-1809`), or, with another page open, shows "was updated from disk"
(`:1709`). Today's journal is the page people most often have open.

## Recommended design

1. **One writer.** Send a capture for the open graph through the same `TargetWriterRouter` route as any other graph (a `NamedGraph` target with
   the active id, on the non-queuing route). Images already do this (`JournalAppender.kt:104-109`). Ran: the clip carries `id::`, the
   editor's next save succeeds, a replay after a re-read is `AlreadyPresent`, a multi-line selection is accepted, and an unread disk change
   gives `Deferred` instead of a loss once the app has saved that file before.
2. **A read before the write.** The router alone is not enough: with no editor bound yet it still erased disk-only lines (ran), and a bound
   writer does not object to a file it has never hashed (`FileRegistry.kt:240`, read). In the active writer, parse the file and return
   `Deferred` when it holds a block the database does not. The pending file waits for the next poll. Shares and page copies gain this too.
3. **The folder first, the socket as a nudge.** The host writes the file, then tells the app to drain it; the app answers after the write. A lost reply
   then costs nothing, a crash of the host loses nothing, and there is one path to reason about. The app claims a file by renaming it, which
   also stops a second instance. Keep the 64 KB socket message out of it: a name is enough.
4. **Three results, not two**: written, queued for another graph, waiting. The notice must be able to say each one.
5. An `id::` line becomes visible in the file (and perhaps in the app), so it needs the owner's approval with the other renders. The
   alternative, a list of delivered ids beside the folder, leaves a crash between note and list uncovered.
6. The router files a clip under the day it was saved. Today's code files it under the day it is drained. Scope item 3 says "today's journal"; the
   owner should choose. The day it was saved is recommended, and it is what other graphs get now.

## Event, command, policy

| Actor | Command | Event | Policy |
|---|---|---|---|
| Reader | Choose a "Save ..." entry | `ClipRequested` | Read the page if allowed, then call the host |
| Chrome | Start host for this origin | `HostStarted` / `HostRefused` | Refused: notice with the install command |
| Host | Format clip | `ClipFormatted` / `ClipRejected` | Rejected: reply with the reason, store nothing |
| Host | Deliver by socket | `Acknowledged` / `NotAcknowledged` | Not acknowledged, for any reason: queue with the same id |
| Host | Queue clip | `ClipQueued` / `QueueFailed` | Reply "queued", or say that it was not saved |
| Poller | Drain folder | `ReplayRequested` | Same writer, same mutex as the socket |
| App | Resolve target | `OpenGraphChosen` / `OtherGraphChosen` | Should be one route; today two |
| App | Append to journal | `ClipWritten` / `AlreadyPresent` / `Deferred` / `Failed` | First two: delete the file. Others: keep it, try again |
| Watcher | Re-read changed file | `JournalReparsed` | **Missing today**: the capture's id must survive this |
| Share inbox | Hold for another graph | `ClipQueuedForGraph` | Drain when that graph is ready; **wrongly reported as written** |

## Hotspots and disposition

Commit counts are from GitHub's history for each path. Earlier analyses: `desktop-quick-capture/research/architecture.md` (its flow table is
the base of the one above) chose "no new write paths, only new callers". Its `implementation/architecture-review.md` called the private
`GraphWriter` per capture "harmless"; the runs above show that it is not. Its `pre-mortem.md` already listed a second instance taking the
socket (#4) and endless retries (#3); both are still open. `cross-graph-merge-share-target/research/architecture.md` (section 6 and its event
table) kept the open graph on the old chain and built the router for the other graphs only, which is where the two branches come from. No earlier document names `Main.kt` a hotspot.

| File | State | Disposition |
|---|---|---|
| `capture/JournalAppender.kt`, `CaptureWriter.kt` (4 and 5 commits) | Few changes, high consequence | **Refactor-first**: every new capture source inherits data loss, so the open-graph branch has to join the router before this ships. |
| `desktop/Main.kt` (27 commits, 350 -> 378 lines) | A busy composition root, not a God object: it wires and holds no rules | **Isolate via seam**: the change adds a third and fourth command-line mode, so move mode dispatch and `CaptureSurfaces` to their own files, and the next mode costs one line. |
| `CaptureSocketListener.kt`, `PendingCapturePoller.kt` (2 commits for the first) | Simpler after this change | **Extend as-is**: sharing `ExternalCaptureWriter` removed duplicate logic; only the claim, the socket probe and a retry limit are missing. |
| `db/GraphWriter.kt` (27 commits, 852 lines) | Hotspot, untouched here | **Isolate via seam**: put the read-before-write check in the router's active writer, not in this file. |
| `browser/*`, `WebClip.kt` | New | **Extend as-is**: small, pure where it can be, tested. |

## Repo rules

- **Modules**: right. `browser/` is in `app`, above everything it uses; `WebClip.kt` is in `merge` with the rest of `capture/`. One smell:
  `browser` imports `desktop.runHeadlessCapture` while `desktop` imports `browser`. Move that function to `capture/`.
- **One router, one lock**: the letter is kept (the rule covers cross-graph writes), the purpose is not: open-graph captures take no lock and
  choose their own writer, and the popup's `CaptureController` is outside the new mutex, so a popup save and a clip can race (inferred).
- **Either**: respected in the formatter. `JournalAppender.kt:155` turns a database error into "not found".
- **Dispatchers, scope ownership, `@DirectSqlWrite`**: respected; long-lived scopes are owned and have handlers.
- **Wiring gates**: no new seam, so nothing to list. But no test calls `CaptureSurfaces.attachShareServices`, the line that lets a clip reach
  another graph; deleting it would pass.

## Tests that must exist before the merge

Replay after a re-read; a journal changed on disk before the drain; a journal the database has never seen; the editor's save after a clip; two
pollers on one folder; a clip for a graph that refuses it. The first five fail on this branch today (ran).
