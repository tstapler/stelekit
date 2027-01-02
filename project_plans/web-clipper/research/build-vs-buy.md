# Build vs buy: web-clipper

**Date**: 2027-01-01. **Answer**: build it, and keep native messaging. Nothing that exists can write a bullet into today's journal, and a fork replaces the small part of the work. Buy one part, later: an article extractor.

**How this was checked**: the code was read at `ad1b0a5`. Package sizes, licences and release dates come from the npm registry, where the files were downloaded and measured. Store listings and vendor docs were read through a page summariser. The source of the other clippers was not read, because GitHub access here covers only this repository. Points marked
*inferred* were not tested.

## What was built, in size

About 450 lines without comments and blanks: 73 of JavaScript, 12 of manifest, 92 for the host, 199 for the install command and browser registration, 71 for the formatter. The extension, the part a clipper would replace, is the smallest piece. The other 360 lines (registration, safe formatting, delivery) are about SteleKit and would be written in any case.

## 1. Existing clippers

SteleKit is under Elastic License 2.0, which forbids offering the software as a hosted service. GPL and AGPL forbid adding such a limit to code they cover, so their code can't go into files licensed this way. A separate extension under its own AGPL licence could still talk to SteleKit, but the repository would then carry two licences. (*Inferred, not legal advice.*)

| Clipper | Licence | State | How it delivers |
|---|---|---|---|
| Obsidian Web Clipper | MIT; name and icons excluded [1] | Active, 1.8.5 of 2026-11-21, 4.5 MB [2] | Clipboard plus an `obsidian://` link [3] |
| MarkDownload | Custom, per its store page [4] | Last release 2022-09 [4] | `.md` download, clipboard, or Obsidian plugin |
| MarkSnip (fork of it) | Not on the store page [5] | Active, 5.3.0 of 2026-09-30 [5] | Same, plus its own local companion app |
| Logseq Quick Capture | MIT [6] | Last release 2023-03 [6] | To Logseq; the listing doesn't say how |
| Joplin clipper | AGPL [7] | Part of Joplin's own repository | To the Joplin app |
| Trilium clipper | GPL-3.0 on its store page [8] | Active, 1.1.1 of 2026-01 [8] | HTTP to the running app, port 37840 [9] |

**Configure one as it is** (Obsidian Web Clipper or MarkSnip saving `.md` files that the user moves into the graph)
- Pros: works today, no code, has article text and Firefox.
- Cons: makes a new page in a file, not a journal bullet; front matter and paragraphs are not an outline; no page-safety rules, no tracking removal, no "saved" answer from SteleKit; Obsidian's asks for access to every site [2].
- **Verdict: Not recommended** as the feature. Fine as a stopgap for someone who wants article text now.

**Fork Obsidian Web Clipper**
- Pros: the only permissive and active candidate; brings templates, highlighting, Firefox and Safari.
- Cons: its delivery has to be replaced by what was built here anyway; needs npm, a bundler and about six libraries, while the requirements rule out a build step; asks for clipboard and all-site access where the built one reads a page only when asked; 4.5 MB of someone else's code to follow; its look would need redoing to fit SteleKit's standards.
- **Verdict: Not recommended** now. Worth another look only if templates or highlighting become goals.

**Fork another**: **Not recommended**. Two are abandoned, two are GPL or AGPL, and MarkSnip's licence must be checked first.

## 2. A hosted or third-party service (Evernote, Notion, Raindrop, Readwise and the like)

- Pros: polished, with phones included.
- Cons: every saved page goes to another company, against "nothing leaves the computer"; needs an account, and a sync back into the graph that SteleKit would still have to build.
- **Verdict: Not recommended.** It fails a stated constraint, so prices were not compared.

## 3. Libraries for the parts

