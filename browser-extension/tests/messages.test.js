import { describe, expect, test } from "bun:test";
import { readFileSync } from "node:fs";
import { contrast } from "./contrast.js";
import { BADGES, failure, outcomeOf, reasonFor, subjectOf } from "../lib/messages.js";

const LONG_GRAPH = "The notes of the whole family since 1990";

describe("each result has exactly its words", () => {
  const cases = [
    [{ status: "written" }, "Saved to today's journal", "S"],
    [{ status: "written", graph: "Work" }, "Saved to Work's journal", "S"],
    [{ status: "queued", reason: "closed" }, "Queued for SteleKit", "It goes in today's journal when you next open SteleKit.\nS"],
    [{ status: "queued", reason: "busy" }, "Queued for SteleKit", "It goes in today's journal as soon as SteleKit is ready.\nS"],
    [{ status: "queued", reason: "busy", graph: "Work" }, "Queued for Work", "It goes in today's journal as soon as SteleKit is ready.\nS"],
    [{ status: "queued", reason: "open-graph", graph: "Work" }, "Queued for Work", "It goes in today's journal when you next open Work.\nS"],
    [{ status: "queued", reason: "a newer reason" }, "Queued for SteleKit", "It goes in today's journal as soon as SteleKit is ready.\nS"],
    [{ status: "failed", reason: "encrypted" }, "Couldn't save to SteleKit",
      "Your graph is encrypted. Add another one, make it the Default capture graph, then save again."],
    [{ status: "failed", reason: "encrypted", graph: "Work" }, "Couldn't save to SteleKit",
      "Work is encrypted. Pick another Default capture graph in Settings, then save again."],
    [{ status: "failed", reason: "no-graph" }, "Couldn't save to SteleKit", "No graph is open. Open or add a graph in SteleKit, then save again."],
    [{ status: "failed", reason: "unanswered" }, "SteleKit didn't answer",
      "It may still be saved. Look in today's journal before you save it again."],
    [{ status: "failed", reason: "toString" }, "Couldn't save to SteleKit", "Something went wrong. Save again, or click this notice for help."],
    [undefined, "Couldn't save to SteleKit", "Something went wrong. Save again, or click this notice for help."],
    [{ status: "saved somewhere" }, "Couldn't save to SteleKit", "Something went wrong. Save again, or click this notice for help."],
  ];
  for (const [reply, title, message] of cases) {
    test(JSON.stringify(reply) ?? "nothing", () => expect(outcomeOf(reply, "S")).toMatchObject({ title, message }));
  }
});

test("every reason the app or the browser can give has words of its own", () => {
  const host = readFileSync(
    new URL("../../kmp/src/jvmMain/kotlin/dev/stapler/stelekit/browser/BrowserHost.kt", import.meta.url), "utf8");
  const reasons = [...host.matchAll(/(?:failed\(|-> )"([a-z-]+)"/g)].map((m) => m[1]);
  const other = failure("error").message;
  expect(reasons.length).toBeGreaterThan(8);
  for (const reason of new Set(reasons)) {
    if (["closed", "busy", "open-graph"].includes(reason)) continue;
    const generic = reason === "error" || reason === "wrong-extension";
    expect([reason, failure(reason).message === other]).toEqual([reason, generic]);
  }
});

test("no title is over 40 characters and no message over 100, without the subject", () => {
  const reasons = ["encrypted", "no-graph", "disk", "not-connected", "cannot-start", "blocked", "old-app", "old-extension",
    "selection-too-long", "address-too-long", "not-a-web-page", "no-text", "error", "unanswered"];
  const outcomes = [
    ...reasons.flatMap((reason) => [failure(reason), failure(reason, "g".repeat(20))]),
    ...["closed", "busy", "open-graph"].map((reason) => outcomeOf({ status: "queued", reason, graph: LONG_GRAPH }, "")),
    outcomeOf({ status: "written", graph: LONG_GRAPH }, ""),
  ];
  for (const { title, message, badge } of outcomes) {
    expect(title.length).toBeLessThanOrEqual(40);
    expect(message.trim().length).toBeLessThanOrEqual(100);
    for (const text of [title, message, badge.title]) {
      expect(text).not.toMatch(/[–—]|Stelekit|stelekit/);
      expect(text).not.toMatch(/undefined|null/);
    }
  }
});

describe("the subject", () => {
  const clip = { kind: "page", url: "https://e.com/a/", title: " How\n stone  lasts " };
  test("names what was saved", () => {
    expect(subjectOf(clip)).toBe("How stone lasts");
    expect(subjectOf({ ...clip, title: "" })).toBe("e.com/a");
    expect(subjectOf({ ...clip, kind: "selection" })).toBe('Selected text from "How stone lasts"');
  });
  test("is cut at 80, and no emoji is split", () => {
    const cut = subjectOf({ ...clip, title: "👩‍👩‍👧".repeat(300) });
    expect(cut).toBe("👩‍👩‍👧".repeat(79) + "…");
    expect(subjectOf({ ...clip, title: "a".repeat(80) })).toBe("a".repeat(80));
  });
});

test("Chrome's errors are told apart", () => {
  const errors = {
    "Specified native messaging host not found.": "not-connected",
    "Access to the specified native messaging host is forbidden.": "not-connected",
    "Access to the native messaging host was disabled by the system administrator.": "blocked",
    "Failed to start native messaging host.": "cannot-start",
    "Native host has exited.": "unanswered",
    "Error when communicating with the native messaging host.": "unanswered",
    "something else": "error",
  };
  for (const [text, reason] of Object.entries(errors)) expect(reasonFor(new Error(text))).toBe(reason);
});

test("white text on each badge can be read", () => {
  for (const { color } of Object.values(BADGES).filter((b) => b.color)) {
    expect(contrast("#FFFFFF", color)).toBeGreaterThanOrEqual(4.5);
  }
});
