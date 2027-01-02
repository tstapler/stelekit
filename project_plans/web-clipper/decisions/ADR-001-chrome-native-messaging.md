# ADR-001: the extension reaches SteleKit through Chrome's native messaging

**Status**: Accepted (built)
**Date**: 2027-01-01
**Project**: web-clipper

## Context

An extension can't open a Unix socket or write a file, so the capture socket and folder from
`desktop-quick-capture/decisions/ADR-001` are out of its direct reach. Something has to stand between them, and whatever
it is must not let a web page write into the notes.

## Options

| | Native messaging | HTTP on 127.0.0.1 (#232) | Custom link (`stelekit://`) |
|---|---|---|---|
| Who can call it | Only extension ids listed in a file in the user's own Chrome folder; Chrome enforces it | Any page or local program that finds the port; needs a token, and checks of `Origin` and `Host` | Any page can offer the link |
| SteleKit closed | Chrome starts the host, which queues the save | Nothing answers | The system starts the whole app |
| Pairing | None | Copy a token into the extension | None |
| Reply to the user | Yes | Yes | No |
| Size of a selection | 64 MiB | Free | A few KB |
| Cost | A host manifest per browser | A server, token storage, a settings screen; Chrome is also tightening page access to local addresses | A link handler per system |

## Decision

Native messaging. The host is the `stelekit` binary itself: Chrome passes the caller's origin
(`chrome-extension://<id>/`) as the first argument, and `main()` branches on it before anything else starts, as it does for
`--capture-text`. One message in, one reply out, then it ends. It took about 0.3 s from the packaged launcher.

The host adds no way of writing. It formats the text (`WebClipFormatter`) and calls `runHeadlessCapture`: the running app's
socket first, otherwise the pending-captures folder, with one `captureId` for both.

The extension id is pinned by `key` in `manifest.json`, so an unpacked copy has the same id on every machine. The key is a
public one; its private half was thrown away, since only packing a `.crx` by hand would need it.

Checking and markdown formatting happen in the app, not in the extension, so the boundary that is tested is the one that
is trusted, and a later Firefox extension or the store version sends the same raw message.

The Chrome Web Store may give the published extension another id. The host lets in exactly one id today, so publishing
means adding that one. Or the order is turned around: upload the release's zip to the developer dashboard without publishing it,
and put the public key shown there into `key`; then both copies have one id, but every copy loaded before that needs a new
`install`. Firefox needs its own manifest, its own host folder and `allowed_extensions` instead of
`allowed_origins`: a day's work, not a new design.

**Why not #232 first**: a local HTTP API would serve more than browsers, but it has to solve pairing, tokens and a port that
any page can find before the first save works, and it can't save while SteleKit is closed.

## Changes this needed in the capture path

- `ExternalCaptureWriter` now takes captures from both the socket and the folder. They follow the capture graph chosen in
  Settings, where they used to go to whatever graph was open. They are written one at a time: a write reads the journal and
  saves it whole, so two at once could drop one of them.
- **Bugs fixed**: what a write for the open graph could lose or double, see ADR-002.
- The pending-captures folder is now readable by its owner only.

## Consequences

- Nothing for #232 is blocked: an HTTP API can come later for scripts without the extension changing.
- The host manifest holds the launcher's full path, so moving SteleKit means running the install command again. An AppImage
  registers its own file, not the folder it runs from. Homebrew's link to the current version is used instead of the
  versioned folder, so an update keeps the connection.
- An AppImage started with `APPIMAGE_EXTRACT_AND_RUN=1`, which is how Homebrew on Linux starts it, unpacks into one folder
  per version and deletes it at the end, even while the app still runs from it. Every save would do that, so such an install
  registers a small script that gives each start its own temporary folder. That start takes about 2.5 s instead of 0.3 s.
  `Formula/stelekit.rb` does the same for the install command.
- Anything printed to stdout would corrupt the protocol, and `LogManager` prints there. The host points `System.out` at
  stderr first.
- Browsers from Flatpak or Snap run in a sandbox that lets them start no other program. The install command names them.
- An AppImage has its version in its name. At each start, SteleKit connects a browser again whose program is gone.

## Evidence

Tested on 2027-01-01 with Chrome for Testing 143 on Linux, real clicks, and the app run from a packaged launcher: page, link
and selection, SteleKit closed and open, a frame from another site, the toolbar button, and an unconnected browser. A save
was repeated with a real AppImage laid out the way Homebrew installs it, while the app ran from its unpacked copy. A
second extension that called the host got "Access to the specified native messaging host is forbidden", and a page has no
`chrome.runtime` at all.
