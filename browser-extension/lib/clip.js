// What is saved. Plain data in, plain data out, so tests run it without a browser (`bun test browser-extension/tests`).

export const HOST = "dev.stapler.stelekit";
const PROTOCOL = 1;
const WEB_PAGES = ["http://*/*", "https://*/*"];

/** One per kind of save. Chrome folds two that match at once (a linked image) under the extension's name. */
export const MENU = [
  { id: "link", title: "Save link to SteleKit", contexts: ["link"], targetUrlPatterns: WEB_PAGES },
  { id: "selection", title: "Save selection to SteleKit", contexts: ["selection"], documentUrlPatterns: WEB_PAGES },
  { id: "page", title: "Save page to SteleKit", contexts: ["page", "image", "video", "audio"], documentUrlPatterns: WEB_PAGES },
  { id: "help", title: "Help", contexts: ["action"] },
];

const isWebAddress = (url) => /^https?:\/\//i.test(url ?? "");

/**
 * The message for SteleKit, or null where there is no web page to save. It is raw page content: SteleKit checks it and
 * turns it into markdown.
 *
 * Chrome names a page in several places. In a PDF tab some of them are its viewer's own, so the first web address counts.
 */
export function clipFor(info, tab, fromPage = {}) {
  const url = info.menuItemId === "link" ? info.linkUrl : [tab?.url, info.pageUrl, info.frameUrl].find(isWebAddress);
  if (!isWebAddress(url)) return null;
  const title = tab?.title ?? "";
  switch (info.menuItemId) {
    case "link":
      return { protocol: PROTOCOL, kind: "link", url, title: fromPage.linkText || info.selectionText || "", text: "" };
    case "selection":
      return { protocol: PROTOCOL, kind: "selection", url, title, text: fromPage.selection || info.selectionText || "" };
    default:
      return { protocol: PROTOCOL, kind: "page", url, title, text: "" };
  }
}

/** Runs inside the page, so it must not use anything outside its own body. */
export function readFromPage(linkUrl) {
  const link = linkUrl && [...document.querySelectorAll("a[href]")].find((a) => a.href === linkUrl && a.innerText.trim());
  return { selection: String(window.getSelection() ?? ""), linkText: link ? link.innerText : "" };
}
