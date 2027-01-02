# ADR-002: captures from other programs are written the way the editor writes

**Status**: Accepted (built)
**Date**: 2027-01-01
**Project**: web-clipper

## Context

A capture from another program (`--capture-text`, the browser) for the open graph ended in `CaptureWriter` with a `GraphWriter` of its own, which renders
the journal from the database over the file. Runs against real files and a real database (`research/architecture.md`) showed that this

- erases lines that the file has and the database has not read yet, for example from another device. A capture queued while SteleKit was closed is added
  right after the start, which is exactly then;
- adds the capture again when the journal was re-read in between, because the bullet had no `id::`;
- makes the editor's next save of that journal fail as a conflict, because the app's file tracking never heard of the write.

## Decision

`ExternalCaptureWriter` stays the one consumer, for the socket and for the folder, and lets one capture through at a time: a mutex in the app, and an OS file
lock in the folder between running copies. It queues nothing. The sender, or the waiting file, keeps the capture until the answer is `Written`.

For the open graph, `OpenGraphCaptureWriter`

1. waits until the editor's objects are there for this graph, its database and its folder (`ActiveWriteHooks`), and holds the graph's write lock;
2. waits while the journal has typing that isn't saved (2 s, then it answers "waiting");
3. **never reads the file into the database itself.** If the file holds something the app hasn't read, it answers "waiting" and the app's own watcher reads it
   within seconds, with its rules for conflicts (`GraphLoader.isDatabaseCurrent`). One case is read here: a page that the app made itself, before it looked at that day's file. The
   loader takes such a file for an old one, so nobody else would read it;
4. writes the bullet with **`id:: <captureId>`**, so a repeat finds it, also after a re-read, and never replaces what the user made of it. If only the row is there,
   because the app stopped in between, the page is saved again;
5. saves the page with **the editor's own `GraphWriter`**, which tells the file tracking about it and refuses to overwrite a file that changed, and asks once more
   whether the page is being edited: a save of the editor that had begun before would write its older list of bullets over this one;
6. uses **the day the capture was made**, taken from its id, as captures for other graphs already do.

A graph that isn't open is written by the router's page writer, without the share inbox behind it, so the folder is the only place where a capture waits. An encrypted
graph is refused, open or closed: a capture waits as plain text. A missing folder is not made anew.

## Alternatives

- **`TargetWriterRouter` for the open graph too**: its page writer compares the whole page after rendering and refuses when any old bullet reads back differently. A quote, `---` or a numbered
  list would block every save of that day. Right for page copies, wrong for "add one line".
- **Have the loader read the file first (`reloadFiles`)**: built on paper and rejected in review. It doesn't record what it read, so the next check still calls the file unread; it can
  undo typing; and re-reading has a bug of its own that drops lines.
- **File first, socket as a wake-up**: one delivery route, but a rewrite that a harmless repeat makes unnecessary.
- **A list of delivered ids** instead of `id::`: a crash between note and list is not covered.

## Consequences

- A capture's bullet has an `id::` line in the markdown file, like shares into other graphs. SteleKit and Logseq hide it.
- A save can wait a moment after a start, or while the journal has unsaved typing. The notice then says "queued", not "saved". One that waits long, or that needs the user, is named in
  the app (`HeldCaptureNotices`).
- **Like any edit in the app, the write re-renders the page**, with what the app's save does today to quotes, `---`, heading levels and numbered lists. A capture adds nothing to that
  (`externalCapture_should_OnlyAddItsBullet_...`) and doesn't fix it: that is separate work on reading and saving pages.
- It is a second class that chooses between the open graph's writer and the router, which a rule in `CLAUDE.md` (cross-graph writes) forbids. **Open: the owner's yes to this exception**, as for `OwnedPageWriter`. The reason is the
  first alternative above. Its limits: one bullet, one journal of the open graph, under `GraphWriteLock`, through the editor's `GraphWriter`, only while the database is current.
- **Undo**: Ctrl+Z of an edit made before the capture restores the page as it was, without the capture. That is how undo works on any bullet that arrives from elsewhere.
- The day moves with the time zone in which the capture is added. Accepted.
- The hotkey popup and Android sharing into the open graph still use a private writer and keep the first and third problem. They are a separate fix.
