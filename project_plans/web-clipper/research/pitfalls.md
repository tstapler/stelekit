# Research: pitfalls

**Date**: 2027-01-01. **Judged**: the built version on `feat/chrome-save-extension` (#876).
**Verified** means run here against the compiled classes or the packaged launcher (`jpackage`, Linux). **Inferred** means read
from code or documents only. macOS and a branded Chrome were not available. File names are short: `WebClip.kt`, `BrowserHost.kt`,
`BrowserConnection.kt` and so on, all added by this branch unless a path is given.

## Main result

The design avoids the known disasters of this kind of product: no content script, no message listener, no path, command or
library name in the message, an id list that Chrome enforces, and a closed message format. The formatter keeps a page from
adding bullets, properties, queries, embeds and dates. One defect must be fixed before the merge: **a page title of about
290 characters can hang the host and, as selected text, the app itself, again at every start.**

## Defects found

| # | Where | Severity | What happens |
|---|---|---|---|
| D1 | `parsing/InlineParser.kt:156`, `:380`; reached from `WebClip.kt:55` | **High** | Exponential time on unclosed emphasis |
| D2 | `MarkdownEngine.kt` (`UrlLinkNode`, `ImageNode`), `BlockViewer.kt:79`, `TableBlock.kt:114` | Medium | `[text](file:///...)` in a selection opens any scheme when clicked |
| D3 | `PendingCapturePoller.kt:98`, `CaptureSocketListener.kt:161`, `FileLogSink.kt` | Medium | The text of a capture can land in the log file |
| D4 | `BrowserHost.kt:82`, `:93-94` | Medium | A newer or older extension gets the wrong advice |
| D5 | `BrowserHost.kt:113`, `clip.js:20` (`clipFor`) | Medium | A very long selection is reported as a version mismatch |
| D6 | `BrowserHost.kt:84`, `:87` | Medium | The log that the requirements ask for does not exist |
| D7 | `PendingCapturePoller.kt:87`, `CaptureSocketListener.kt:156` | Medium, latent | Strict JSON can lose a queued save after an update |
| D8 | `BrowserConnection.kt:132-143` | Low | The AppImage script can leave its temp folder behind |
| D9 | `BrowserHost.kt:81-89` | Low | An unexpected exception ends the host with no reply |
| D10 | `CaptureSocketListener.kt` `MAX_PAYLOAD_BYTES` (64 KiB) | Low | A selection over about 64 KB always takes the folder, even with the app open |
| D11 | `WebClip.kt:69`, `:108` | Low | A cut title can end in half an emoji; some invisible characters stay |
| D12 | `WebClip.kt:85` | Low, a choice | `[[Page]]` and `#tag` in a selection stay live |
| D13 | `BrowserConnection.kt:27-34`, `:128-143` | Low | New files take the umask, so a loose umask lets others change code that runs |
| D14 | `WebClipFormatter` tests and ADR-001 | Design | The store version cannot have this id, and the host accepts only one (see "Id and key") |

**D1, verified.** Each run of `*`, `_`, `~~` or `==` with its own length looks for its partner to the end of the line, fails,
and goes back; the ones inside it do the same, so the time doubles per opener. Input: for i = 1, 2, 3...: `"*"×i + "_"×i + "~"×(i+1)`.

- 116 characters: 0.7 s. 144: 4.1 s. 175: over 15 s. A 286-character title: the real launcher still ran at full CPU after 12 s
  with no reply, so the user sees no notice.
- The same line in a selection passes the host, which does not parse selections, and is stored. `MarkdownParser` and the
  renderer then parse it. `22` runs of stars alone took 1.4 s per parse. The app would freeze on that journal until the line
  is removed from the file by hand (the freeze in the window is inferred; the parse time is measured).
- **Fix**, tried in a copy: remember the start of each opener that failed, as `failedLinkStarts` already does for `[`. The title
  then takes 11 ms, and 200,000 random samples gave the same result as the old parser. Add a test with a time limit.
- Also measured: one line of 10,000 `[` takes 1.6 s and grows with the square, so 50,000 or more takes over 6 s. Cap a stored
  line (for example 10,000 characters, then a new `> ` line), or make `hasMatchingLabelClose` and `parseAutoLink` linear.
- As a second guard, give the host its own deadline and let `background.js` show a notice when no reply comes in about 10 s.

- **D2, by reading.** `onUrlClick` hands the address to `LocalUriHandler.openUri` unchecked. Table cells already refuse this
  (`FormulaCellDisplay.kt:71-77`, `isSafeCellUrl`). A stranger writes both the label and the address, for example
  `[Read the full article](smb://host/share)`. It was there before, but this feature is what brings strangers' text in. Use the
  same check in `BlockViewer` and `TableBlock`, and in `HtmlExporter.kt:221`.
- **D3, exception text verified.** The message of a kotlinx decoding error ends with `JSON input: {"captureId":"1","text":"my private
  clinic page",...}`. Both places log the exception, `FileLogSink` writes its stack trace unredacted, and the log file is `rw-r--r--`.
  Log the class name and the path only. `BrowserHost.kt:84` is right to keep only the first line.
- **D4, verified.** `Json` refuses unknown fields, so a protocol-2 message with a new field never reaches the protocol check: the
  user is told to reload the extension when SteleKit is the old side. An extension with protocol 0 is told "Update SteleKit" when
  the extension is the old side. Read `protocol` first with `ignoreUnknownKeys = true`, then compare with `<` and `>`.
- **D5, verified.** A selection over 1 MiB (select all on a long page) gets "The extension and SteleKit don't match. Reload the
  extension", and the host ends without reading the message. Chrome reports a failed write as "Error when communicating with the
  native messaging host" [1][2], for which `describeFailure` has no text. Check the length in `clipFor` and say "too long" there,
  and read and drop the rest of the message in the host before answering.
- **D6, by reading.** The requirements say the host logs each failed save to SteleKit's log folder. It writes to stderr, and nothing
  in `browser/` adds a `FileLogSink`. Chrome passes stderr on to its own, which for an app started from a menu is lost or goes to
  the system journal. Add the sink only when a save fails, so a good save opens no file.
- **D7, by reading.** The app runs for weeks, the host is a new process each time, so after an update a new host talks to an old
  app. If `PendingCaptureFile` ever gains a field, the old app answers `ERR`, and its poller renames the queued file to `.failed`.
  Nothing reads `.failed`, so a save that the notice called successful is missing. Ignore unknown fields in both readers now,
  before the format changes.
- **D8, verified with a stand-in.** 2 s after the reply Chrome sends SIGKILL to the process it started [2][3], here the shell, whose
  `trap` then does not run. Killing the script left its temp folder with the unpacked copy. Remove old ones at the next start.
- **D9, verified.** Any exception except `IOException` and `SerializationException` gives no reply, and the notice says "SteleKit
  couldn't be started". Catch everything in `serve`, log it, and answer. An `AccessDeniedException` shows only a path, no cause.
- **D11, verified.** `label.take(299)` can cut a surrogate pair, and the file gets a `?`. U+061C, U+2060, U+00AD, U+2028, U+2029 and
  U+0080 to U+009F stay. No markup acted through them. (Keep U+200C and U+200D: some scripts and emoji need them.)
- **D12, verified.** `see [[Secret Page]] and #230` in a selection gives the references `Secret Page` and `230`, so a stranger's text
  shows up under the owner's page, and the tag that the title rule avoids (`WebClip.kt:64`) comes back. Keep or neutralise, but
  decide it and write it down.

## Security lessons from others, and where this stands

| Lesson | Source | Here |
|---|---|---|
| WebEx (CVE-2017-3823): the content script passed page events to the host, which loaded the library and called the functions they named | [4], [5] | No content script, no `onMessage`, no `externally_connectable`. Only text fields. **Keep it so** |
| Evernote Web Clipper (CVE-2019-12592): a script in every frame took commands by `window.postMessage`, giving script access to any site | [6] | Code is injected once, after a click, in one frame, and takes no messages |
| A recent survey found page to script to background to host chains, one with a library path in the message | [7] | Same answer. The article names no products, so treat it as a pattern only |
| Native messaging is not a secure channel, and any local program can start the host | Chromium FAQ [8] | The requirements put same-user programs out of scope. `origin` (`BrowserHost.kt:51`, `:72`) is a check against mistakes, not a proof |

- **Rule for the plan**: the message never holds a path, command, graph name or setting. Images and tags will tempt someone.
- **The folder in the home directory**: an unpacked extension is not signed, and Chrome runs whatever is in
  `~/.stelekit/browser-extension` after the next load. A same-user program that can write there gains more than the notes: it could
  add permissions and read pages (inferred). Chromium puts local programs outside its threat model [8]. Create the folder and the script
  with owner-only modes (D13), have `status` compare the files with the bundled ones, and have `remove` delete them. Only a store
  version closes this.
- **stdout**: nothing but the reply was printed, and the JVM's "Picked up JAVA_TOOL_OPTIONS" goes to stderr. Verified.

## Id and key

- `key` in the manifest gives any copy of the extension this id; that is how Chrome means it [8][9]. The id says "a copy of our
  manifest", no more. Someone must still load that copy in developer mode.
- The Web Store makes its own key unless the first upload carries the private one [10 (developers' reports)]. ADR-001 says the private
  half was thrown away, so **the store version will have another id**. Until everyone has moved, the host must accept two ids, in
  `allowed_origins` and in `serve`. `EXTENSION_ID` is a single constant today. Make it a list, and say so in the ADR.

## Reliability

- **Service worker**: it stops after 30 s without events or 5 min in one call [11]. The page does not name `sendNativeMessage`. The
  host needs under 6 s, so this is fine as long as D1 is fixed. The 4 s timer that clears a notice is inside the 30 s.
- **Cold start**: 2.4 s the first time, then 0.3 s (verified), so the first save after a boot misses the 1 s target in silence.
- **Environment**: the host worked with an empty environment, with Chrome's folders in `LD_LIBRARY_PATH` (Chrome's start script
  sets that [12]) and with a `TMPDIR` that does not exist. Java takes the home folder from the user database, not from `HOME`. Verified. The
  AppImage script does need `sh` and `mktemp` in `PATH`.
- **The profile folder**: Chrome looks under its *user data* folder [1], so a Chrome with `--user-data-dir`, or `install` run with
  another `XDG_CONFIG_HOME` (a Snap terminal), is not connected (inferred). Name the searched folder when none is found.
- **AppImage**: a new file name breaks the manifest. `status` should check that the path exists (`BrowserExtensionCli.kt:84`).
- **Updating**: the unpacked copy changes only when `install` runs again, and Chrome uses it only after a reload. Old
  extension with new app is thus the normal state, which is why D4 matters.
- **Partial reads and two saves at once**: handled (`readMessage`, one id per host, one write at a time, atomic moves).
- **Lost reply**: after 5 s the same id goes to the folder. Between the two, an edit or removal of that bullet by the user may be
  undone by the replay (`JournalAppender` finds the row by id only). Not tested here; the plan should test it.

## Markup: what was tried

These stayed plain quoted text in one bullet, without properties or children: `TODO`, `[#A]`, `# Heading`, code fences, tables,
`#+BEGIN_QUERY`, `:PROPERTIES:`, `id::`, `collapsed:: true`, `---`, `$$x$$`, `<script>`, `{{query}}` in six forms, `((id))`,
`SCHEDULED:` and `DEADLINE:` with line breaks, U+2028 and U+2060 between the parts. `TODO` and `[#A]` are still drawn in colour. An image in a
selection is drawn as a link, not loaded, so it cannot report that the note was opened. Not checked: how Logseq reads the same file.
The fuzz test uses at most 12 pieces, so it misses D1.

## Sources

1. https://developer.chrome.com/docs/extensions/develop/concepts/native-messaging
2. https://chromium.googlesource.com/chromium/src/+/b10aeebcea9a9a49e357138077acd4011815920c/chrome/browser/extensions/api/messaging/native_message_process_host.cc
3. https://chromium.googlesource.com/chromium/src/+/9ea3eef8c71f16e0fdd69dd7916fd94de161d0f8/base/process/kill_posix.cc
4. https://www.exploit-db.com/exploits/41148
5. https://www.kb.cert.org/vuls/id/909240
6. https://guard.io/labs/critical-vulnerability-discovered-in-evernotes-chrome-extension
7. https://mallory.ai/stories/01a06624-7e74-72c9-b682-a72ab994bd49
8. https://chromium.googlesource.com/chromium/src/+show/a74a18c375fc27db8e1b8690a438df9e94de1151/extensions/docs/security_faq.md
9. https://developer.chrome.com/docs/extensions/reference/manifest/key
10. https://groups.google.com/a/chromium.org/g/chromium-extensions/c/x_NBS6_-NKs
11. https://developer.chrome.com/docs/extensions/develop/concepts/service-workers/lifecycle
12. https://chromium.googlesource.com/chromium/src/+/ef290da170d481d1ef1c9ca4e11d156cfaf09afe/chrome/installer/linux/common/wrapper
