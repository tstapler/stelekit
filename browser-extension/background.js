// Service worker: takes a click or a key press, hands what was chosen to SteleKit and says what became of it.
//
// SteleKit is reached through Chrome's native messaging (HOST): Chrome starts the installed `stelekit` binary and talks
// to it over its standard input and output. Nothing listens on a port, and only this extension's id may use the host.

import { HOST, MENU, clipFor, readFromPage } from "./lib/clip.js";
import { BADGES, failure, outcomeOf, reasonFor, subjectOf } from "./lib/messages.js";

const SLOW_MS = 2_000; // The first save after SteleKit was started or updated can take this long.
const PATIENCE_MS = 15_000;
const READ_MS = 1_000;
const BADGE_MS = 10_000;

/** Saves on their way, so a double click is one save. */
const running = new Set();
let badgeTimer;

chrome.runtime.onInstalled.addListener(() => {
  chrome.contextMenus.removeAll(() => {
    for (const item of MENU) chrome.contextMenus.create(item, () => void chrome.runtime.lastError);
  });
});

chrome.contextMenus.onClicked.addListener((info, tab) => (info.menuItemId === "help" ? openHelp("") : save(info, tab)));
chrome.action.onClicked.addListener((tab) => save({ menuItemId: "page" }, tab));
chrome.commands.onCommand.addListener((command, tab) => command === "save" && saveSelectionOrPage(tab));

async function saveSelectionOrPage(tab) {
  setBadge(BADGES.saving);
  const { selection } = await readPage(tab, null);
  await save({ menuItemId: selection?.trim() ? "selection" : "page", selectionText: selection }, tab);
}

async function save(info, tab) {
  setBadge(BADGES.saving);
  const fromPage = info.menuItemId === "link" || info.menuItemId === "selection" ? await readPage(tab, info) : {};
  const clip = clipFor(info, tab, fromPage);
  if (!clip) return show(failure("not-a-web-page"));

  const key = JSON.stringify(clip);
  if (running.has(key)) return;
  running.add(key);
  const subject = subjectOf(clip);
  const slow = setTimeout(() => notify("saving", { title: "Saving…", message: subject }), SLOW_MS);
  try {
    await show(outcomeOf(await send(clip), subject));
  } finally {
    clearTimeout(slow);
    chrome.notifications.clear("saving");
    running.delete(key);
  }
}

/** SteleKit's answer, or one in the same form when there is none. */
async function send(clip) {
  try {
    return await within(PATIENCE_MS, chrome.runtime.sendNativeMessage(HOST, clip), { status: "failed", reason: "unanswered" });
  } catch (error) {
    console.info(`SteleKit wasn't reached: ${error}`); // Not console.error: Chrome would add an "Errors" button to the card.
    return { status: "failed", reason: reasonFor(error) };
  }
}

/** What [work] gives, or [otherwise] when that takes longer than [ms]. */
async function within(ms, work, otherwise) {
  let timer;
  const patience = new Promise((resolve) => (timer = setTimeout(() => resolve(otherwise), ms)));
  try {
    return await Promise.race([work, patience]);
  } finally {
    clearTimeout(timer);
  }
}

/**
 * The menu event has the selection without its line breaks and no link text, so both are read from the page itself: from
 * the frame that was clicked, or for the shortcut ([info] is null) from the first one that has a selection.
 */
async function readPage(tab, info) {
  try {
    const reading = chrome.scripting.executeScript({
      target: info ? { tabId: tab.id, frameIds: [info.frameId ?? 0] } : { tabId: tab.id, allFrames: true },
      func: readFromPage,
      args: [info?.linkUrl ?? null],
      injectImmediately: true, // Chrome waits for the page to finish loading otherwise.
    });
    const frames = await within(READ_MS, reading, []);
    const results = frames.map((frame) => frame.result ?? {});
    return results.find((r) => r.selection?.trim()) ?? results[0] ?? {};
  } catch {
    return {}; // PDF viewer, another site's frame, a browser page: the menu event's own text is used instead.
  }
}

async function show(outcome) {
  setBadge(outcome.badge);
  const passes = outcome.state === "written" || outcome.state === "queued";
  if (passes) badgeTimer = setTimeout(() => setBadge(BADGES.ready), BADGE_MS);
  // Good news replaces itself. A failure keeps a notice of its own, so that a later success can't hide it.
  const id = passes ? "saved" : `failed:${outcome.help ?? "none"}:${crypto.randomUUID()}`;
  if (passes) await chrome.notifications.clear(id); // Some desktops change a notice in place without showing it again.
  await notify(id, { title: outcome.title, message: outcome.message, requireInteraction: !passes });
}

/** The badge shows the result too, so a notice that can't be shown changes nothing about the save. */
async function notify(id, options) {
  try {
    await chrome.notifications.create(id, { type: "basic", iconUrl: "icons/128.png", ...options });
  } catch (error) {
    console.info(`No notice: ${error}`);
  }
}

chrome.notifications.onClicked.addListener((id) => {
  chrome.notifications.clear(id);
  if (!id.startsWith("failed:")) return;
  const part = id.split(":")[1];
  if (part === "none") setBadge(BADGES.ready);
  else openHelp(part);
});

function openHelp(part) {
  setBadge(BADGES.ready);
  chrome.tabs.create({ url: chrome.runtime.getURL("help.html") + part });
}

function setBadge({ text, color, title }) {
  clearTimeout(badgeTimer);
  chrome.action.setBadgeText({ text });
  chrome.action.setTitle({ title });
  if (!color) return;
  chrome.action.setBadgeBackgroundColor({ color });
  chrome.action.setBadgeTextColor({ color: "#FFFFFF" });
}
