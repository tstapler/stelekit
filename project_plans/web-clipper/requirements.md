# Requirements: save to SteleKit from Chrome

**Source**: issue #230 (web clipper browser extension), and the owner's ask of 2027-01-01: right-click a page in Chrome
and send it to SteleKit.

## Problem

There is no way to send something from the browser to SteleKit. `desktop-quick-capture` built the receiving end (a
capture socket, a pending-captures folder and `stelekit --capture-text`) and left every right-click entry to a later
phase (its ADR-002). Chrome has no general "send to" hook that an installed program can use: items in a page's
right-click menu come only from extensions, so this needs one.

## What the first version does

| Right-click on | Menu item | What lands in the journal |
|---|---|---|
| the page (or an image on it), or the toolbar button | Save page to SteleKit | `[title](address)` |
| a link | Save link to SteleKit | `[link text](address)` |
| selected text | Save selection to SteleKit | the page's link, then the text as `> ` lines, line breaks kept |

- **Where it lands**: a new bullet at the end of today's journal, in the graph chosen under Settings for captures, or
  else the open graph. This is what the hotkey popup and Android sharing do.
- **Tracking parameters** are removed from the address when that setting is on (#855).
- **SteleKit closed**: the save is kept on disk and added at the next start. The notice says which of the two happened.
- **Browsers**: Chrome, Chromium, Brave, Edge and Vivaldi on Linux and macOS. Tested on Linux only.
- **Install**: `stelekit browser-extension install`, then "Load unpacked" once per browser.

## Security

Page titles, link texts and selections are written by strangers, and the notes must not be writable from the web.

1. No web page, other extension or other user's program can start a save. Nothing listens on a port. See ADR-001.
2. The extension can read a page only when its menu item or button is clicked on it (`activeTab`; no site access).
3. Saved text can't shape the notes: one save is one bullet with a working link, whatever the page sends. Queries,
   embeds, properties, planned dates and nested bullets stay plain text (`WebClipFormatter`, property-tested).
4. Only `http` and `https` addresses are accepted, and sizes are bounded.

Out of scope, because it can't be prevented: a program already running as the same user can edit the notes directly.

## Later, not in this version

- **Article text** ("readability" extraction) and **screenshots or image files**, both asked for in #230. Images need the
  asset path that Android sharing uses.
- **Chrome Web Store**: needs the owner's developer account. The store assigns its own extension id, which is then added
  to `allowed_origins` beside the unpacked one.
- **Windows**: hosts are found through the registry, and the packaged launcher is a GUI program without stdin or stdout.
- **Firefox**: same protocol, different manifest and host folder.
- A Settings row instead of the terminal command, and tags or a destination chosen per save.
- Quotes drawn as quotes: today the `> ` shows in the app. A quote that starts a bullet can't be used instead, because the
  parser loses the text of a multi-line one when the page is read again (a bug of its own, found here, not fixed here).
