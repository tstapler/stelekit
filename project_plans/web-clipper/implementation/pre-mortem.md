# Pre-mortem: web-clipper
**Date**: 2027-01-01

Scene: the owner (Linux) installs the release, tries the extension in their everyday Chrome and is disappointed, or finds notes missing a month later.
Each item was checked against `plan.md` and the code. **Ran** means a scratch program against the branch's compiled classes, outside the repo.
**Read** means traced in the code. **Inferred** means not checked. Likelihoods are judgements.

## Failure Modes

| # | Failure | First Symptom | Prevention | Severity |
|---|---------|--------------|------------|----------|
| 1 | The new write route refuses every save for a whole day, because of a bullet that is already in that day's journal. | "Couldn't save to SteleKit" for every page, on some days only. The hotkey popup still works on the same journal. | Story 1.1, new task before 1.1b: fix the quote-bullet parser bug first, and let `ActiveTargetWriter.write` accept a page when the capture changes nothing but itself. Test with the bullets listed below. | P1 |
| 2 | A save is queued, then can never be added, and nobody is told. | The notice said "Queued for SteleKit". Nothing arrives, and the only trace is one log line. | New Story 1.5: the app shows waiting captures in the existing "Queued shares" notice and panel, with the reason, Copy text and Retry. A capture that no sender waits for is never deleted on `Refused`. | P1 |
| 3 | On the day of an update, another copy of SteleKit adds the queued save: the old version that is still open, or Homebrew's self-test. | Right after the update the notice says "Queued" while SteleKit is open. The clip has no `id::`, or is in the open graph instead of the chosen one. Worst case: bullets from another device are gone. | Story 1.2: new queue files go in a folder that old versions don't read (`pending-captures/v2`), and the self-test in `Formula/stelekit.rb` gets its own home folder. | P2 |
| 4 | The notice and the help page tell the owner to run a command that doesn't exist on their computer, or the browser keeps starting an old AppImage. | `stelekit: command not found` after pasting the command. Or fixes from a new release never show up in the browser. | Story 3.3: `install` writes the exact command for this computer into the unpacked folder, and the help page shows that one. `status` and the host report an unpacked copy or a program that differs from the running version. | P2 |
| 5 | The owner never sees that a save worked, clicks again, and gets the page twice. | Two or three identical bullets in the journal. | Story 3.3: "Pin the button" becomes a step of `install` and of the help page. Story 3.1: a repeat of the same save within 10 minutes answers "Already in today's journal" and sends nothing. | P2 |
| 6 | The save is there, but in the journal of another day. | "My clips from the flight are missing": they are in the journal of the day before or after. | Story 1.3: store the local time with its offset in `capturedAt`, take the day from it, and name that day in the "queued" notice. | P2 |
| 7 | Every save fails in one of the packages, because no check runs the browser host from a package. | "SteleKit couldn't be started" on the first click after installing the release. CI was green. | Extend `scripts/ci/smoke-desktop-app.sh`, which runs for the deb and the AppImage: send one real message to the host and compare the reply byte by byte. | P3 |

Counts: P1: 2, P2: 4, P3: 1.

## P1 Items (address before implementation)
- [ ] Failure 1: add "a journal that already has a quote bullet takes a capture" to the acceptance criteria of Story 1.1, and make the quote-bullet fix come before it. Both change shared code.
- [ ] Failure 2: add Story 1.5 (waiting captures are visible in the app), and say in Story 1.3 what happens to a `Refused` capture when no browser is waiting for the answer.

## Evidence and details

### 1. One bullet blocks the day
- `ActiveTargetWriter.write` renders the whole page, parses it again and compares every block (`RoundTripGuard.verifyRendered`). One old block that reads back differently refuses the write. The built version has no such check, so this is new.
- **Ran**, with a journal of "before", the bullet below, and a capture. Refused: `> one quoted line`; a two-line quote; `1. one` with `2. two` in one bullet; `foo` with `key:: value` under it; a bullet `---`; a line ending in two spaces; a `SCHEDULED:` line before the text; a line `- b` inside a bullet. Accepted: plain text, an empty bullet, code blocks, tables, headings, TODO.
- The quote case is refused both as typed and after a read from disk. The numbered list and `---` were accepted once read from disk; the other forms were tried only as typed. The writer for graphs that aren't open accepts the three forms tried there, since it compares before and after.
- The refusal is permanent: `RouterOffGraphRoute` returns `Deferred(permanent = true)`. In the plan that is `Refused(Unwritable)`, and the host then removes the file.
- **Ran**: comparing "page read back with the capture" to "page read back without it, plus the capture" accepts all eight cases.
- **Ran, and it matters beyond this feature**: each render and re-read of `- > q` adds another bullet `q` (three rounds gave three copies), also for a one-line quote. So the looser comparison alone would let a capture trigger that. This raises the priority of the separate quote-bullet fix.
- If the owner picks "the whole bullet as a quote" for selections, the first saved selection would block all later saves of that day.

