# Research: features

**Date**: 2027-01-01. Judges the built version at `ad1b0a5`. "Read" means read in the code, "ran" means run, "inferred" means
neither. Nothing was tried in a browser or built for this file. Paths: `capture/`, `browser/`, `db/` and the like are under
`kmp/src/{commonMain,jvmMain}/kotlin/dev/stapler/stelekit/`, and `CaptureActivity.kt` is under `androidApp/`.

## 1. What similar clippers do

| Clipper | Where a save lands | Selection and source | Menu | App closed |
|---|---|---|---|---|
| Logseq Quick Capture [1] | The open graph | Title and address, plus the selection if there is one | Not described | Fails: Logseq must be running |
| Obsidian Web Clipper [2][3] | A new note by default; a template can append to the daily note | The selection replaces the page text; the address goes in properties (*) | Toolbar, hotkey, right-click | Starts Obsidian (*) |
| Trilium Web Clipper [4][5] | A child of today's day note, or a chosen inbox | Later clips of a page join the first clip's note | One entry each for selection, page, link, image, screenshot | Fails with a message |
| Notion [6] | A page or database, picked on each save | Whole pages only; address in a URL property | Toolbar popup | Not applicable (web) |
| Joplin [7][8][9] | The notebook picked in the popup | Selection mode; users ask for the address in the note itself | No right-click entries when asked for in 2021 and 2023 | Not checked |
| Raindrop [10][11] | A collection | Bookmark with highlights (*) | Not checked | Not applicable (web) |
| Zotero [12] | The selected collection (*) | "Create Zotero Item and Note from Selection" | Right-click entry | Not checked |

(*) From general knowledge, not checked in a source for this file.

What users ask for or complain about, and what follows for this feature:

- **A right-click entry** for selected text (Joplin [8][9]). The built menu answers this.
- **The source next to the quote**, several quotes in one place (Joplin [7]), and **the quote under the page title** (Logseq
  [13]). The built shape (link, then quoted lines) answers both.
- **A wrong statement about where it went.** Logseq's popup said TODAY while clips went elsewhere [13]; an Obsidian user chose
  "daily note, at the bottom" and nothing appeared [3]. The built notice has this fault in three cases (G1, G2, G3).
- **Duplicates.** Raindrop users want a warning [10]; some want it optional. Raindrop ignores tracking parameters, `www`, and
  the fragment when it compares [11]. Trilium's popup says when a page was already clipped [4].
- **Tags, templates and properties** (Logseq [13], Notion [6]). Out of scope here, and rightly so for a two-click save.
- **Hashtags and brackets in a quote**: one Logseq user wants them kept [13]. SteleKit should still neutralise them, because
  they create references that a stranger wrote (G5). This is a deliberate difference.

## 2. How the other capture paths in the app format and place things (read)

| | Popup (`capture/CaptureController.kt`) | Android share (`CaptureActivity.kt`) | Import from address (`ui/screens/ImportViewModel.kt`) | Web clip |
|---|---|---|---|---|
| Lands | End of today's journal in the chosen graph | Same | A page of its own | End of today's journal, chosen graph |
| Link format | As typed | Title on one line, bare address on the next (`buildShareText`) | Address in `source::`, used to refuse a second import (:387, :469) | `[title](address)` |
| Tracking parameters | Removed on paste | Removed from every link in title and body (:296) | Not removed | Removed from the clip's own address only (`browser/BrowserHost.kt:96`) |
| Whitespace | Untouched | NBSP, space runs and blank-line runs collapsed | Not checked | Same as Android, and indentation is removed too (`capture/WebClip.kt:85`) |
| Links to existing pages | No | Yes, with chips to confirm | Yes | No |
| Names the graph when there are several | Yes: "Saved to X's journal" (:224) | Yes, "Saved to X", with Undo | Not applicable | No: always "Added to today's journal." |
| TODO marker, time stamp | None | None | None | None |

Verdict. Place and target match the popup, which is right. The titled link is better than Android's two lines; the difference
should be recorded as intended, and Android moved to it later. Leaving out automatic page links is right: a stranger's text
should not link into the notes unasked. A `source::` property would be wrong in a journal bullet, since the link is the
source. Tracking cleanup and the wording of the notice should match the other paths and don't.

## 3. Edge cases

