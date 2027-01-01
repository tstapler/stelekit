# ADR-002: captures from other programs have one write path

**Status**: Proposed
**Date**: 2027-01-01
**Project**: web-clipper

## Context

A capture from another program (`--capture-text`, the browser) had two ways in: a socket message with the text, and a file when
that failed. For the open graph, both ended in `CaptureWriter`, which renders the whole journal from the database over the file.
Runs against real files and a real database (see `research/architecture.md`) showed that this

- erases lines that the file has and the database has not read yet, for example from another device. A capture queued while SteleKit was
  closed is added right after the start, which is exactly then;
- adds the capture again when the journal was re-read in between, because the block had no `id::`;
- makes the editor's next save of that journal fail as a conflict.

## Decision

1. **The file is the queue, always.** The sender writes `pending-captures/<captureId>.json`, then sends the running app the id ("nudge"). The app
   drains that file and answers with the result. The socket never carries text.
2. **One drainer.** `PendingCaptureDrain` is the only consumer, for nudges and for the 5 s poll. It holds an OS lock on the folder while it works, so
   two instances can't add one capture twice, and a crash frees the lock.
3. **One writer.** It writes through `TargetWriterRouter`, as shares do, also for the open graph. The block carries `id:: <captureId>`, so a repeat finds it.
4. **Read before write.** `ActiveTargetWriter` refuses, as retryable, when the page's file has a block that the database lacks. The capture waits until
   the app has read the file.
5. **The day is the day of the save**, taken from the `captureId`.

## Alternatives

- Keep the payload on the socket and add checks: two paths stay, and a lost reply still needs the file.
- A list of delivered ids beside the folder instead of `id::`: a crash between note and list is not covered, and nothing else in the app uses such a list.
- Merge unread file content into the database from here: that is the loader's job, with its own conflict handling.

## Consequences

- A capture's bullet has an `id::` line in the markdown file, like shares into other graphs. Logseq and SteleKit hide it.
- A save can wait a few seconds after a start, until the journal has been read. The notice says "queued", not "saved".
- Shares and page copies into the open graph get the same protection. They may ask for a retry where they used to overwrite.
- The hotkey popup and Android sharing into the open graph still use `CaptureWriter` and keep the first and third problem. They are a separate fix.
