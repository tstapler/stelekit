# Research: UX and UI against SteleKit's standards

Question: does every surface of the extension fit the app's standards, and what must change? Checked on 2027-01-01 at `ad1b0a5`.

How: strings read in the code; the eight icon files composited at real size and enlarged on four browser greys, contrast
computed from the brief's colours; web sources linked. Nothing was run in a browser, on macOS or with a screen reader.
"Inferred" marks what was not seen.

Short paths: `bg` = `browser-extension/background.js`, `clip` = `browser-extension/lib/clip.js`, `cli`/`host` =
`kmp/src/jvmMain/.../browser/BrowserExtensionCli.kt`/`BrowserHost.kt`, `popup`/`ctl` = `.../capture/CapturePopupWindow.kt`/`CaptureController.kt`.

## 1. The app's standards that apply

| Topic | Standard | Source |
|---|---|---|
| Name in prose | "SteleKit" in every user-facing string. `stelekit` is only the wordmark and the command | `popup:132,234`; `I18n.kt:12`; `assets/brand/DESIGN_BRIEF.md:26` |
| Saved | "Saved to today's journal"; with two or more graphs "Saved to Work's journal" | `popup:243`; `ctl:222-224`; `VoiceCaptureActivity.kt:290` |
| Queued | Its own word, never "saved": "Queued for Work" | `ctl:206`; `popup:341`; `ShareInboxPanel.kt:75,267` |
| Failed | "Couldn't save ..." plus reason and a way on ("Retry", "Copy text & close"). The text is never lost | `popup:360-361,373-378` |
| Blocked | States the cause and the step: "Vault is locked — open SteleKit to unlock" | `popup:200` |
| Progress | "Saving…" | `popup:336` |
| Style | Sentence case, contractions, "graph", "journal" in lower case. Older places differ ("Today's Journal", `CaptureActivity.kt:793`; "Save failed — ", `:402`) | as listed |
| Notices | In-app notices last 3 s and stay in a history of 50 | `NotificationManager.kt:30,46` |
| Keyboard | Every capture step has a key, and the key is shown on screen | `popup:69-106,349`; `GeneralSettings.kt:95` |
| Icon | Readable at 16×16, flat, no gradient or shadow, palette only, works on any background | `DESIGN_BRIEF.md:14-22,45` |
| Accessibility | WCAG AA; keyboard only, screen reader, 200% zoom, contrast | `docs/accessibility.md:9,29-33` |
| Approval | Owner approves renders on a phone: one labelled image per option, light and dark; stills must say what they can't show; answer recorded | `CLAUDE.md:614-623` |

The approval script renders Compose screens. Menu, notice and terminal renders need their own captures; the journal entry can use the script.

## 2. Each surface compared

