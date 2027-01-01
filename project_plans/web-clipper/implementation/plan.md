# Plan: save to SteleKit from Chrome

| Part | Where | Tests |
|---|---|---|
| Menu, page reading, notices | `browser-extension/` | `bun test browser-extension/tests` (also a CI step) |
| Web text to one safe bullet | `capture/WebClip.kt` (commonMain) | `WebClipFormatterTest` |
| Native messaging host | `browser/BrowserHost.kt` (jvmMain) | `BrowserHostTest` |
| `stelekit browser-extension install`, `status`, `remove` | `browser/BrowserConnection.kt`, `BrowserExtensionCli.kt` | `BrowserExtensionCliTest` |
| Delivery to the right graph, once | `capture/ExternalCaptureWriter.kt`, `CaptureWriter.kt` | `ExternalCaptureWriterTest`, `CaptureDeliveryDedupIntegrationTest` |

The extension's files are bundled by `//browser-extension:browser_extension_resources`. A new file goes there and in
`BrowserExtensionFiles.NAMES`. A change to the message needs a new `protocol` number on both sides.

## Check by hand before a release (no automated test drives Chrome)

1. Install a packaged build, run `stelekit browser-extension install`, load the folder it prints.
2. With SteleKit open, save a page, a link and a selection of two paragraphs. Each shows up in today's journal at once.
3. Close SteleKit, save a page, start it again: the page is there once.
4. Not yet done anywhere: macOS, a desktop session with its own notification service, a real Homebrew or `.deb` install, and Chrome's own
   (not "for Testing") build.
