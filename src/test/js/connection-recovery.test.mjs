import assert from "node:assert/strict";
import test from "node:test";
import { setImmediate } from "node:timers/promises";
import { sharedStatus } from "../../main/resources/static/shared-status.js";

function boardPage(t) {
  const state = { phase: "NORMAL", instance: "one", status: "/status", session: "/session" };
  const fields = { strong: {}, span: {} };
  const notice = { dataset: state, querySelector: key => fields[key], hidden: true };
  const warning = { textContent: "Board unavailable.", hidden: true };
  const control = Object.assign(new EventTarget(), {
    setAttribute() {}, querySelector: () => control, querySelectorAll: () => []
  });
  const board = Object.assign(new EventTarget(), {
    dataset: { boardId: "test", boardRevision: "private-revision" },
    querySelector: key => [".lanes", ".board-filter", "#test-approval"].includes(key) ? control : null,
    querySelectorAll: () => []
  });
  globalThis.document = Object.assign(new EventTarget(), {
    getElementById: key => ({ "restart-notice": notice, "board-poll-warning": warning })[key],
    querySelector: () => board, querySelectorAll: () => []
  });
  globalThis.MutationObserver = class { observe() {} };
  globalThis.window = Object.assign(new EventTarget(), {
    location: { pathname: "/private-board", search: "?creation=fixture" },
    setInterval(callback, delay) {
      assert.equal(delay, 5000);
      board.poll = callback;
    }
  });
  t.after(() => {
    for (const key of ["window", "document", "MutationObserver"]) delete globalThis[key];
  });
  return { state, notice, warning, board };
}

test("board reads continue offline, stop during restart and discard outdated responses", async t => {
  const { state, notice, warning, board } = boardPage(t);
  const diagnostics = [];
  for (const method of ["info", "warn"]) {
    t.mock.method(console, method, (...args) => diagnostics.push(args));
  }
  let now = 0, timer, delay;
  t.mock.method(Date, "now", () => now);
  t.mock.method(globalThis, "setTimeout", (callback, ms) => {
    // Keep the status retry separate from request feedback and fetch deadlines.
    if (ms >= 1000 && ms !== 4500) { timer = callback; delay = ms; }
  });
  let offline = false, instance = "one", phase = "NORMAL", reads = 0, sessions = 0, writes = 0;
  let delayed;
  t.mock.method(globalThis, "fetch", async (url, options) => {
    if (options.method === "POST") writes++;
    if (url === "/private-board?creation=fixture") {
      reads++;
      assert.equal(options.headers["X-Canai-Board-Revision"], "private-revision");
      if (delayed) return delayed.promise;
      return new Response(null, { status: offline ? 503 : 204 });
    }
    if (offline) throw new TypeError("private-cause");
    if (url === state.session) sessions++;
    return Response.json({ status: { phase, instance }, heading: phase === "NORMAL" ? "" : phase,
      detail: "" }, { headers: { "X-Canai-Token": "private-session",
        "X-Canai-Display": "renewed-partition" } });
  });
  await import("../../main/resources/static/board-poll.js");
  const { mutate } = await import("../../main/resources/static/restart.js");
  const tick = async ms => { now += ms; await timer(); await setImmediate(); };
  offline = true;
  await tick(0);
  assert.equal(delay, 1000);
  assert.equal(state.phase, "NORMAL");
  assert.ok(notice.hidden);
  await board.poll();
  assert.equal(reads, 1);
  offline = false;
  await tick(1000);
  assert.ok(notice.hidden);
  assert.equal(delay, 3000);
  assert.equal(reads, 2);

  offline = true;
  for (const expected of [1000, 2000, 4000, 8000, 10000, 10000]) {
    await tick(delay);
    assert.equal(delay, expected);
    assert.equal(state.phase, expected === 1000 ? "NORMAL" : "OFFLINE");
    await board.poll();
  }
  assert.equal(reads, 8);
  assert.equal(board.dataset.boardRevision, "private-revision");
  assert.ok(warning.hidden);
  now += 5000;
  await board.poll();
  assert.match(warning.textContent, /Last successful read/);
  assert.ok(!notice.hidden && !warning.hidden);
  await assert.rejects(mutate("/private-action", { method: "POST", localProgress: true }));
  assert.equal(writes, 0);
  offline = false;
  await tick(delay);
  assert.ok(notice.hidden && warning.hidden);
  assert.equal(reads, 10);

  delayed = Promise.withResolvers();
  const old = board.poll();
  phase = "RESTARTING";
  await tick(delay);
  offline = true;
  await tick(delay);
  await tick(delay);
  assert.equal(state.phase, "RESTARTING");
  await board.poll();
  assert.equal(reads, 11);
  await assert.rejects(mutate("/private-action", { method: "POST", localProgress: true }));
  assert.equal(writes, 0);
  const prior = delayed;
  delayed = null;
  offline = false;
  phase = "NORMAL";
  instance = "two";
  await tick(delay);
  assert.equal(sessions, 1);
  assert.equal(reads, 12);
  assert.equal(state.instance, "two");
  assert.equal(state.displayScope, "renewed-partition");
  now += 60000;
  prior.reject(new Error("private-outdated"));
  await old;
  assert.ok(notice.hidden && warning.hidden);
  assert.match(JSON.stringify(diagnostics), /recovered after/);
  assert.doesNotMatch(JSON.stringify(diagnostics), /private/);
});

test("tabs share status, recover from a silent peer and fall back without coordination", async t => {
  const channels = [];
  globalThis.window = { BroadcastChannel: class {
    constructor() { channels.push(this); }
    postMessage(data) {
      for (const other of channels) if (other !== this) other.onmessage({ data });
    }
  } };
  t.after(() => { delete globalThis.window; });
  let held = false, reads = 0;
  window.navigator = { locks: { request: async (_, options, run) => {
    assert.ok(options.ifAvailable);
    if (held) return run(null);
    held = true;
    try { return await run({}); } finally { held = false; }
  } } };
  const read = async () => ++reads;
  const received = [];
  const a = sharedStatus(read, () => {});
  const b = sharedStatus(read, result => received.push(result));
  assert.deepEqual(await Promise.all([a(), b()]), [1, null]);
  assert.deepEqual(received, [1]);
  assert.equal(reads, 1);
  held = true;
  assert.equal(await b(), null);
  assert.equal(await b(), 2);
  delete window.BroadcastChannel;
  assert.equal(await sharedStatus(read, () => {})(), 3);
});
