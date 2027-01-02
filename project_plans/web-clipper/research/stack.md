# Stack research: web-clipper

**Date**: 2027-01-01. **Judges**: the built version on `feat/chrome-save-extension`.

## Sources and how sure this is

- `developer.chrome.com` and `learn.microsoft.com` are blocked from this session, so the live pages were **not** read. Used instead: Chromium's own source on its GitHub mirror (`main`, version 162, and the tags 115, 116 and 143), and Google's archived source of the docs site (2023). For behaviour, the source is the stronger evidence; for policy wording and anything announced after 2023, check the live page once.
- **Verified** means read in source or run here with OpenJDK 21. **Inferred** is marked. No browser was started and nothing ran on macOS.
- Base address for `cr:` paths below: https://github.com/chromium/chromium/blob/main/

## Verdict

Native messaging with `sendNativeMessage`, one process per save, is the right stack. No API it uses is deprecated. The framing, the host manifest, the permission list and `minimum_chrome_version` are correct. What needs fixing is one macOS folder, JVM output on stdout, error messages that name the wrong cause, and the menu on macOS.

## Manifest V3

| Topic | Fact | Built version |
|---|---|---|
| Minimum version | `notifications.create` and `clear` return promises from Chrome 116; at tag 115 they don't (diff of `notifications.idl`). `sendNativeMessage` already does at 116. | 116 is the right floor. Don't lower it. |
| Service worker lifetime | 30 s idle, 5 min per event ([archived docs](https://github.com/GoogleChrome/developer.chrome.com/blob/main/site/en/docs/extensions/mv3/service_workers/service-worker-lifecycle/index.md)). A native messaging channel, including the one-shot kind, holds a strong keepalive until it closes (`cr:extensions/browser/api/messaging/message_service.cc`, `OpenChannelToNativeAppImpl`). | Safe for a 5 s delivery. The 4 s `setTimeout` is inside the idle window. No keepalive trick or `connectNative` needed. |
| `activeTab` + `scripting` | A menu click or toolbar click grants the tab's own site only. A frame from another site rejects. | Handled by the fallback in `readPage`. No host permissions: keep it so. |
| `contextMenus` | Items persist, so creating them in `onInstalled` is the documented pattern. | Right. |
| Menu grouping | An extension gets **one** top-level slot. Two or more matching items become a submenu named after the extension (`cr:chrome/browser/extensions/context_menu_matcher.cc`, `AppendExtensionItems`). | Selected text that is a link, or an image inside a link, shows "Save to SteleKit > Save link to SteleKit", which repeats the name and adds a step. |
| `page` context | Matches only when there is no link, selection, editable field or media (`cr:chrome/browser/extensions/context_menu_helpers.cc`, `ExtensionContextAndPatternMatch`). | See defect 3. |
| `commands` | Chrome adds an unassigned shortcut for the toolbar action by itself (`commands_handler.cc`, `MaybeSetActionDefault`). | Users can already set a key in `chrome://extensions/shortcuts`. No manifest change; mention it in the README. |
| `notifications` | `requireInteraction` keeps a notice until dismissed (default false). The system can suppress notices, and `create` doesn't report that (inferred). | The notice is the only feedback. See defect 9. |
| i18n | Needs `_locales` and `default_locale`. | Skip. The app has no translated strings either. |
| `key` | Gives an unpacked copy a fixed id. | Right, and a test checks it. A store listing gets its own key, so either register the store's public key here first or let `EXTENSION_ID` become a list (inferred). |

## Native messaging

- **Framing**: 32-bit length in native byte order, then UTF-8 JSON. Host to browser is limited to 1 MiB; browser to host is far larger (64 MiB is the figure in Chromium's own comment). `BrowserHost` is right on both.
- **Arguments**: the origin is always the first argument, with a trailing slash. Windows adds `--parent-window`. `--reconnect-command` comes only if the host manifest opts in, which ours doesn't (`cr:chrome/browser/extensions/api/messaging/launch_context.cc`).
- **Lifetime**: the first message is the reply and the channel then closes. A host that is still alive is killed 2 s later (`cr:base/process/kill_posix.cc`). The host exits at once, so this is fine. If the browser quits while an AppImage is still unpacking, that save is lost with no notice (inferred).
- **Working folder** is the launcher's folder. On macOS, Chrome disclaims responsibility, so privacy prompts would name SteleKit, not Chrome. `~/.stelekit` needs none (inferred).
- **Error texts** (`native_message_host.cc`, `launch_context.cc`):

| Chrome says | Real causes |
|---|---|
| "Specified native messaging host not found." | no manifest, bad manifest, relative path, **launcher file is gone**, or policy `NativeMessagingUserLevelHosts` is off |
| "Failed to start native messaging host." | the file exists but can't be executed |
| "Native host has exited." | it ended without a reply, e.g. an uncaught exception |
| "Error when communicating with the native messaging host." | bad framing, or a broken pipe |
| "...disabled by the system administrator." | `NativeMessagingBlocklist` |

- **Policies** that stop this feature: `NativeMessagingBlocklist`/`Allowlist`, `NativeMessagingUserLevelHosts`, `ExtensionDeveloperModeSettings` (since 128), `DeveloperToolsAvailability` (`cr:components/policy/resources/templates/policy_definitions/`).

## Host manifest folders (per user)

Chromium looks in `<user data folder>/NativeMessagingHosts`, then in a system folder (`cr:chrome/common/chrome_paths.cc`). Chrome names come from `chrome_paths_linux.cc`, `chrome_paths_mac.mm` and `docs/user_data_dir.md`. Brave, Edge and Vivaldi were compared with [KeePassXC's installer](https://github.com/keepassxreboot/keepassxc/blob/develop/src/browser/NativeMessageInstaller.cpp), and Brave on Linux also with [brave-core](https://github.com/brave/brave-core/blob/master/chromium_src/chrome/common/chrome_paths_linux.cc).

| Browser | Linux, under `~/.config` | macOS, under `~/Library/Application Support` | Built |
|---|---|---|---|
| Chrome | `google-chrome` | `Google/Chrome` | right |
| Chrome Beta | `google-chrome-beta` | `Google/Chrome Beta` | **macOS missing** |
| Chrome Dev | `google-chrome-unstable` | `Google/Chrome Dev` | **macOS missing** |
| Chrome Canary | `google-chrome-canary` | `Google/Chrome Canary` | **both missing** |
| Chrome for Testing | `google-chrome-for-testing` | `Google/Chrome for Testing` | **macOS wrong** |
| Chromium | `chromium` | `Chromium` | right |
| Brave | `BraveSoftware/Brave-Browser` | same | right (stable only) |
| Edge | `microsoft-edge` | `Microsoft Edge` | right (stable only) |
| Vivaldi | `vivaldi` | `Vivaldi` | right (stable only) |

On Linux, Chrome reads `CHROME_CONFIG_HOME` before `XDG_CONFIG_HOME`; rare, skip it. "Folder exists" also matches a browser that was uninstalled, so "Connected" can be untrue.

**Flatpak and Snap**: these keep their data elsewhere, so `install` says "Found no Chrome or Chromium browser", which is confusing where Chromium is a Snap. The way out on Linux is [xdg-native-messaging-proxy](https://github.com/flatpak/xdg-native-messaging-proxy), a separate service a browser must opt into. No evidence was found that Chromium uses it. Detect `~/snap/chromium` and `~/.var/app/<id>` and say that this browser isn't supported (folder names inferred).

## Unpacked extensions today

- Since **Chrome 134** an unpacked extension works only **while Developer mode stays on**; turning it off disables it ([Chromium announcement](https://groups.google.com/a/chromium.org/g/chromium-extensions/c/cTdMVtxxooY), [a developer's report](https://underpassapp.com/news/2025/3/3.html)). The install text and both guides only say to turn it on.
- Branded Chrome dropped `--load-extension` in **137** ([thread](https://groups.google.com/a/chromium.org/g/chromium-extensions/c/aEHdhDZ-V0E)). "Load unpacked" is unaffected. Automated tests need Chrome for Testing or Chromium.
- No announced end of "Load unpacked" was found. Unpacked extensions never update themselves: the user repeats `install` and presses reload. A later option is for the host's reply to carry the unpacked version so that the extension calls `chrome.runtime.reload()` itself (inferred, needs a test).

## JVM side

- `jpackage.app-path` is set by the launcher itself in JDK 21 ([source](https://github.com/openjdk/jdk/blob/jdk-21-ga/src/jdk.jpackage/share/native/applauncher/JvmLauncher.cpp)). A small jpackage image built here received the origin argument, stdin and stdout correctly.
- **stdout**: `System.setOut` can't redirect what the JVM itself prints. JDK 21 logs its warnings to stdout by default (`java` man page: `-Xlog:all=warning:stdout`). Reproduced: with one JVM warning, stdout was `[0.000s][warning][pagesize] ...REPLY`, which Chrome reads as a huge length and rejects. With `-Xlog:disable -Xlog:all=warning:stderr`, stdout was only `REPLY`.
- **Startup**: a trivial jpackage app took about 110 ms here. jpackage ships no class data archive by default. Adding one saved about 30 ms and cost 25 MB, so it isn't worth it for the 1 s target. Measure the real app before tuning.

## Defects, most important first

1. `BrowserConnection.kt:104`: Chrome for Testing on macOS is `Google/Chrome for Testing`, not `Google/ChromeForTesting` (that spelling is only in the system-wide folder). Fix the string and add a test that lists the folders.
2. `kmp/package-desktop.sh:103-111` with `BrowserHost.kt:62`: a JVM warning on stdout breaks the reply, after the save may have been done, so the user saves twice. Add `--java-options "-Xlog:disable"` and `--java-options "-Xlog:all=warning:stderr"`.
3. `lib/clip.js:8`: on macOS a right-click on text selects the word first (`cr:third_party/blink/renderer/core/editing/editing_behavior.h`, `ShouldSelectOnContextualMenuClick`), so "Save page" is absent wherever there is text and only "Save selection" shows, with one word (effect inferred). The same item is absent on a link or an editable field everywhere. Settle it in the design: one "Save to SteleKit" entry, or "Save page" in more contexts at the price of a submenu.
4. `BrowserHost.kt:84,87`: failures go to stderr, so to Chrome's own log. Line 97 logs nothing. The requirement is SteleKit's log folder. Use `FileLogSink`, without page text or address.
5. `BrowserHost.kt:113` with `:85`: a selection over 1 MiB gets "The extension and SteleKit don't match. Reload the extension". Cut or refuse it in `clip.js` above 100,000 characters, and give the size its own error in the host.
6. `BrowserHost.kt:82`: the decoder is strict, so a newer extension that adds a field fails before the `protocol` check and gets the wrong advice. Decode with `ignoreUnknownKeys = true`. `BrowserHost.kt:93-94`: an **older** extension is told "This SteleKit is older than the extension". Compare which side is older.
7. `background.js:19-28`: `notify` for a saved page is inside the `try`. If showing the notice fails, the user is told "Not saved" although it was. Keep only the save in the `try`.
8. `lib/clip.js:41-46`: a moved SteleKit gives "host not found", so the "If it was moved" text never shows for it. Merge both causes into one message. Recognise "disabled by the system administrator" and "Error when communicating" too.
9. `background.js:24,26`: a failure notice disappears by itself and has no second channel. Set `requireInteraction: true` for failures and a badge on the toolbar button (`chrome.action.setBadgeText`), cleared on the next success.
10. `BrowserExtensionCli.kt:71`, `README.md:107`, `docs/install.md:36`, `browser-extension/README.md:10`: say that Developer mode must stay on.
11. `BrowserConnection.kt:91-109`: add Canary on Linux, and Beta, Dev and Canary on macOS.
12. `BrowserHost.kt:81-89`: only two exception types become a reply. Anything else ends the process and shows "SteleKit couldn't be started". Catch `Exception` at this boundary, log it and reply.
13. `BrowserExtensionCli.kt:59`: name Flatpak and Snap browsers as unsupported instead of "Found no Chrome".
14. `Main.kt:87`: set `java.awt.headless=true` here, as the `sketch` branch does, so no library can start a window or a Dock icon (precaution, no failure seen).

Still to check on real systems: macOS at all, a branded Chrome, Edge and Vivaldi, and the live Chrome docs for any policy change after 2023.
