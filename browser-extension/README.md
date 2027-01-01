# Save to SteleKit (Chrome extension)

Right-click a page, a link or selected text to add it to today's journal in SteleKit.

## Install

1. Run `stelekit browser-extension install`. It connects the Chrome-family browsers it finds and prints a folder.
   From a `.deb` or `.rpm`, the command is `/opt/stelekit/bin/stelekit`. From an AppImage, it is the AppImage's own
   file; if you start that one with `APPIMAGE_EXTRACT_AND_RUN=1`, close SteleKit first and use it here too.
2. Open `chrome://extensions`, turn on **Developer mode**, click **Load unpacked** and choose that folder.

It works on Linux and macOS, also while SteleKit is closed: the save is added the next time it starts.
Browsers installed through Flatpak or Snap may not be able to start SteleKit.

After updating SteleKit, run the command again and press the extension's reload arrow to get the new extension. The old
one keeps working until then, unless SteleKit's file has moved.
`stelekit browser-extension remove` disconnects it.

## Work on it

Load this folder directly; its id is the same. Chrome reads the menu again only after you press the reload arrow.
Run the tests with `bun test browser-extension/tests`. How it works and why: `project_plans/web-clipper/`.
