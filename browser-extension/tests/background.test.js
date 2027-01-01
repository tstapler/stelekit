import { afterEach, beforeEach, describe, expect, test } from "bun:test";
import { fakeChrome, fakeClock } from "./fake-chrome.js";

const tab = { id: 1, url: "https://e.com/a", title: "How stone lasts" };
let clock;
let copies = 0;

beforeEach(() => (clock = fakeClock()));
afterEach(() => clock.restore());

/** A fresh service worker on a made-up Chrome. */
async function start(options) {
  globalThis.chrome = fakeChrome(options);
  await import(`../background.js?copy=${copies++}`);
  return globalThis.chrome;
}

const menu = (chrome, id, info = {}) => chrome.contextMenus.onClicked.fire({ menuItemId: id, pageUrl: tab.url, ...info }, tab);
const fails = (message) => async () => { throw new Error(message); };

test("the menu is made when the extension is installed or updated", async () => {
  const chrome = await start();
  await chrome.runtime.onInstalled.fire();
  expect(chrome.log.menus.map((m) => m.title)).toEqual([
    "Save link to SteleKit", "Save selection to SteleKit", "Save page to SteleKit", "Help",
  ]);
});

describe("what is saved", () => {
  test("the button saves the page, also with text selected", async () => {
    const chrome = await start({ page: { selection: "some text" } });
    await chrome.action.onClicked.fire(tab);
    expect(chrome.log.sent).toEqual([{ protocol: 1, kind: "page", url: tab.url, title: tab.title, text: "" }]);
  });

  test("the shortcut saves the selection, or the page when there is none or only spaces", async () => {
    for (const [selection, kind] of [["one\ntwo", "selection"], ["  \n", "page"], [undefined, "page"]]) {
      const chrome = await start({ page: { selection } });
      await chrome.commands.onCommand.fire("save", tab);
      expect(chrome.log.sent.map((s) => s.kind)).toEqual([kind]);
    }
  });

  test("a page whose text can't be read is still saved, and a selection as the menu has it", async () => {
    const chrome = await start({ page: new Error("Cannot access contents of the page") });
    await chrome.commands.onCommand.fire("save", tab);
    await menu(chrome, "selection", { selectionText: "one two" });
    expect(chrome.log.sent.map((s) => [s.kind, s.text])).toEqual([["page", ""], ["selection", "one two"]]);
  });

  test("a browser page is refused without starting SteleKit", async () => {
    const chrome = await start();
    await chrome.action.onClicked.fire({ id: 2, url: "chrome://settings/", title: "Settings" });
    expect(chrome.log.sent).toEqual([]);
    expect(chrome.log.notices[0].message).toBe("This page can't be saved. Only web pages (http or https) can.");
  });

  test("two quick clicks send one save, and a later one sends another", async () => {
    let finish;
    const chrome = await start({ answer: () => new Promise((resolve) => (finish = () => resolve({ status: "written" }))) });
    const clicks = [menu(chrome, "page"), menu(chrome, "page")];
    await clock.settle();
    expect(chrome.log.sent.length).toBe(1);
    finish();
    await Promise.all(clicks);
    menu(chrome, "page");
    await clock.settle();
    expect(chrome.log.sent.length).toBe(2);
  });
});

describe("a page that doesn't let itself be read in time", () => {
  for (const [way, save, sent] of [
    ["a link", (chrome) => menu(chrome, "link", { linkUrl: "https://e.com/b" }), { kind: "link", url: "https://e.com/b" }],
    ["a selection", (chrome) => menu(chrome, "selection", { selectionText: "some text" }), { kind: "selection", text: "some text" }],
    ["the shortcut", (chrome) => chrome.commands.onCommand.fire("save", tab), { kind: "page", url: tab.url }],
  ]) {
    test(`${way}: the badge shows at once, and after a second it is saved without`, async () => {
      const chrome = await start({ page: new Promise(() => {}) });
      const saving = save(chrome);
      expect(chrome.log.badges.at(-1).text).toBe("…");
      await clock.pass(1_000);
      await saving;
      expect(chrome.log.sent).toMatchObject([sent]);
      expect(chrome.log.badges.at(-1).text).toBe("✓");
    });
  }
});