**Menu (`clip:7-11`). Fits, two small points.** "Save page / link / selection to SteleKit" uses the app's verb and casing and reads
like Chrome's own "Save link as…".
- Chrome folds two or more matching entries into one parent ([Chrome, context menus](https://developer.chrome.com/docs/extensions/develop/ui/context-menu)).
  Plain page, link or selection shows one entry. A linked image matches two, so it shows "Save to SteleKit ▸" and a third step (inferred from `contexts`).
- With text selected there is no way to save the page from the menu. Obsidian's clipper offers "Save this page" on a selection too
  ([source](https://raw.githubusercontent.com/obsidianmd/obsidian-clipper/main/src/background.ts)). Keep one flat entry here: folding would
  break the two-click goal. The toolbar button covers the page. Answer to the requirements' open question: one entry per thing.

**Icon. Fits at 32, 48 and 128 px, weak at 16 px.** Flat, the right mark, transparent, no shadow. All four files differ from
`assets/brand/png/icon_*.png` (tighter crop) and nothing says how they were made.

| Contrast with | white | grey `#DEE1E6` | dark `#35363A` | dark `#202124` |
|---|---|---|---|---|
| front stele `#928374` | 3.67 | 2.80 | 3.29 | 4.39 |
| back steles `#B8AFA0` | 2.17 | 1.66 | 5.56 | 7.42 |

At 16 px three blocks are visible on all four, but the carved bands become one dark smudge, the back steles fade on white and the plinth
disappears on dark. The brand's own `icon_16.png` has the same flaw, so this is a shared asset problem. WCAG exempts logos from
3:1 ([W3C 1.4.11](https://www.w3.org/WAI/WCAG21/Understanding/non-text-contrast.html)); the brief's 16×16 rule still applies.
Fix: one 16 px drawing aligned to whole pixels, with two 1 px bands or none, used in both places. Chrome asks for 96 px of art in
the 128 px file ([images](https://developer.chrome.com/docs/webstore/images/?hl=en-US)); this art is 104×107.

**Toolbar button (`manifest.json`, `default_title`). One word off.** "Save this page to SteleKit" against the menu's "Save page to
SteleKit". Screen readers speak this title on focus ([Chrome, action](https://developer.chrome.com/docs/extensions/reference/api/action)).

**Notices (`bg:19-47`, `clip:32-48`). Do not meet the standard.**
1. **Queued looks saved.** Both use the title "Saved to SteleKit" (`bg:23`). The app says "Queued". Someone who reads only the title is misled.
2. **"Added to today's journal" can be false.** The app replies OK also when the save only went to its own share queue (`ExternalCaptureWriter.kt:64-69`,
   `CaptureSocketListener.kt:157`), and the host turns every OK into `written` (`host:99`).
3. **The queued promise can be false.** With a locked vault or no graph, the folder replay fails and retries every 5 s with only a log line
   (`ExternalCaptureWriter.kt:51-53`, `PendingCapturePoller.kt`), while the notice says "in a few seconds, or when you next open SteleKit".
4. **Wrong day, not mentioned.** `capturedAt` is stored but never read, and the write goes to the journal of the day it is replayed (`CaptureWriter.kt:56`).
   Friday's save opened on Monday lands in Monday's journal. Use that date, or say so in the notice.
5. **A saved clip can be reported as not saved.** `notify` for success is inside the `try` (`bg:20-27`). If showing it fails, the `catch`
   says "Not saved", and a second try makes a duplicate. If the second notice fails too, nothing is shown.
6. **The graph is not named** when there are several, unlike `ctl:224`. The reply has no field for it (`host:38`).
7. **Gone after 4 s, also from the system's list** (`bg:46`). The app keeps a history. Anyone with Do Not Disturb on, or who reads slowly, has no trace.
8. **No progress.** The target is 1 s, an AppImage takes about 3 s, and delivery may wait 5 s (`host:46`). A second click in that time saves twice.
9. **The main failure asks for a command that can't be copied** from a notice, and a long body may be cut (inferred). Clicking the notice does nothing.
10. **Raw or odd texts.** Unknown errors show Chrome's own English (`clip:47`). `chrome://` gives "Only web pages can be saved, not chrome." (`WebClip.kt:35`).
    "over 100000 characters" lacks a separator and a next step (`:37`). "This SteleKit is older than the extension" also appears when the
    *extension* is the older one (`host:93`). "This extension may not save to SteleKit." (`host:75`) leads nowhere.

**Install command (`cli`). Clear, with gaps.** The order is right and it names the browsers.
- It ends at "choose this folder". Missing: how to paste a path into the picker (`Cmd+Shift+G` on macOS, `Ctrl+L` or `/` in GTK; inferred), pinning the button, and "try it".
- `status` prints "Google Chrome: starts /path" and doesn't check that the path exists, which is the one fault it should find.
- No argument and `--help` print the usage as an error with exit code 1 (`cli:50,98`). One usage line is over 100 characters and wraps at 80 columns.
- "Connected to SteleKit: Google Chrome" is good. Edge, Brave and Vivaldi have their own address names; they redirect `chrome://extensions` (inferred).

**`chrome://extensions` card. Fits.** "Save to SteleKit" and its description are plain and cased right. Say where it goes ("... to today's journal in SteleKit")
and add `homepage_url`, so the card links to help. An unhandled failure in `notify` would put an "Errors" button on this card (inferred).

**Entry in the journal.**
- Page or link: `[title](address)` is tidier than Android sharing, which writes the title and the bare address on two lines (`CaptureActivity.kt:288`). Good.
- Selection: **does not fit.** The app draws a quote as a left accent bar with the marks removed (`BlockquoteBlock.kt:33-58`), but only when the whole
  block is a quote (`MarkdownParser.kt:64`). The entry starts with a link, so it is a normal bullet and shows every `> `. Android's shared text has no marks.

| Option | Looks like | Needs |
|---|---|---|
| A. now: link, then `> ` lines | Literal marks | Nothing |
| B. link, then plain lines | Clean, like Android | Another defence against `- `, `id::` and fences in page text |
| **C. one quote: `> ` lines, last line `> [title](address)`** | Accent bar, source under the quote | The quote-bullet parser fix, and the capture writer setting the quote type |
| D. link bullet, quote as child bullet | Source on top, bar below | The same two, and a writer that adds a child |

Recommend C: one bullet, every line still starts with `>` (so the safety property in `WebClipFormatterTest` holds for the quoted text), and it is what Logseq users
write. It depends on two things. A bullet starting with a multi-line quote loses text when read again (`WebClip.kt:22-24`; `BlockParser.kt:189-212` stops at the
next line's indent, inferred). And `CaptureWriter.kt:75-84` stores every capture as an ordinary bullet, so the marks would show until the page is parsed again.
Until both are fixed, keep A and tell the owner; do not ship C without them.

## 3. What good clippers and platforms do

- **Notices fail silently.** `getPermissionLevel` only reports the extension's own setting ([Chrome, notifications](https://developer.chrome.com/docs/extensions/reference/api/notifications.md)).
  Chrome on Linux asks the desktop's notification service, then the portal; with neither, `Display()` returns early
  ([source](https://chromium.googlesource.com/chromium/src.git/+/lkgr/chrome/browser/notifications/notification_platform_bridge_linux.cc)).
  Whether Chrome then draws its own notice was not confirmed. A switched-off system setting also hid notices without an error
  ([report](https://groups.google.com/a/chromium.org/g/chromium-extensions/c/tm8uKTQungY)). So a system notice must not be the only signal.
- **Badge.** Needs no permission, allows about four characters (Chrome, action). It is seen only if the button is pinned. Raindrop marks saved pages this way
  ([help](https://help.raindrop.io/browser-extension)). Pair it with `action.setTitle`, because a badge alone is colour and a symbol.
- **In-page message.** The click already grants access to the page, so it is possible, follows the app's look and doesn't depend on the system. But the page can see and
  restyle it, learns that it was saved, and PDFs and blocked frames can't show it. Not recommended for this version.
- **Recommended:** system notice, plus badge with title for every outcome. Failures and queued saves stay until dismissed.
- **Keyboard.** The menu works from the keyboard, but reaching a link and opening it takes many steps, and there is no `commands` entry. Obsidian ships `Alt+Shift+O` for a
  quick clip ([help](https://obsidian.md/help/web-clipper/capture)). A command also grants page access
  ([activeTab](https://developer.chrome.com/docs/extensions/develop/concepts/activeTab)). Shortcuts need Ctrl or Alt, can clash silently and can be changed by the user
  ([commands](https://developer.chrome.com/docs/extensions/reference/api/commands)).
- **Screen reader, large text, dark mode.** Menu, button and system notices are drawn by the browser or system and follow its settings. Status must reach people without moving
  focus ([W3C 4.1.3](https://www.w3.org/WAI/WCAG22/Understanding/status-messages.html)); reading of system notices by Orca or VoiceOver is untested. Any help page we add is ours: AA contrast, both themes, 200% zoom.
- **Mental model.** "Save" in a browser means "done". "Save link as…" makes a file, so "to SteleKit" in each entry matters. Toolbar means "this page".

Jobs: (1) keep this page for later without leaving it; (2) keep this passage with its source; (3) keep a link I haven't read; (4) know it is safe, without checking; (5) when it isn't, know the one thing to do.
Jobs 1 and 3 work. 2 works but looks wrong. 4 and 5 are where the notices fall short.

States to cover: first use, unconnected; saving; saved; queued, closed; queued, locked or no graph; program moved; version mismatch; nothing selected; not a web page; text too long; notices off.

## 4. Changes, most important first

**Must, before the owner is asked to approve**
1. Separate results. Title "Saved to today's journal" (or "Saved to Work's journal" with several graphs), body the page title. Title "Queued for SteleKit", body
   "It will be added when you next open SteleKit." Title "Couldn't save to SteleKit", body reason and step.
2. Make them true. Let the socket answer written or queued, with graph name and reason, and pass it on in `BrowserClipReply`. For a locked vault: "Unlock your vault in SteleKit to add it."
3. Move the success notice out of the `try`, and catch errors from `notify` itself.
4. Second signal: badge `…` while saving, then `✓`, `wait` (queued) or `!`, with the same words in `action.setTitle`; clear `✓` after some seconds. Ignore a repeat of the same save while one runs.
5. Don't clear queued and failed notices. Stop removing saved ones, or keep them at least 10 s.
6. Journal look of a selection: render A and C (light, dark) for the owner. Plan the quote fix first if C is chosen.
7. Keyboard: a command "Save page or selection to SteleKit", suggested `Alt+Shift+S`, listed in the README and install output with `chrome://extensions/shortcuts`. Check clashes on Linux layouts and in Edge.

**Should, in this pull request**
8. Clicking a failure notice opens a small bundled help page with the command, a Copy button and the steps; AA, light and dark.
9. Reword: "Only web pages (http or https) can be saved."; "Select less text: the limit is 100,000 characters."; "Reload Save to SteleKit in chrome://extensions." when the extension is older;
   a plain sentence for unknown errors, with Chrome's text only in the log.
10. Queued saves go to the day they were made (`capturedAt`), or the notice says "to the journal of the day you open SteleKit".
11. Install output: path hint per system, "3. Pin it", "4. Right-click a page and choose Save page to SteleKit". `status`: "Google Chrome: connected" or "program missing, run install again". `--help` exits 0; usage within 80 columns.
12. Redraw the 16 px icon for both the brand folder and the extension; record the source of the extension's files.

**Could, later**
13. Toolbar title "Save page to SteleKit"; description names the journal; `homepage_url`.
14. Settings text "Sharing and quick capture ... add to this graph's journal" (`GeneralSettings.kt:117`) should name browser saves, since they follow it.
15. Drop `image`, `video` and `audio` from the page entry where a link is also there, if the owner dislikes the submenu.

**Renders for approval** (one image each, light and dark): menu on a page, a link, a selection and a linked image; the three notices; toolbar with each badge; the 16 px icon on both themes;
the extension card; terminal output; journal entry for page and selection (A, C). Real captures of Chrome's menu and notices need a person's desktop; label any mock-up as one.
