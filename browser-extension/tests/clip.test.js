import { describe, expect, test } from "bun:test";
import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";
import { HOST, MENU, clipFor } from "../lib/clip.js";

const tab = { id: 1, url: "https://e.com/a?utm_source=x", title: "A page" };

describe("clipFor", () => {
  test("a page sends its own address and title", () => {
    expect(clipFor({ menuItemId: "page", pageUrl: "https://e.com/frame" }, tab)).toEqual({
      protocol: 1, kind: "page", url: tab.url, title: "A page", text: "",
    });
  });

  test("a link sends the link's address, not the page's", () => {
    const info = { menuItemId: "link", linkUrl: "https://other.org/x", pageUrl: tab.url };
    expect(clipFor(info, tab, { linkText: "Read more" })).toMatchObject({ kind: "link", url: "https://other.org/x", title: "Read more" });
    expect(clipFor(info, tab).title).toBe("");
  });

  test("a selection keeps its line breaks, and falls back to the menu's own text", () => {
    const info = { menuItemId: "selection", selectionText: "one two" };
    expect(clipFor(info, tab, { selection: "one\ntwo" }).text).toBe("one\ntwo");
    expect(clipFor(info, tab, { selection: "" }).text).toBe("one two");
  });
});

test("a PDF tab saves the PDF's address, and a browser page nothing", () => {
  const viewer = "chrome-extension://mhjfbmdgcfjbbpaeojofohoefgiehjai/index.html";
  expect(clipFor({ menuItemId: "page", pageUrl: "https://e.com/a.pdf" }, { url: viewer, title: "a.pdf" }).url).toBe("https://e.com/a.pdf");
  expect(clipFor({ menuItemId: "page", pageUrl: viewer }, { url: "https://e.com/a.pdf" }).url).toBe("https://e.com/a.pdf");
  expect(clipFor({ menuItemId: "page" }, { url: "chrome://settings" })).toBeNull();
  expect(clipFor({ menuItemId: "link", linkUrl: "mailto:a@e.com" }, tab)).toBeNull();
});

test("each menu item that saves is one of the kinds the host knows, and Help is on the button only", () => {
  const saves = MENU.filter((m) => m.id !== "help");
  expect(saves.map((m) => [m.id, m.title])).toEqual([
    ["link", "Save link to SteleKit"], ["selection", "Save selection to SteleKit"], ["page", "Save page to SteleKit"],
  ]);
  for (const item of saves) expect(clipFor({ menuItemId: item.id, linkUrl: "https://e.com/" }, tab).kind).toBe(item.id);
  expect(MENU.find((m) => m.id === "help").contexts).toEqual(["action"]);
  for (const item of saves) expect(item.targetUrlPatterns ?? item.documentUrlPatterns).toEqual(["http://*/*", "https://*/*"]);
});

describe("agreement with the app", () => {
  const manifest = JSON.parse(readFileSync(new URL("../manifest.json", import.meta.url), "utf8"));
  const kotlin = readFileSync(
    new URL("../../kmp/src/jvmMain/kotlin/dev/stapler/stelekit/browser/BrowserConnection.kt", import.meta.url), "utf8");

  test("the id that Chrome derives from the manifest key is the one the app lets in", () => {
    const hex = createHash("sha256").update(Buffer.from(manifest.key, "base64")).digest("hex").slice(0, 32);
    const id = [...hex].map((c) => String.fromCharCode(97 + parseInt(c, 16))).join("");
    expect(kotlin).toContain(`EXTENSION_ID = "${id}"`);
    expect(kotlin).toContain(`HOST_NAME = "${HOST}"`);
  });

  test("the card, the button and the shortcut have their names", () => {
    expect(manifest.name).toBe("Save to SteleKit");
    expect(manifest.description).toBe("Right-click a page, a link or selected text to add it to today's journal in SteleKit.");
    expect(manifest.action.default_title).toBe("Save page to SteleKit");
    expect(manifest.commands.save).toEqual({
      suggested_key: { default: "Alt+Shift+S" }, description: "Save selected text, or the page, to SteleKit",
    });
  });

  test("the app bundles every file that the extension uses", () => {
    const bundled = readFileSync(new URL("../BUILD.bazel", import.meta.url), "utf8");
    for (const file of ["background.js", "command.json", "help.css", "help.html", "help.js", "lib/clip.js", "lib/messages.js", "manifest.json",
      ...Object.values(manifest.icons)]) {
      expect(kotlin).toContain(`"${file}"`);
      expect(bundled).toContain(`"${file}"`);
    }
  });

  test("each icon has the size that the manifest says", () => {
    for (const [size, file] of Object.entries(manifest.icons)) {
      const png = readFileSync(new URL(`../${file}`, import.meta.url));
      expect([png.readUInt32BE(16), png.readUInt32BE(20)]).toEqual([Number(size), Number(size)]);
    }
  });

  test("it asks for no site access", () => {
    expect(manifest.host_permissions).toBeUndefined();
    expect(manifest.content_scripts).toBeUndefined();
    expect(manifest.externally_connectable).toBeUndefined();
  });
});