| Case | What the code does today | Right? |
|---|---|---|
| PDF tab | The page can't be read, so the menu's own text is used (`background.js:39`). But `tab.url` is preferred over `pageUrl` (`lib/clip.js:15`), and a report says `tab.url` in this event is the viewer's `chrome-extension://` address [14]. Ran `clipFor` with that input: it sends that address, which the host refuses as "not chrome-extension" | **Possibly broken**, needs a real test (G4). The entry may also be missing if `documentUrlPatterns` is matched against the viewer's frame (inferred) |
| `chrome://`, new tab, `about:` | No menu entry. The toolbar button sends an empty address, starts the host, and answers "Only web pages can be saved, not this address." | Refusal right. It should be decided in the extension: an unconnected browser gets the install hint instead (inferred) |
| `file://`, `view-source:`, `data:` page | No entry. The host refuses other schemes (`WebClip.kt:35`), with "not view-source:https." as wording | Right; fix the sentence |
| Web Store pages | The page saves; a selection uses the menu's text, without line breaks | Right |
| Frame from another site | Page address and title are the tab's; a selection loses its line breaks | Acceptable; written down in the code |
| Right-click on a link inside a selection, or on a linked image | Two entries match, so Chrome folds them into a submenu named after the extension [15] | Three steps, not the two clicks in the metrics. Accept and correct the metric |
| Link label | Text of the first link in the page with that address (`lib/clip.js:28`) | Partly: it can be "Read more" from another place, and a linked image has no label. Prefer the longest text, then the image's `alt` |
| Link clicked with no page access | The label falls back to the selected text (`lib/clip.js:18`), which may be a passage elsewhere | Wrong if Chrome reports an unrelated selection (inferred). Drop the fallback |
| `mailto:`, `javascript:`, `data:` link | No entry (`targetUrlPatterns`) | Right |
| `data:` or any image | "Save page" appears and saves the page; images in a selection are dropped | Right for this scope |
| Several ranges | `getSelection().toString()`; Chrome normally keeps one range | Right |
| Selection in a text area | `getSelection()` or else the menu's text | Right (inferred) |
| Selected code | Every line is trimmed, so indentation goes (`WebClip.kt:85`) | A loss for Python or YAML. Keep leading spaces, as NBSP if needed, or record it |
| Over 100,000 characters | Refused with a clear sentence, never cut | Right |
| Over 1 MiB of JSON | The size check throws the "unreadable" error, so the user reads "The extension and SteleKit don't match. Reload the extension" (`BrowserHost.kt:113`, :85). Chrome itself allows 64 MiB [16] | **Wrong message** (G6) |
| 64 KB to 1 MiB, app open | The socket refuses it (`CaptureSocketListener.kt:218`), the folder takes it, added in up to 5 s, and the notice says "in a few seconds" | Right |
| Same page saved twice | Two bullets; `captureId` is new each time | Right for a journal, like the popup. Write it down; a hint is a later step |
| No graph open | Kept on disk. Notice: "It will appear in a few seconds, or when you next open SteleKit." | Kept rightly, message wrong (G3) |
| Encrypted graph open | Refused because a vault *exists*, also when unlocked (`CaptureWriter.kt:171`; the flag is set from the file at `db/GraphManager.kt:460`) | **Never arrives** (G3). The text also stays on disk unencrypted, in a folder only its owner can read |
| Capture graph is another graph and can't be written now | Goes to the share inbox and counts as delivered | Kept, but **the notice is false** (G1) |
| Several graphs | Goes to the default, or to the popup's last choice when "remember last" is on | Right place; the notice must name it (G7) |
| Queued before midnight, replayed after | Open graph: the day of the replay. Other graph: the day of the save, read from the id | **Two rules** (G2) |
| Page without a title | `tab.title` is then the address (inferred), so the "no title" branch (`WebClip.kt:44`) is skipped and the label shows the query with its tracking parameters | Gap (G8) |
| Incognito | Not offered unless the user allows the extension there; then it saves like any page, with no hint | Right: the user opted in twice. Say so in the README |
| Title with brackets, `#230`, macros | Neutralised; a round-trip test covers it | Right |

## 4. Gaps, most serious first

- **G1. "Added to today's journal" when it is only queued.** If the target graph isn't open and its write is deferred (busy,
  refused, no permission), `InboxFallbackAppender.kt:28` returns `Queued`. `ExternalCaptureWriter.kt:67` counts that as safe,
  `CaptureSocketListener.kt:157` answers `OK`, and `BrowserHost.kt:99` turns every `OK` into `written`. This breaks the second
  success metric. Fix: a distinct socket answer for queued, such as `QUEUED <graph>`, with older clients still reading `OK`.