| Part | Candidate | Pros | Cons | Verdict |
|---|---|---|---|---|
| Native messaging host | `com.cosium.web_native_messaging_host`, MIT, 8 stars, last push 2025-09 [10] | Made for exactly this | Replaces some 22 lines (`BrowserHost.kt:104-125`), adds a runtime dependency; the install paths for AppImage and Homebrew remain ours | **Not recommended** |
| Find the article | `@mozilla/readability` 0.6.0, Apache-2.0, no dependencies, one 90 KB file (25 KB gzip) | Firefox's own reader view; can be copied in with no build step | Last release 2025-03; stricter than Defuddle, so it can drop wanted parts [11] | **Recommended** for the article step |
| Find the article | `defuddle` 0.19.13, MIT, 350 KB core, 782 KB full | Keeps more: footnotes, code, maths; can output markdown | Calls itself "very much a work in progress" [11]; 55 releases in 21 months; a minified bundle is hard to review | **Viable**, if Readability does badly on real pages |
| HTML to markdown | `turndown` 7.2.5, MIT, 25 KB | Mature; released 2026-11 | Output is paragraphs, not bullets, and markdown made in the page would have to be checked again | **Viable**, not needed |
| HTML to markdown | `HtmlBlockConverter.kt` with Ksoup, already in the app | No new dependency; gives outline blocks; runs on the trusted side | Needs work first, see below | **Recommended** |
| Menu, notices, formatter | None | | Chrome's own calls; the formatter encodes this app's parser | **Build** |

`HtmlBlockConverter` can't take an article yet. It reads every element with `text()`, which drops links, bold and images (lines 41-80), and it looks only at the direct children of `body` (line 32), so an article inside one `<div>`, which is how Readability returns it, becomes one block. Fixing both also improves pasting from a browser and importing HTML.

## 4. How the extension reaches SteleKit

**Native messaging (built)**
- Pros: Chrome lets in only the listed extension; no port, no token; works while SteleKit is closed; gives an answer; 64 MiB per message [12].
- Cons: needs an install command and one manifest per browser; a JVM start per save (0.3 s, or 2.5 s for an unpacking AppImage, ADR-001); breaks when the program moves; Flatpak and Snap browsers may not reach it; Windows needs registry keys.
- **Verdict: Recommended.**

