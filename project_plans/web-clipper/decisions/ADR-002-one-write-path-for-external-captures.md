# ADR-002: captures from other programs are written the way the editor writes

**Status**: Proposed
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

`ExternalCaptureWriter` stays the one consumer, for the socket and for the folder. For the open graph it

1. waits until the editor's objects are there (`ActiveWriteHooks`) and uses **the editor's `GraphWriter`**, which tells the file tracking about the write and refuses to
   overwrite a file that changed;
2. lets the loader **read the journal from disk first** whenever the file is not what the app last read;
3. writes the bullet **with `id:: <captureId>`**, so a repeat finds it, also after a re-read, and never replaces it;
4. files it under **the day it was saved**, taken from the `captureId`, as captures for other graphs already are;
5. holds the graph's write lock, and an OS file lock on the folder, so another instance can't add the same file.

Captures for a graph that isn't open keep going through `TargetWriterRouter`, with the share inbox as the queue the user can see.

## Alternatives

- **`TargetWriterRouter` for the open graph too**: its page writer compares the whole page after rendering and refuses when any old bullet reads back differently. A quote, `---` or a numbered
  list would block every save of that day. Right for page copies, wrong for "add one line".
- **Compare the file with the database and wait when they differ**: the database stores headings and list numbers in a simplified form, so ordinary pages would look different forever.
- **File first, socket as a wake-up**: one delivery route, but a rewrite that a harmless repeat makes unnecessary.
- **A list of delivered ids** instead of `id::`: a crash between note and list is not covered.

## Consequences

- A capture's bullet has an `id::` line in the markdown file, like shares into other graphs. SteleKit and Logseq hide it.
- A save can wait a moment after a start, or while the journal has unsaved typing. The notice then says "queued", not "saved".
- Like any edit in the app, the write re-renders the page, so a numbered list in the journal is renumbered as an edit would.
- The hotkey popup and Android sharing into the open graph still use a private writer and keep the first and third problem. They are a separate fix.
