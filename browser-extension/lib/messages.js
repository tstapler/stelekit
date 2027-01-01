// Every word the extension says about a save. The table is design/ux.md, sections 2 and 3, in project_plans/web-clipper.

const SUBJECT_CHARS = 80;
const GRAPH_CHARS = 20;
const READY = "Save page to SteleKit";

/** Colours are the app's own for light surfaces; white on them has a contrast of 5.5:1 or more. */
export const BADGES = {
  ready: { text: "", title: READY },
  saving: { text: "…", color: "#665D53", title: `${READY} (saving…)` },
  written: { text: "✓", color: "#3B7174" },
  queued: { text: "wait", color: "#8A5300", title: `${READY} (queued)` },
  unanswered: { text: "?", color: "#8A5300", title: `${READY} (no answer, look in today's journal)` },
  failed: { text: "!", color: "#B3261E", title: `${READY} (last save failed, right-click for help)` },
};

const QUEUED = {
  closed: () => "It goes in today's journal when you next open SteleKit.",
  busy: () => "It goes in today's journal as soon as SteleKit is ready.",
  "open-graph": (graph) => `It goes in today's journal when you next open ${graph ?? "its graph"}.`,
};

/** [message, the part of help.html that a click opens] */
const FAILED = {
  encrypted: ["Your graph is encrypted. Add another one, make it the Default capture graph, then save again."],
  "no-graph": ["No graph is open. Open or add a graph in SteleKit, then save again."],
  disk: ["SteleKit couldn't write to the disk. Check that it isn't full, then save again."],
  "not-connected": ["This browser can't find SteleKit. Click this notice to see how to connect it.", "#connect"],
  "cannot-start": ["SteleKit couldn't be started. Click this notice to see how to fix it.", "#connect"],
  blocked: ["Your administrator has blocked the connection to SteleKit. Only they can allow it."],
  "old-app": ["This extension needs a newer SteleKit. Update SteleKit, then save again."],
  "old-extension": ["This extension is older than SteleKit. Click this notice to see how to update it.", "#update"],
  "selection-too-long": ["The selection is too long. Select up to 100,000 characters, then save again."],
  "address-too-long": ["This address is too long to save. Copy what you need into SteleKit instead."],
  "not-a-web-page": ["This page can't be saved. Only web pages (http or https) can."],
  "no-text": ["No text is selected. Select some text, then save again."],
  error: ["Something went wrong. Save again, or click this notice for help.", ""],
};

/** What a person calls the thing that was saved. */
export function subjectOf(clip) {
  const title = oneLine(clip.title);
  const address = clip.url.replace(/^https?:\/\//i, "").replace(/\/$/, "");
  if (clip.kind === "selection") return cut(`Selected text from "${title || address}"`, SUBJECT_CHARS);
  return cut(title || address, SUBJECT_CHARS);
}

/** The notice and the badge for SteleKit's answer. `help` is where a click on the notice leads, if anywhere. */
export function outcomeOf(reply, subject) {
  const graph = reply?.graph ? cut(reply.graph, GRAPH_CHARS) : undefined;
  if (reply?.status === "written") {
    const where = graph ? `${graph}'s journal` : "today's journal";
    return { state: "written", title: `Saved to ${where}`, message: subject, badge: { ...BADGES.written, title: `${READY} (saved to ${where})` } };
  }
  if (reply?.status === "queued") {
    const when = (QUEUED[reply.reason] ?? QUEUED.busy)(graph);
    return { state: "queued", title: `Queued for ${graph ?? "SteleKit"}`, message: `${when}\n${subject}`, badge: BADGES.queued };
  }
  return failure(reply?.reason, graph);
}

export function failure(reason, graph) {
  if (reason === "unanswered") {
    const message = "It may still be saved. Look in today's journal before you save it again.";
    return { state: "unanswered", title: "SteleKit didn't answer", message, badge: BADGES.unanswered };
  }
  const [general, help] = Object.hasOwn(FAILED, reason) ? FAILED[reason] : FAILED.error;
  const message = reason === "encrypted" && graph
    ? `${graph} is encrypted. Pick another Default capture graph in Settings, then save again.`
    : general;
  return { state: "failed", title: "Couldn't save to SteleKit", message, help, badge: BADGES.failed };
}

/** Chrome's wording when it can't reach the program. It is English in every language, so it is never shown. */
export function reasonFor(error) {
  const text = String(error?.message ?? error);
  if (/host not found|host is forbidden/i.test(text)) return "not-connected";
  if (/administrator/i.test(text)) return "blocked";
  if (/failed to start/i.test(text)) return "cannot-start";
  // It started, so the save may have reached the journal before the program ended.
  if (/host has exited|communicating with/i.test(text)) return "unanswered";
  return "error";
}

const oneLine = (text) => (text ?? "").replace(/\s+/g, " ").trim();

/** Cuts between characters as people see them, so an emoji made of several parts stays whole or goes. */
function cut(text, length) {
  const characters = [...new Intl.Segmenter().segment(text)];
  return characters.length <= length ? text : `${characters.slice(0, length - 1).map((c) => c.segment).join("").trimEnd()}…`;
}
