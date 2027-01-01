# UX design: web-clipper

**Date**: 2027-01-01. **Covers**: plan.md Phase 3 and the words that Phase 1 makes true. **Status**: proposed, waits for the owner's answer on the renders (section 8).

Strings in `code` are final. `{subject}`, `{graph}` and `{cmd}` are filled in. Nothing here was seen in a running browser. What a browser or system
does with a notice, a badge or a shortcut is taken from `research/ux.md` and `research/stack.md` unless marked "inferred".

## 0. Settled: where the first plan was wrong on UX

| # | The plan said | Problem | Change |
|---|---|---|---|
| D1 | 3.2: the toolbar button saves the selection if there is one | With text selected, no way is left to save the page. On a Mac a right-click on text selects a word, so a look at the menu followed by the button would save one word. Requirement 1 says the button saves the page | The **button always saves the page**. Only the **shortcut** prefers a selection |
| D2 | 3.1: a click on the failure notice opens the help page | With system notices off there is no notice to click, so "!" on the button is a dead end | One more entry, `Help`, in the button's own right-click menu (`contexts: ["action"]`) |
| D3 | 3.3: "the install command with a Copy button" | `stelekit` isn't on the path after a `.deb`, `.rpm` or AppImage install (`docs/install.md`), so the copied command fails | `install` writes this computer's command beside the page, which then shows only that one; else one command per way of installing |
| D4 | 1.3: a folder that can't be written answers `queued`; glossary: `Unwritable` is a refusal that needs the user | The two contradict each other, and "queued" promises something that may never come | The save waits in the waiting folder and is tried again every few seconds while SteleKit runs, so `queued` with the graph's name is true. If it lasts over 5 minutes, the app says why |
| D5 | 1.3: an encrypted graph answers an error | True only while SteleKit runs. When it is closed the answer is "queued", and the refusal at the next start is seen by nobody. The same holds for "no graph" | Keep the file, and show one notice in the app that stays (section 3, last row). The drain tries again when the Settings choice or the open graph changes. Cost: until then the text lies unencrypted in the waiting folder, which only its owner can read |
| D6 | 3.1: three results | A fourth exists: no answer, or the program ended early. The save may be there, and "couldn't save" would cause a second copy | A notice of its own after 15 s: look first, then save again |
| D7 | 3.1: nothing is shown while saving, except the badge | The first save after a start took 2.4 s in tests, an AppImage about 3 s, and the button isn't pinned at first | `Saving…` as a notice only after 2 s, replaced by the result |
| D8 | 3.1: "Queued for SteleKit" always | The app says "Queued for Work" | Use the graph's name when the answer has it and there are several graphs |

Also: "two clicks" can't hold where two entries match (a linked image, a selected link). That is three, and the success metric should say so.
Not taken over from `research/ux.md`: "Unlock your vault" (an encrypted graph is refused when unlocked too), queued notices that stay until dismissed
(nothing is asked of the person), and a button that stays marked `wait` (it would soon be untrue).

## 1. Right-click menu

One matching entry is shown flat. Two are folded by the browser under the extension's name.

```
One match:   │ ▣ Save page to SteleKit │        Two matches:   │ ▣ Save to SteleKit  ▸ │ Save link to SteleKit │
                                                                                      │ Save page to SteleKit │
```