- **G2. The day depends on which graph is open.** `repository/JournalService.kt:106` uses today, while
  `RouterOffGraphRoute.kt:95` uses the day in the `captureId`. `capturedAt` is stored and never read. A page saved on Friday
  evening with the app closed lands on Monday in one graph and on Friday in the other. Fix: pick one rule. Recommendation: the
  day of the save, as the other-graph route and its comment already argue, and say so in the requirements ("the journal of the
  day it was saved"). It needs a date parameter on `CaptureWriter.writeCapture`.
- **G3. Saves that can never arrive are announced as coming.** With an encrypted graph, or after a permanent refusal, the
  file is retried every 5 s for ever with a warning line each time (`PendingCapturePoller.kt:93`), and nobody is told.
  `lib/clip.js:35` promises "a few seconds". Fix: carry the reason in the socket's answer. For an encrypted graph say
  "Not saved" or "Waiting: this graph is encrypted"; for no graph say "Open a graph in SteleKit to add it". Slow the retries
  down, and show waiting captures in the app, as the share inbox does.
- **G4. PDF tabs may not be saveable.** `lib/clip.js:15` and `MENU`. Fix: use the first of `tab.url`, `info.pageUrl` and
  `info.frameUrl` that is http or https, test in a real Chrome with a PDF, and add it to the manual checks in `plan.md`.
- **G5. Quoted text still makes page links and tags.** `WebClip.kt:85` splits `{{` and `((` but leaves `[[Page]]` and `#word`.
  `MarkdownParser.kt:246` turns both into references, so a quoted "fixes #230" does what the title rule (:63) was written to
  stop. The property test checks blocks, properties and dates, not `references`. Requirements item 7 doesn't name links either.
  Fix: neutralise both in `quotedLines`, assert that `references` is empty, and add "page links or tags" to item 7.
- **G6. A huge selection gives the wrong advice** (`BrowserHost.kt:113`). Fix: check the length in the extension before
  sending, and give the host its own "too long" error.
- **G7. The notice doesn't use the app's words or name the graph.** The app says "Saved to today's journal" or "Saved to X's
  journal" (`CaptureController.kt:224`) and "Queued for X" (:206). `lib/clip.js:34` says "Added to today's journal."
- **G8. Tracking parameters survive in labels and quotes.** `BrowserHost.kt:96` cleans only the address. Fix: run
  `TrackingParamStripper.stripInContent` over title and text as Android does, and use the address fallback when the title is
  the address without its scheme.
- **G9. Small.** A cut title can split an emoji (`WebClip.kt:69`). A refusal repeats an odd scheme (`WebClip.kt:35`).

## 5. What the design should keep

One entry per thing, as Trilium does. Link first, quote under it. Refuse rather than cut. Keep the save when the app is closed,
which Logseq and Trilium don't do. Tests to add: G1, G2 with a fixed clock, G5, G8, a PDF event, and an encrypted graph.

## Sources

[1] https://chromewebstore.google.com/detail/logseq-quick-capture/hdpmdgiddmjppbeahnglgagndmahlanc
[2] https://obsidian.md/help/web-clipper/capture
[3] https://forum.obsidian.md/t/the-obsidian-web-clipper-how-do-add-a-webpage-highlight-to-an-existing-note-instead-of-creating-a-new-one/90562
[4] https://docs.triliumnotes.org/user-guide/setup/web-clipper [5] https://www.github.com/zadam/trilium-web-clipper/blob/master/background.js
[6] https://notion.com/help/web-clipper [7] https://discourse.joplinapp.org/t/combine-clip-selection-and-url-in-a-new-web-clipper-option/20384
[8] https://discourse.joplinapp.org/t/web-clipper-via-context-menu-in-browser/15634 [9] https://discourse.joplinapp.org/t/plans-for-right-click-menu-support-in-the-browser/34599
[10] https://better.raindrop.io/feature-requests/p/warn-when-adding-duplicate [11] https://help.raindrop.io/duplicates
[12] https://forums.zotero.org/discussion/133491/create-zotero-item-and-note-from-selection-not-displaying-from-context-menu
[13] https://chromewebstore.google.com/detail/logseq-quick-capture/hdpmdgiddmjppbeahnglgagndmahlanc/reviews
[14] Stack Overflow question 64061385 (2020, older viewer), read in a mirror: https://kaweah.freedombox.rocks/kiwix/stackoverflow.com_en_all_2023-11/questions/64061385/chrome-extension-get-tab-url-in-context-menu-onclicked-event-when-used-on-pdf-
[15] https://developer.chrome.com/docs/extensions/reference/api/contextMenus [16] https://developer.chrome.com/docs/extensions/develop/concepts/native-messaging?hl=en