### 2. Queued for ever
- With SteleKit closed, the host can only answer `queued`. What makes the drain refuse is found at the next start: an encrypted graph, no graph, failure 1, or an unread change that never clears because the page is in conflict (the last one is inferred).
- The plan says what the host does on `Refused`. It doesn't say what happens when there is no host. The text then stays on disk unseen, against "no copy of the text stays on disk" in Story 1.3, or it is deleted unseen.
- The plan drains through the non-queuing route, so these captures also skip the share inbox, which has a start notice, a badge and a panel with Copy text, Discard and Retry (`ShareInboxPanel.kt`). Showing them there needs no new surface.
- Test: queue a file, start with an encrypted graph open, and check that the notice and the panel name it.

### 3. Update day
- **Read**: version 0.129.0 drains the same folder every 5 s with `writeCaptureDirect`. That is the writer that renders the journal from the database over the file, and it ignores the capture graph from Settings. The plan counts on this ("its poller drains the file within 5 s"). Updating while SteleKit is open and then trying the extension is the likeliest first try.
- With a separate folder the old app leaves the file alone. The host gets `ERR` from it and can say "Restart SteleKit to finish the update". Files of an older `--capture-text` stay in the old folder, which the new app still drains. Cost: after a rollback, files in the new folder wait until the app is updated again.
- `launcher_broken?` in the formula starts the real app for up to 6 s with another `HOME`. **Ran**: Java ignores `HOME` and still uses the real home folder; `JAVA_TOOL_OPTIONS=-Duser.home=<folder>` does change it. So the self-test shares the real settings, queue and socket, but has an empty database. The unread-change check should protect the journal there. The self-test still shouldn't touch the queue at all.
- `scripts/install-dev.sh` installs a build with the same notes and the same `~/.stelekit`. The plan's dev-build criterion covers `dev.sh` (`stelekit.devDataDir`) only. The folder lock has to cover this pair, so test two instances without that property.

### 4. The command and the program
- `stelekit` is on the path only with Homebrew. The deb and rpm have `/opt/stelekit/bin/stelekit`, the AppImage is a file with the version in its name, and the dev install is `stelekit-dev`. `describeFailure` in `lib/clip.js` always says `stelekit browser-extension install`, and Story 3.3 gives the help page one command with a Copy button.
- If no such file exists in the folder (extension loaded, `install` never run), the help page lists one command per package type.
- A new AppImage is a new file. If the old one stays, Chrome keeps starting it. If it is deleted, Chrome says "host not found". The app can compare the registered path with its own at start.
- An AppImage started with `APPIMAGE_EXTRACT_AND_RUN=1` deletes the running app's unpacked files when a second command ends. `browser-extension/README.md` warns about it, `docs/install.md` doesn't. The printed command should set its own `TMPDIR`, as the Homebrew wrapper does.
- The unpacked extension never updates itself, and `manifest.json` stays at 0.1.0. Compare file contents, not versions.
- A leftover `~/.config/google-chrome` makes `install` say "Connected" while the everyday browser is a Flatpak or Snap. Name sandboxed browsers also when another one was found.

### 5. No sign, then twice
- The badge is the plan's answer to hidden notices, but Chrome doesn't pin a new extension's button, and no step says to pin it. With "Do not disturb" on, both signs are hidden.
- The plan ignores a second click only while the first save runs. After that, every click is a new process with a new `captureId`, so `id::` can't find the repeat.
- Keep a hash of the last saves (kind, address, text) in `chrome.storage.session`, which needs the `storage` permission. Record only `written` and `queued`, never a failure. Test both.

### 6. The wrong day
- ADR-002 uses the day of the save, Story 3.1 says "today's journal when SteleKit next opens". For a save on Friday that is added on Monday, the reader looks in Monday's journal.
- **Read**: `journalDateFor` turns the id's time into a day with the time zone at the time of the drain. Save at 23:00, fly three time zones east, open SteleKit, and it lands in the next day. If the app wrote a capture before the zone changed and drains it again after, it looks at another page, finds the id elsewhere and fails each time ("uuid collision").
- `capturedAt` is a text field that nothing reads, so `2027-01-01T23:10:00-08:00` changes no format.
- Notice: "Queued for SteleKit. It goes in the journal for 1 January." Test with two time zones.

### 7. Packages
- The smoke test runs `sketch` and opens a window. It never starts the host, `browser-extension install` or the script that an unpacking AppImage registers. The release job covers the deb and the AppImage, not the rpm or the Homebrew wrapper.
- The built version was tried by hand from packages (ADR-001). This plan then rewrites the host, the modes in `main()`, the JVM's output options and the list of bundled files, so that evidence is out of date.
- In the smoke test: run `install` with a made-up browser folder, start the registered path with the extension's origin, send a framed message, and check that the output is exactly one frame with `queued` and that one file is in the queue. Run the wrapper text from the formula the same way.
- After the release, one save from the owner's everyday Chrome is still the only test of a branded Chrome.
