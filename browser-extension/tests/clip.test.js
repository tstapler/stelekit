import { describe, expect, test } from "bun:test";
import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";
import { HOST, MENU, clipFor, describeFailure, describeSaved } from "../lib/clip.js";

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

test("each menu item is one of the kinds the host knows", () => {
  expect(MENU.map((m) => m.id).sort()).toEqual(["link", "page", "selection"]);
  for (const item of MENU) expect(clipFor({ menuItemId: item.id, linkUrl: "https://e.com/" }, tab).kind).toBe(item.id);
});

test("an unconnected browser is told which command to run", () => {
  expect(describeFailure(new Error("Specified native messaging host not found."))).toContain("stelekit browser-extension install");
  expect(describeFailure(new Error("Access to the specified native messaging host is forbidden."))).toContain("stelekit browser-extension install");
  expect(describeFailure(new Error("Native host has exited."))).toContain("couldn't be started");
  expect(describeFailure(new Error("something else"))).toBe("something else");
});

test("a queued save says when it will appear", () => {
  expect(describeSaved({ ok: true, status: "written" })).toContain("today's journal");
  expect(describeSaved({ ok: true, status: "queued" })).toContain("next open SteleKit");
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

  test("it asks for no site access", () => {
    expect(manifest.host_permissions).toBeUndefined();
    expect(manifest.content_scripts).toBeUndefined();
    expect(manifest.externally_connectable).toBeUndefined();
  });
});
