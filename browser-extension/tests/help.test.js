import { expect, test } from "bun:test";
import { existsSync, readFileSync } from "node:fs";
import { contrast } from "./contrast.js";

const read = (name) => readFileSync(new URL(`../${name}`, import.meta.url), "utf8");
const html = read("help.html");
const css = read("help.css");

test("every command and both parts that notices open are there without scripts", () => {
  for (const command of [
    "stelekit browser-extension install",
    "/opt/stelekit/bin/stelekit browser-extension install",
    "/path/to/SteleKit.AppImage browser-extension install",
  ]) expect(html).toContain(`<code>${command}</code>`);
  expect(html).toContain('id="connect"');
  expect(html).toContain('id="update"');
});

test("it loads nothing from elsewhere and has no script in the page", () => {
  for (const [, file] of html.matchAll(/(?:src|href)="([^"]+)"/g)) {
    expect([file, existsSync(new URL(`../${file}`, import.meta.url))]).toEqual([file, true]);
  }
  expect(html).not.toMatch(/<script(?![^>]*src=)|\son\w+=/);
  expect(read("help.js")).not.toContain("innerHTML");
});

test("headings go down one step at a time", () => {
  const levels = [...html.matchAll(/<h(\d)/g)].map((m) => Number(m[1]));
  expect(levels[0]).toBe(1);
  levels.reduce((before, level) => (expect(level - before).toBeLessThanOrEqual(1), level));
});

test("text and edges have enough contrast in light and dark", () => {
  const themes = [...css.matchAll(/:root \{([^}]+)\}/g)].map((m) => Object.fromEntries(
    [...m[1].matchAll(/--([\w-]+): (#\w{6})/g)].map(([, name, value]) => [name, value])));
  expect(themes.length).toBe(2);
  for (const t of themes) {
    for (const [a, b, least] of [
      [t.text, t.page, 4.5], [t.text, t.box, 4.5], [t["on-accent"], t.accent, 4.5], [t.accent, t.page, 3], [t.edge, t.page, 3],
    ]) expect(contrast(a, b)).toBeGreaterThanOrEqual(least);
  }
});

test("every text says SteleKit and has no dash as punctuation", () => {
  const text = html.replace(/<code>[^<]*<\/code>/g, "").replace(/<[^>]+>/g, " ");
  expect(text).not.toMatch(/[–—]|Stelekit|stelekit/);
});