describe("what is said", () => {
  test("the badge and the button's name follow a save, and are cleared after 10 s", async () => {
    const chrome = await start();
    await menu(chrome, "page");
    expect(chrome.log.badges).toEqual([
      { text: "…", color: "#665D53", title: "Save page to SteleKit (saving…)" },
      { text: "✓", color: "#3B7174", title: "Save page to SteleKit (saved to today's journal)" },
    ]);
    await clock.pass(9_999);
    expect(chrome.log.badges.at(-1).text).toBe("✓");
    await clock.pass(1);
    expect(chrome.log.badges.at(-1)).toEqual({ text: "", title: "Save page to SteleKit" });
  });

  test("an earlier save's clearing leaves the badge of a running one alone", async () => {
    const answers = [{ status: "written" }, new Promise(() => {})];
    const chrome = await start({ answer: async () => answers.shift() });
    await menu(chrome, "page");
    await clock.pass(9_000);
    menu(chrome, "page");
    await clock.pass(2_000);
    expect(chrome.log.badges.at(-1).text).toBe("…");
  });

  test("a failure stays on the button and in its notice", async () => {
    const chrome = await start({ answer: fails("Specified native messaging host not found.") });
    await menu(chrome, "page");
    await clock.pass(60_000);
    expect(chrome.log.badges.at(-1).text).toBe("!");
    expect(chrome.log.notices.at(-1)).toMatchObject({ title: "Couldn't save to SteleKit", requireInteraction: true });
  });

  test("a later success replaces the last success and never a failure", async () => {
    const answers = [{ status: "failed", reason: "disk" }, { status: "written" }, { status: "queued", reason: "closed" }];
    const chrome = await start({ answer: async () => answers.shift() });
    for (let i = 0; i < 3; i++) await menu(chrome, "page");
    const ids = chrome.log.notices.map((n) => n.id);
    expect(ids[0]).toStartWith("failed:");
    expect(ids.slice(1)).toEqual(["saved", "saved"]);
    expect(chrome.log.cleared).not.toContain(ids[0]);
    // Cleared first each time: some desktops change a notice in place without showing it again.
    expect(chrome.log.cleared.filter((id) => id === "saved").length).toBe(2);
  });

  test("Saving shows only after 2 s, and goes when the answer is there", async () => {
    let finish;
    const chrome = await start({ answer: () => new Promise((resolve) => (finish = resolve)) });
    const click = menu(chrome, "page");
    await clock.pass(1_999);
    expect(chrome.log.notices).toEqual([]);
    await clock.pass(1);
    expect(chrome.log.notices[0]).toMatchObject({ id: "saving", title: "Saving…", message: "How stone lasts" });
    finish({ status: "written" });
    await click;
    expect(chrome.log.cleared).toContain("saving");
  });

  test("no answer in 15 s is its own result", async () => {
    const chrome = await start({ answer: () => new Promise(() => {}) });
    const click = menu(chrome, "page");
    await clock.pass(15_000);
    await click;
    expect(chrome.log.notices.at(-1).title).toBe("SteleKit didn't answer");
    expect(chrome.log.badges.at(-1).text).toBe("?");
  });

  test("a saved page stays saved when the notice can't be shown", async () => {
    const chrome = await start({ notify: fails("Notifications are off") });
    await menu(chrome, "page");
    expect(chrome.log.badges.at(-1).text).toBe("✓");
  });
});

describe("help", () => {
  test("a click on a failure opens the part of the help page that fixes it", async () => {
    const parts = { "host not found": "#connect", "Failed to start native messaging host.": "#connect", "something new": "" };
    for (const [message, part] of Object.entries(parts)) {
      const chrome = await start({ answer: fails(message) });
      await menu(chrome, "page");
      await chrome.notifications.onClicked.fire(chrome.log.notices.at(-1).id);
      expect(chrome.log.opened).toEqual([`chrome-extension://id/help.html${part}`]);
      expect(chrome.log.badges.at(-1).text).toBe("");
    }
  });

  test("a click on any other notice only closes it", async () => {
    const chrome = await start({ answer: async () => ({ status: "failed", reason: "encrypted" }) });
    await menu(chrome, "page");
    await chrome.notifications.onClicked.fire(chrome.log.notices.at(-1).id);
    await chrome.notifications.onClicked.fire("saved");
    expect(chrome.log.opened).toEqual([]);
    expect(chrome.log.badges.at(-1).text).toBe("");
  });

  test("the button's own menu opens the help page", async () => {
    const chrome = await start();
    await menu(chrome, "help");
    expect(chrome.log.opened).toEqual(["chrome-extension://id/help.html"]);
    expect(chrome.log.sent).toEqual([]);
  });
});
