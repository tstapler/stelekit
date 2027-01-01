// Everything here is plain data in, plain data out, so tests run it without a browser (`bun test browser-extension`).

export const HOST = "dev.stapler.stelekit";
const PROTOCOL = 1;
const WEB_PAGES = ["http://*/*", "https://*/*"];

export const MENU = [
  { id: "page", title: "Save page to SteleKit", contexts: ["page", "image", "video", "audio"], documentUrlPatterns: WEB_PAGES },
  { id: "link", title: "Save link to SteleKit", contexts: ["link"], targetUrlPatterns: WEB_PAGES },
  { id: "selection", title: "Save selection to SteleKit", contexts: ["selection"], documentUrlPatterns: WEB_PAGES },
];

/** The message for SteleKit. It is raw page content: SteleKit checks it and turns it into markdown. */
export function clipFor(info, tab, fromPage = {}) {
  const page = { url: tab?.url ?? info.pageUrl ?? "", title: tab?.title ?? "" };
  switch (info.menuItemId) {
    case "link":
      return { protocol: PROTOCOL, kind: "link", url: info.linkUrl, title: fromPage.linkText || info.selectionText || "", text: "" };
    case "selection":
      return { protocol: PROTOCOL, kind: "selection", ...page, text: fromPage.selection || info.selectionText || "" };
    default:
      return { protocol: PROTOCOL, kind: "page", ...page, text: "" };
  }
}

/** Runs inside the page, so it must not use anything outside its own body. */
export function readFromPage(linkUrl) {
  const link = linkUrl && [...document.querySelectorAll("a[href]")].find((a) => a.href === linkUrl && a.innerText.trim());
  return { selection: String(window.getSelection() ?? ""), linkText: link ? link.innerText : "" };
}

export function describeSaved(reply) {
  return reply.status === "written"
    ? "Added to today's journal."
    : "It will appear in a few seconds, or when you next open SteleKit.";
}

export function describeFailure(error) {
  const reason = String(error?.message ?? error);
  // Chrome's wording for a host that is not registered, or registered for another extension id.
  if (/host not found|host is forbidden/i.test(reason)) {
    return "This browser isn't connected to SteleKit yet. In a terminal, run: stelekit browser-extension install";
  }
  if (/host has exited|failed to start/i.test(reason)) {
    return "SteleKit couldn't be started. If it was moved or updated, run: stelekit browser-extension install";
  }
  return reason;
}