**HTTP on 127.0.0.1 with a token (#232)**
- Pros: one interface for scripts, other tools and every browser including sandboxed ones; no manifests; fastest when open. #230 itself suggested this route. Trilium uses it [9].
- Cons: nothing answers when SteleKit is closed, so a save fails or the extension needs a queue of its own; a port that pages can probe, so it needs a token, `Origin` and `Host` checks; pairing and a settings screen; a new server to keep safe.
- Correction to ADR-001: Chrome's tightening of local addresses is not a real cost here. Extensions with the right host permission are said to be unaffected, apart from a bug fixed in Chrome 144 [13]. For a server it is a small gain.
- **Verdict: Viable**, and worth building for its own sake. Not as this feature's only route, because of the closed case.

**Custom link, `stelekit://` (the Obsidian way)**
- Pros: one registration serves all browsers, probably sandboxed ones too (*inferred*); starts the app; useful for bookmarklets and scripts. The earlier `desktop-quick-capture` research recommended it for macOS; it was never built.
- Cons: no answer, so the notice could only say "sent"; any page can offer such a link, so each save would need a confirmation; brings the app to the front; long text has to go through the clipboard, which overwrites it. Obsidian's own help page lists Linux cases where only the file name arrives, and a shorter limit without the clipboard [3]. Registering on Linux is manual for an AppImage there [14].
- **Verdict: Not recommended** for saving. Viable later for "open this page in SteleKit".

**Watched download folder**
- Pros: no host and no install command; works closed.
- Cons: SteleKit would trust any file that appears there; the saved text stays in the download list and history; fails when the browser asks where to save each file; no answer; needs a new watcher and a `downloads` permission. (*Inferred.*)
- **Verdict: Not recommended.**

## 5. What this means for the later steps

| Step | What the choice means |
|---|---|
| Article text | Put Readability in the extension, send its HTML, and convert in the app. That keeps page text untrusted until the app checks it, as ADR-001 wants. Needed: the converter fixes above; several blocks per capture (`PendingCaptureFile` holds one text); higher limits (`WebClip.kt:27` 100,000 characters, `BrowserHost.kt:43` 1 MiB, and the capture socket's 64 KB, above which a save goes through the folder and is reported as queued). |
| Images and screenshots | The 64 MiB limit is enough. A capture needs a field for files, or the host writes the image beside the pending capture. `MediaAttachmentService.attachBytes` already exists. HTTP would be easier here, but not by enough to switch. |
| Firefox | The route works, the built host doesn't yet. Firefox passes the manifest path and add-on id, not an origin [15], so `BrowserHost.kt:51` would open the whole app. It also needs `allowed_extensions`, its own folder [16], an add-on id, and `background.scripts`, which raises the minimum Chrome to 121 [17]. About a day of work (*inferred*). |
| Chrome Web Store | The same code can go in: no remote code [18], narrow permissions. It needs a privacy policy and a reason for each permission [19]. **The id is the catch, see below.** |
| Windows | Registry keys plus a console launcher, which the package lacks. The capture socket is treated as Linux and macOS only (`desktop-quick-capture` ADR-001), so every save would be queued. An HTTP API would avoid the registry, not the closed case. |

## 6. Changes to make

1. **Decide the extension id before people install it.** Google's way to share one id between unpacked and store copies is to create the store item first and copy its public key into the manifest [20]. The built key has no private half left (ADR-001, line 34), so the store copy will probably get another id. Either the owner makes an unpublished store item now, or `EXTENSION_ID` (`BrowserConnection.kt:19`, used at line 64 and `BrowserHost.kt:72`) becomes a list. The list is the better fix: it needs no account now, and old unpacked copies keep working.
2. Correct ADR-001: the HTTP row (line 22), and line 37, which says Firefox only needs the same message.
3. Record in ADR-001 that #230 proposed the #232 API as the write path, and why this differs: it must work when closed.

## Sources

[1] https://raw.githubusercontent.com/obsidianmd/obsidian-clipper/master/README.md · [2] https://addons.mozilla.org/en-US/firefox/addon/web-clipper-obsidian · [3] https://obsidian.md/help/web-clipper/troubleshoot · [4] https://addons.mozilla.org/addon/markdownload/ · [5] https://chromewebstore.google.com/detail/marksnip-markdown-web-cli/kcbaglhfgbkjdnpeokaamjjkddempipm · [6] https://addons.mozilla.org/en-US/firefox/addon/logseq-quick-capture · [7] https://discourse.joplinapp.org/t/joplin-web-clipper-license-and-repository/30768 · [8] https://addons.mozilla.org/pl/firefox/addon/trilium-notes-web-clipper · [9] https://docs.triliumnotes.org/developer-guide/concepts/web-clipper · [10] https://awesome.ecosyste.ms/projects/github.com%2Fcosium%2Fweb-native-messaging-host · [11] https://raw.githubusercontent.com/kepano/defuddle/main/README.md · [12] https://developer.chrome.com/docs/extensions/develop/concepts/native-messaging.md · [13] https://groups.google.com/a/chromium.org/g/chromium-extensions/c/pUDh8RiTjJk · [14] https://obsidian.md/help/uri · [15] https://developer.mozilla.org/Add-ons/WebExtensions/Native_messaging · [16] https://developer.mozilla.org/en-US/Add-ons/WebExtensions/Native_manifests · [17] https://developer.mozilla.org/docs/Mozilla/Add-ons/WebExtensions/manifest.json/background · [18] https://developer.chrome.com/docs/webstore/program-policies/mv3-requirements.md · [19] https://developer.chrome.com/docs/webstore/cws-dashboard-privacy.md · [20] https://developer.chrome.com/docs/extensions/reference/manifest/key.md · npm: https://registry.npmjs.org (turndown, @mozilla/readability, defuddle)
