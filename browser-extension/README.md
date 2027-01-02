# Save to SteleKit (Chrome extension)

Right-click a page, a link or selected text to add it to today's journal in SteleKit.

## Install

1. Run `stelekit browser-extension install`. It connects the Chrome-family browsers it finds and prints a folder.
   From a `.deb` or `.rpm`, the command is `/opt/stelekit/bin/stelekit`. From an AppImage, it is the AppImage's own file.
2. Open `chrome://extensions`, turn on **Developer mode** and leave it on, click **Load unpacked** and paste that folder's path
   (press Ctrl+L first, on a Mac Cmd+Shift+G): the folder is a hidden one.

It works on Linux and macOS, also while SteleKit is closed: the save is added the next time it starts.
Browsers installed through Flatpak or Snap can't start SteleKit. The extension's own help page (right-click its button,
**Help**) has the command for your computer and the steps to update.

After updating SteleKit, restart it, run the command again and press the extension's reload arrow.
`stelekit browser-extension remove` disconnects the browsers and deletes the unpacked files.

## Work on it

Load this folder directly; its id is the same. Each release carries the extension as `SteleKit-<version>-chrome-extension.zip`,
packed by `scripts/ci/package-browser-extension.py` from the files listed in `BUILD.bazel`. Chrome reads the menu again only after you press the reload arrow.
Run the tests with `bun test browser-extension/tests`. How it works and why, and every text it shows: `project_plans/web-clipper/`.
