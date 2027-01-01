# Requirements: web-clipper

**Date**: 2027-01-01
**Type**: feature addition
**Complexity**: 3 — system design (an external integration, untrusted input, three programs that start each other)
**Issue**: part of #230 — https://github.com/tstapler/stelekit/issues/230

A first version was built before the full plan existed (#876). The research, reviews and validation in this folder judge
that version, and change it where they find something; they don't assume it is right because it is there.

## Problem Statement

Someone reading in Chrome can't send what they are reading to SteleKit. The owner expected a right-click entry to exist
("right click on pages in my Chrome browser to send stuff"). `desktop-quick-capture` built the receiving end (a capture
socket, a pending-captures folder, `stelekit --capture-text`) and left the right-click entries to a later phase (its
ADR-002). Items in a page's right-click menu come only from extensions, so this needs one.

## Baseline

Copy the address, switch to SteleKit (or press `Ctrl+Shift+Space`, which works only while it is open), paste, and type the
title by hand: two copies and a window switch for a titled link, and nothing at all while SteleKit is closed.

## Users / Consumers

People who use SteleKit on a desktop and read in a Chromium-family browser, the owner first (Linux). Downstream, the
capture path that the hotkey popup, `--capture-text` and the pending-captures folder share.

## Success Metrics

- A titled link, a link target or a selection is saved in two clicks without leaving the page; three where two entries match, such as a linked image (baseline: two copies, a
  window switch, a paste and typing).
- No save that the notice calls successful is ever missing from the journal or in it twice, whether SteleKit is open, closed
  or starting.
- No web page, other extension or other user's program can add anything to the notes.

## Size

Medium (0.5–3M CU), informational.

**Wall-clock blockers**: CI runs (macOS runners queue); the owner's approval of the look (renders), then the yes to merge; the owner trying it in an everyday
Chrome, which only happens after a release.

## Constraints

- Nothing may be published in the Chrome Web Store from here: that needs the owner's developer account and its terms. The
  first version is loaded unpacked.
- Bazel only; no new runtime dependency for the app, no build step or package for the extension.
- Reuse the existing capture path (socket, folder, `ExternalCaptureWriter`). Where it loses notes, change it as ADR-002 says rather than adding a second one.

## Non-functional Requirements

- **Performance SLO**: a notice within 1 s of the click from an installed package, not counting a journal with unsaved typing or the first save after a start; an AppImage that unpacks itself may take
  about 3 s.
- **Scalability**: one user, one save at a time; a selection up to 100,000 characters.
- **Security classification**: confidential. The notes are private, and everything a page sends is written by a stranger.
- **Data residency**: nothing leaves the computer.

## Scope

### In Scope

1. Right-click entries: "Save page to SteleKit" (also on an image, a video or sound), "Save link to SteleKit", "Save
   selection to SteleKit"; the toolbar button saves the page; a shortcut saves the selection, or else the page.
2. What lands: `[title](address)` for a page or link; for a selection, the page's link and the text as quoted lines under it,
   line breaks kept.
3. Where it lands: a new bullet at the end of the journal of the day it was saved, in the graph chosen for captures in Settings, or else the
   open graph, like the hotkey popup and Android sharing.
4. SteleKit closed: the save is kept on disk and added at the next start. The notice says which of the two happened.
5. Tracking parameters are removed from addresses when that setting is on (#855).
6. Install: one command that connects the browsers and unpacks the extension, a status command and a remove command.
   Chrome, Chromium, Brave, Edge and Vivaldi on Linux and macOS.
7. Security: no listening port; only this extension may call SteleKit; the extension can read a page only when it is asked
   to on that page; text from a page can't add queries, embeds, properties, planned dates or extra bullets,
   no image in it is loaded, it can't open anything but a web or mail link, and it can't freeze the app. Page links and tags in selected text stay live, as in a paste.
8. A failed save says so, and says what to do.
9. **UX and UI fit SteleKit's standards** (owner, 2027-01-01: "We need to make sure the ux and UI fit our standards").
   Every surface is covered: menu wording and icon, the saved, queued and failed notices, the install command's output and
   the steps in Chrome, the extension's card in `chrome://extensions`, and how an entry looks in the journal. Wording
   matches the app's own capture screens; WCAG AA as in `docs/accessibility.md` (keyboard, light and dark, large text);
   icon as in `assets/brand/DESIGN_BRIEF.md`. The owner approves renders of each surface before the merge
   (`CLAUDE.md`, "Owner approval of UI/UX: send renders").

### Out of Scope

- Article text ("readability" extraction), screenshots and image files. #230 asks for the first two; they come next.
- Chrome Web Store, Firefox, Safari, Windows.
- A Settings row for installing, tags or a destination chosen per save.
- A general local API (#232).
- Protection from a program that already runs as the same user: it can edit the notes directly.

## Rabbit Holes

- Markdown has no escapes in this app's parser, so "make any title safe as a link label" has unknown depth.
- How the program is installed (deb, rpm, Homebrew, AppImage with and without FUSE, dev build) decides which path the
  browser can start.
- Delivery exactly once across two routes (socket, folder) when a reply is lost.
- Frames from other sites: the extension may not read them.

## Alternatives Considered

A local HTTP server with a token (#232), a custom link scheme, a download folder that the app watches, a third-party
clipper. See `research/build-vs-buy.md` and ADR-001.

## Feasibility Risks

- Browsers in a sandbox (Flatpak, Snap) may not be able to start a program outside it.
- Chrome or an administrator can forbid unpacked extensions or native messaging.
- The host is a JVM start per save; slow machines may exceed the performance target.

## Observability Requirements

The host logs each save that fails, with its reason and without the page's text or address, to SteleKit's own log folder.
The notice in the browser is what the user sees. No metrics or alerts: this is a desktop app without telemetry.

## Risk Control

Opt-in: nothing is registered until the install command is run, and `browser-extension remove` undoes it. The changes to
the shared capture path ship to everyone and are covered by the existing and new capture tests. Rollback: revert the pull
request; pending captures are in the same format as before.

## Open Questions

- Is the end of today's journal the right place, or a page of its own? Built on the journal; the owner has been asked.
- Should a selection become a whole quote? Built as a link with `> ` lines; see `design/ux.md`, section 7.

Settled: one entry per thing that can be saved, so each says what it does and a press never saves the wrong one.