| Where | Entry | Saves |
|---|---|---|
| Link (http, https) | `Save link to SteleKit` | Link text and its address |
| Selected text | `Save selection to SteleKit` | The text with the page's link |
| Page, image, video, sound | `Save page to SteleKit` | Title and address of the tab |
| Two of these at once | `Save to SteleKit` (the extension's name), then the entries above, in this order: what was pointed at comes before the page | The one chosen |
| The toolbar button | `Help` (new, D2) | Nothing; opens `help.html` |

- No entry on browser pages, files, `mailto:` links and empty text fields. That is intended: the menu offers only what works.
- On a Mac, a right-click on text selects a word, so only the selection entry shows. The help page says to use the button for the page.

## 2. Toolbar button and shortcut

Icon: the three steles, one 16 px drawing aligned to whole pixels (Story 3.4). Badge: a sign or word first, colour second. The name keeps saying what
the button does, with the last result after it, because a screen reader reads only this.

| State | Badge | Badge colour, white text | Title (tooltip and spoken name) | Ends |
|---|---|---|---|---|
| Ready | none | | `Save page to SteleKit` | |
| Saving | `…` | `#665D53`, 6.5:1 | `Save page to SteleKit (saving…)` | With the result |
| Saved | `✓` | `#3B7174`, 5.5:1 | `Save page to SteleKit (saved to today's journal)` or `(saved to {graph}'s journal)` | After 10 s |
| Queued | `wait` | `#8A5300`, 6.3:1 | `Save page to SteleKit (queued)` | After 10 s |
| No answer (D6) | `?` | `#8A5300`, 6.3:1 | `Save page to SteleKit (no answer, look in today's journal)` | As failed |
| Failed | `!` | `#B3261E`, 6.5:1 | `Save page to SteleKit (last save failed, right-click for help)` | At the next save, or when its notice or the help page is opened |

The colours are the app's muted, primary, warning and error colours for light surfaces, used in both themes. The state shows in every tab, since a save
can end after the person has moved on. If `wait` is cut off at the real size (check in the render), use `+`, and change this table.

**Shortcut**: suggested key `Alt+Shift+S` (`Option+Shift+S` on a Mac). Its name in `chrome://extensions/shortcuts`: `Save selected text, or the page, to SteleKit`.
Chrome lists its own row for the button there too, without a key. Chrome doesn't say when a key is taken; where Alt+Shift switches the keyboard layout it may
not arrive (inferred), so the help page names the place to change it. A selection of only spaces counts as none.

## 3. Notices

Title: the result, in the app's words. Message: what was saved, or the reason and the next step. `{subject}` is the page's title; for a link its text, else
its address without `https://`; for a selection `Selected text from "{page title}"`, so the shortcut's choice can be seen. It is cut at 80 characters with `…`.
`{graph}` is cut at 20. With one graph it is never named. A `+` is a new line.

| State | Title | Message | Stays | Click |
|---|---|---|---|---|
| Saving, only after 2 s | `Saving…` | `{subject}` | Until the result | Closes |
| Saved, one graph | `Saved to today's journal` | `{subject}` | As the system does | Closes |
| Saved, several graphs | `Saved to {graph}'s journal` | `{subject}` | As the system does | Closes |
| Queued, SteleKit is closed | `Queued for SteleKit` | `It goes in today's journal when you next open SteleKit.` + `{subject}` | As the system does | Closes |
| Queued for a graph that has to be opened first | `Queued for {graph}` | `It goes in today's journal when you next open {graph}.` + `{subject}` | As the system does | Closes |
| Queued, the page is busy or SteleKit is starting | `Queued for SteleKit` or `Queued for {graph}` | `It goes in today's journal as soon as SteleKit is ready.` + `{subject}` | As the system does | Closes |
| Encrypted graph, several graphs | `Couldn't save to SteleKit` | `{graph} is encrypted. Pick another Default capture graph in Settings, then save again.` | Until dismissed | Closes |
| Encrypted graph, the only one | `Couldn't save to SteleKit` | `Your graph is encrypted. Add another one, make it the Default capture graph, then save again.` | Until dismissed | Closes |
| No graph | `Couldn't save to SteleKit` | `No graph is open. Open or add a graph in SteleKit, then save again.` | Until dismissed | Closes |
| Queue can't be written | `Couldn't save to SteleKit` | `SteleKit couldn't write to the disk. Check that it isn't full, then save again.` | Until dismissed | Closes |
| Not connected, or SteleKit moved | `Couldn't save to SteleKit` | `This browser can't find SteleKit. Click this notice to see how to connect it.` | Until dismissed | `help.html#connect` |
| SteleKit doesn't start | `Couldn't save to SteleKit` | `SteleKit couldn't be started. Click this notice to see how to fix it.` | Until dismissed | `help.html#connect` |
| Blocked by an administrator | `Couldn't save to SteleKit` | `Your administrator has blocked the connection to SteleKit. Only they can allow it.` | Until dismissed | Closes |
| SteleKit too old | `Couldn't save to SteleKit` | `This extension needs a newer SteleKit. Update SteleKit, then save again.` | Until dismissed | Closes |
| Extension too old | `Couldn't save to SteleKit` | `This extension is older than SteleKit. Click this notice to see how to update it.` | Until dismissed | `help.html#update` |
| Selection too long | `Couldn't save to SteleKit` | `The selection is too long. Select up to 100,000 characters, then save again.` | Until dismissed | Closes |
| Address too long | `Couldn't save to SteleKit` | `This address is too long to save. Copy what you need into SteleKit instead.` | Until dismissed | Closes |
| Page that can't be saved | `Couldn't save to SteleKit` | `This page can't be saved. Only web pages (http or https) can.` | Until dismissed | Closes |
| No text selected | `Couldn't save to SteleKit` | `No text is selected. Select some text, then save again.` | Until dismissed | Closes |
| No answer in 15 s, or ended early (D6) | `SteleKit didn't answer` | `It may still be saved. Look in today's journal before you save it again.` | Until dismissed | Closes |
| Anything else | `Couldn't save to SteleKit` | `Something went wrong. Save again, or click this notice for help.` | Until dismissed | `help.html` |
| **In the app**, a queued capture that is refused later (D5) | none | `A capture is waiting: {graph} is encrypted. Choose another Default capture graph in Settings.`, with one graph `A capture is waiting: your graph is encrypted. Add another one and make it the Default capture graph in Settings.`, or `A capture is waiting. Open or add a graph to keep it in.` | Until dismissed | As other app notices |
| **In the app**, a capture that waits over 5 minutes | none | `A capture is waiting: ` and the reason with a way out, one text per reason in `HeldCaptureNotices.kt` | Until dismissed | As other app notices |

- Saved and queued notices share one id, so the system's list keeps the newest only. The older one is cleared first, because some desktops change a notice in place without showing it again. Each failure has its own id, so a later success can't hide it.
- The extension clears no other notice by itself, except `Saving…`. Chrome's own English error text goes to the extension's console only.
- If a notice can't be shown, the badge still is, and the result doesn't change. The same save clicked twice while it runs is sent once; the badge shows `…`.

## 4. Help page (`help.html`)

One column, 40 rem at most, system font. Headings are h1, then h2. Colours are the app's: light `#F5F0E8`, text `#3C3836` (10.2:1), links and buttons `#3B7174`
(4.9:1, white on it 5.5:1); dark `#282828`, `#EBDBB2` (10.8:1), `#89A99D` (5.8:1, `#282828` on it 5.8:1). Command boxes `#EDE8DC` and `#3C3836`.

```
Save to SteleKit                                                             h1; tab title "Save to SteleKit: help"
  Save pages, links and selected text to today's journal in SteleKit.
Connect this browser                                                         h2 #connect
  Do this if SteleKit can't be found or started, for example after you moved it.
  1. Open SteleKit, then save your page again. If you moved or updated SteleKit, that is enough.
  2. If that doesn't help, run the command that fits how you installed SteleKit in a terminal:
     Homebrew                                    [stelekit browser-extension install                        ] (Copy)
     Debian, Ubuntu, Fedora or openSUSE package  [/opt/stelekit/bin/stelekit browser-extension install      ] (Copy)
     AppImage (use the path of your own file)    [/path/to/SteleKit.AppImage browser-extension install      ] (Copy)
  3. Save your page again. You don't need to restart the browser.
  A browser installed through Flatpak or Snap can't start SteleKit. Use one installed another way.
Update the extension                                                         h2 #update
  1. Run the command above again.
  2. Open chrome://extensions and press the reload arrow on "Save to SteleKit".
Ways to save                                                                 h2, a list
  Right-click a page, a link or selected text and choose the SteleKit entry.
  Click the SteleKit button in the toolbar to save the page. To see it, click the puzzle piece and pin "Save to SteleKit".
  Press Alt+Shift+S (Option+Shift+S on a Mac) to save selected text, or the page if nothing is selected.
  If the keys do nothing, choose others at chrome://extensions/shortcuts.
  On a Mac, a right-click on text selects a word. To save the whole page, use the button.
Where your saves go                                                          h2
  To the end of today's journal, in the Default capture graph from SteleKit's Settings, or else in the graph that is open.
  If SteleKit is closed, the save is kept on this computer and added when you next open it. Nothing is sent over the internet.
If you see no notices                                                        h2
  Allow notifications for your browser in your system's settings. The button also shows each result: ✓ saved, wait queued, ? no answer, ! failed.
```

`Copy` is spoken as `Copy the command for Homebrew` (or the other label). After it, shown and spoken: `Copied` for 3 s, or `Couldn't copy. Select the command and press
Ctrl+C.` (`Cmd+C` on a Mac).

## 5. Command line

`{cmd}` is the full path of the running program (D3), in quotes if it has a space. Lines are at most 80 columns; only a path or a command may be longer, and it has its own line.

```
$ stelekit browser-extension install
Connected to SteleKit:
  Google Chrome
  Brave
Can't be connected (a Snap or Flatpak browser isn't allowed to start SteleKit):
  Chromium

Now add the extension, once in each browser:
  1. Open chrome://extensions
  2. Turn on "Developer mode". Leave it on, or the extension stops working.
  3. Click "Load unpacked", press Ctrl+L, paste this folder and press Enter:
     /home/you/.stelekit/browser-extension
  4. Try it: right-click a page and choose "Save page to SteleKit".

Updating? Press the reload arrow on "Save to SteleKit" in chrome://extensions.

$ stelekit browser-extension status
Google Chrome: connected
Brave: SteleKit isn't where it was. Connect it again:
  /opt/stelekit/bin/stelekit browser-extension install
This doesn't show whether the extension is added. See chrome://extensions.

$ stelekit browser-extension remove
Disconnected from SteleKit:
  Google Chrome
The extension's files are deleted. Your notes are unchanged.
To finish, press "Remove" on "Save to SteleKit" in chrome://extensions.

$ stelekit browser-extension --help
Usage: stelekit browser-extension <command>

Save pages, links and selected text from your browser to SteleKit.

  install         Connect your browsers and unpack the extension.
                  Run it again after you move or update SteleKit.
  status          Show which browsers are connected.
  remove          Disconnect your browsers and delete the unpacked extension.

  --host <path>   With install: the full path of the SteleKit program.
  --help          Show this text.
```
| Case | Text (errors to stderr, exit 1) |
|---|---|
| Mac, step 3 | `3. Click "Load unpacked", press Cmd+Shift+G, paste this folder, press Enter:` |
| Status or remove, nothing connected (exit 0) | `No browser is connected. To connect one, run:` + `{cmd} browser-extension install`; remove: `No browser was connected.` |
| No browser found | `Found no Chrome, Chromium, Brave, Edge or Vivaldi.` + `Start your browser once, then run this again.` |
| Only Snap or Flatpak found | The "Can't be connected" lines, then `Use a browser installed another way.` |
| Program path unknown | `Can't tell where SteleKit is installed. Add its full path:` + `stelekit browser-extension install --host /path/to/stelekit` |
| `--host` is not a full path, or not a program | `"{path}" isn't a full path. Start it with a slash.`; `"{path}" isn't a program that can be started.` |
| Disk full, or a folder that isn't the user's | `Couldn't write to {path}.` + `Check that the disk isn't full and that the folder is yours, then run this again.` |
| No command, or an unknown one | `Choose a command: install, status or remove.`; `There is no command "{word}".`; both then the `--help` text |
| Windows | `The browser extension doesn't work on Windows yet.` |

Results are in words, never in colour.

`--capture-text` uses the same words: `Saved to today's journal.`, `Queued. It goes in today's journal when you next open SteleKit.`, or `Couldn't save: ` and the reason.

## 6. Card in `chrome://extensions`

Name `Save to SteleKit`. Description `Right-click a page, a link or selected text to add it to today's journal in SteleKit.` Icon: the 128 px file with the art in
96 px, as Chrome asks. No "Errors" button may appear after any outcome in section 3.

## 7. Entry in the journal

```
Page or link (both options)         A. link, then > lines (possible today)   C. one quote, source last (recommended)
• How stone lasts                   • How stone lasts                        • ▎The carving is deeper than
  (link colour, opens the page)       > The carving is deeper than             ▎it looks.
                                      > it looks.                              ▎How stone lasts   (link colour)
```

Stored: a page or link is `[{title}]({address})`; without a title the label is the address without `https://` and query. Selection A is that link, then each line as
`> {line}`, an empty line as `>`. Selection C is the quoted lines, then `> [{title}]({address})`.

- **C** is how the app draws a quote: accent bar, no marks. In **A** the marks are shown as text, which doesn't meet the app's look. Both keep a page's text inert.
- **C must not ship** before the parser reads a bullet that starts with a multi-line quote without losing text, and the writer stores it as a quote. Until then ship A.
  C also changes requirement 2 (source first), so it is the owner's choice. Old entries stay as they are.
- The `id::` line of a save is never visible in the app. An entry has no time, tag or "saved from Chrome" text, like the other ways to capture.

## 8. Flows and errors

- **First time** (about 2 minutes): run `install` → add the folder in Chrome → right-click a page, `Save page to SteleKit` → `Saved to today's journal`.
- **Save a page, link or selection**: right-click → entry → badge `…` → notice and badge within 1 s. Two clicks, focus and scroll position don't move. Button: one click.
- **By keyboard**: `Alt+Shift+S` anywhere on the page; or Tab to a link, menu key or `Shift+F10`, arrows, Enter.
- **SteleKit closed**: the same two clicks → `Queued for SteleKit` → open SteleKit → the entry is in the journal of the day it was saved. Nothing to confirm.
- **Not connected**: `Couldn't save to SteleKit` → click the notice, or right-click the button and `Help` → Copy → run it → save again.

Way out of every failure (the texts are in section 3):

| What goes wrong | Way out |
|---|---|
| Not connected, moved, doesn't start | Help page with the command (from the notice, or `Help` on the button), then save again |
| Versions differ | The notice names the older side: update SteleKit, or the two steps at `#update` |
| Graph encrypted, missing or not writable; disk full | Settings, `Add a graph`, the folder or the disk, then save again. Found only after SteleKit opens: the save is kept and added once that is done |
| Too long, nothing selected, page can't be saved | Select less, select again or copy by hand. For a browser page nothing was lost |
| No answer | Look in the journal, save again if it is missing |
| Administrator blocks it | Ask them; the app's own quick capture still works |
| Notices off, shortcut taken, Copy refused | Badge, title and `Help`; the menu or button; the command is selectable text |

**Owner approval** (`CLAUDE.md`, "send renders"): one picture per option, light and dark: menu on a page, link, selection, linked image; the six badge states; 16 px icon; the saved, queued,
encrypted and not connected notices; help page; command output; extension card; journal entry for a page, and A against C. Drawn pictures are labelled so.
Stills can't show timing, sound, the screen reader or the keyboard. Answer and date: _open_.

## 9. Acceptance criteria

How: **T** automated test, **R** render, **M** by hand in a real Chrome.

- **UX-1** (M) A page, link or selection is saved in 2 clicks, a page with the button in 1, selected text with the shortcut in 1 key press. A linked image takes 3 clicks. Focus, selection and scroll position don't change.
- **UX-2** (T) The three entries and `Help` have exactly the strings in section 1. A linked image shows the submenu. Nothing is offered on `chrome://` pages or `mailto:` links.
- **UX-3** (T) With text selected, the button saves the page and `Alt+Shift+S` saves the text. With none, or only spaces, the shortcut saves the page.
- **UX-4** (T) Two quick clicks on the same entry send one save; the journal has one bullet.
- **UX-5** (T) Every row of section 3 gives exactly its title and message. In Chrome no title is over 40 characters and no message over 100, before `{subject}` is added and with a 20 character graph name.
- **UX-6** (T) "Saved" is used only when the host answered `written`. A closed SteleKit and each waiting reason give "Queued". No answer in 15 s gives `SteleKit didn't answer`.
- **UX-7** (T) With one graph no name is shown. With two, the saved notice names the one that has the bullet. A `{subject}` of 300 characters is cut at 80 with `…`, and no emoji is split.
- **UX-8** (M) Each failure stays until dismissed, and a later success doesn't remove it.
- **UX-9** (T) Badge and title match section 2 in each state. `✓` and `wait` are gone after 10 s; `!` and `?` stay until the next save, or until their notice or the help page is opened.
- **UX-10** (T) If showing the notice fails after a save, the badge is `✓`, and no failure is shown.
- **UX-11** (M) With system notices off, all results can be told apart from the badge, also in a grey-scale screenshot, and the help page is 2 clicks away. Badge text is readable at 100% on light and dark toolbars and has 4.5:1 or more.
- **UX-12** (M) Saving while SteleKit is closed, with an encrypted graph set, ends in the app's own notice at the next start, not in silence.
- **UX-13** (M) From the "not connected" notice to a copied command takes 2 clicks. Each command runs as copied (AppImage: after the path is filled in).
- **UX-14** (M) The help page works by keyboard alone: Tab order follows the page, focus is always visible, Enter and Space press Copy.
- **UX-15** (M) Orca or VoiceOver reads the help page's headings in order, "Copy the command for Homebrew, button", and "Copied" after the press without moving focus.
- **UX-16** (M) The help page at 200% zoom and at 320 px width: nothing is cut, nothing scrolls sideways, a long command wraps in its box.
- **UX-17** (T, R) The help page follows the system's light or dark setting. Text has 4.5:1 or more, button edges and focus 3:1 or more, and buttons keep their edges in a forced-colours mode.
- **UX-18** (T) `#connect` and `#update` exist, and each notice opens the right one. With scripts off all text and commands can still be read.
- **UX-19** (M) All menu entries can be reached and chosen with the keyboard. The shortcut is listed at `chrome://extensions/shortcuts` under the name in section 2.
- **UX-20** (M) A screen reader says the button's title with the last result. Whether it reads the system notice is tested with Orca and VoiceOver, and the answer is written down.
- **UX-21** (T) No line of `install`, `status`, `remove` or `--help` is over 80 columns, apart from lines that hold only a path or a command.
- **UX-22** (T) `--help` ends with 0. No command, an unknown command and every error end with 1 and say the next step.
- **UX-23** (T) `status` says `SteleKit isn't where it was` for a browser whose registered program is gone, and the printed command fixes it.
- **UX-24** (M) Someone who hasn't seen the extension gets from `install` to a first saved page with the printed steps only, on Linux and on a Mac.
- **UX-25** (M) The card shows the name and description in section 6, and no "Errors" button after a saved, a queued and a failed save.
- **UX-26** (R) The 16 px icon shows three slabs at 100% on Chrome's light and dark menu and toolbar.
- **UX-27** (T, R) A page or link is one bullet with one link. A selection looks like the option the owner chose, in light and dark and with large text. No `id::` is visible.
- **UX-28** (T) All strings say "SteleKit" in prose, use sentence case, and contain no dash as punctuation.
