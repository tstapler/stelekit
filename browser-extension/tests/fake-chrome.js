// The parts of Chrome's extension API that background.js uses, recording what it does. `answer` plays SteleKit.

const event = () => {
  const listeners = [];
  return { addListener: (f) => listeners.push(f), fire: (...args) => Promise.all(listeners.map((f) => f(...args))) };
};

export function fakeChrome({ answer = async () => ({ status: "written" }), page = {}, notify = async () => {} } = {}) {
  const log = { sent: [], notices: [], cleared: [], badges: [], opened: [], menus: [] };
  return {
    log,
    runtime: {
      onInstalled: event(),
      getURL: (path) => `chrome-extension://id/${path}`,
      sendNativeMessage: (host, message) => {
        log.sent.push(message);
        return answer(message);
      },
    },
    contextMenus: { onClicked: event(), removeAll: (done) => done(), create: (item) => log.menus.push(item) },
    commands: { onCommand: event() },
    tabs: { create: (options) => log.opened.push(options.url) },
    scripting: {
      executeScript: async () => {
        if (page instanceof Error) throw page;
        if (page instanceof Promise) return page;
        return [{ result: page }];
      },
    },
    notifications: {
      onClicked: event(),
      clear: async (id) => log.cleared.push(id),
      create: async (id, options) => {
        await notify();
        log.notices.push({ id, ...options });
      },
    },
    action: {
      onClicked: event(),
      setBadgeText: ({ text }) => log.badges.push({ text }),
      setTitle: ({ title }) => Object.assign(log.badges.at(-1), { title }),
      setBadgeBackgroundColor: ({ color }) => Object.assign(log.badges.at(-1), { color }),
      setBadgeTextColor: () => {},
    },
  };
}

/** Timers that only move when a test says so. */
export function fakeClock() {
  let now = 0;
  let next = 1;
  const timers = new Map();
  const real = { setTimeout: globalThis.setTimeout, clearTimeout: globalThis.clearTimeout };
  const settle = () => new Promise((resolve) => setImmediate(resolve));
  globalThis.setTimeout = (run, delay = 0) => (timers.set(next, { at: now + delay, run }), next++);
  globalThis.clearTimeout = (id) => timers.delete(id);
  return {
    settle,
    async pass(ms) {
      await settle();
      now += ms;
      for (const [id, timer] of [...timers]) {
        if (timer.at > now || !timers.delete(id)) continue;
        timer.run();
        await settle();
      }
    },
    restore: () => Object.assign(globalThis, real),
  };
}
