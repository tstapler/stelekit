// Service worker: puts three items in the right-click menu and hands what was clicked to SteleKit.
//
// SteleKit is reached through Chrome's native messaging (HOST): Chrome starts the installed `stelekit` binary and talks
// to it over its standard input and output. Nothing listens on a port, and only this extension's id may use the host.

import { HOST, MENU, clipFor, describeFailure, describeSaved, readFromPage } from "./lib/clip.js";

const SAVED_NOTICE_MS = 4000;

chrome.runtime.onInstalled.addListener(() => {
  chrome.contextMenus.removeAll(() => {
    for (const item of MENU) chrome.contextMenus.create(item, () => void chrome.runtime.lastError);
  });
});

chrome.contextMenus.onClicked.addListener((info, tab) => save(info, tab));
chrome.action.onClicked.addListener((tab) => save({ menuItemId: "page", pageUrl: tab.url }, tab));

async function save(info, tab) {
  try {
    const fromPage = info.menuItemId === "page" ? {} : await readPage(info, tab);
    const reply = await chrome.runtime.sendNativeMessage(HOST, clipFor(info, tab, fromPage));
    if (reply?.ok) await notify("Saved to SteleKit", describeSaved(reply), SAVED_NOTICE_MS);
    else await notify("Not saved to SteleKit", reply?.error ?? "SteleKit gave no answer.");
  } catch (e) {
    await notify("Not saved to SteleKit", describeFailure(e));
  }
}

/** The menu event has the selection without its line breaks and no link text, so both are read from the page itself. */
async function readPage(info, tab) {
  try {
    const [injected] = await chrome.scripting.executeScript({
      target: { tabId: tab.id, frameIds: [info.frameId ?? 0] },
      func: readFromPage,
      args: [info.linkUrl ?? null],
    });
    return injected?.result ?? {};
  } catch {
    return {}; // PDF viewer, another site's frame: the menu event's own text is used instead.
  }
}

async function notify(title, message, clearAfterMs) {
  const id = await chrome.notifications.create({ type: "basic", iconUrl: "icons/128.png", title, message });
  if (clearAfterMs) setTimeout(() => chrome.notifications.clear(id), clearAfterMs);
}
