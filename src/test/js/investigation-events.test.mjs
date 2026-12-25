import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { setImmediate } from "node:timers/promises";
import { runInNewContext } from "node:vm";
import { watchInvestigation } from "../../main/resources/static/investigation-events.js";
import { watchView } from "../../main/resources/static/live-view.js";

const script = new URL("../../main/resources/static/investigation-worker.js", import.meta.url);

function browser(name = "fixture") {
  const self = { name, location: { href: "http://canai.test/investigation-worker.js" } };
  const streams = [];
  const timers = new Set();
  class EventSource {
    handlers = {};
    constructor(url) {
      assert.equal(url.searchParams.get("scope"), name);
      this.keys = url.searchParams.getAll("watch");
      streams.push(this);
    }
    addEventListener(type, handler) { this.handlers[type] = handler; }
    send(type, key, data, revision) {
      this.handlers[type]({ data: JSON.stringify({ key, data, revision }) });
    }
    close() { this.closed = true; }
  }
  runInNewContext(readFileSync(script, "utf8"), {
    self, URL, EventSource,
    setTimeout(callback) { timers.add(callback); return callback; },
    clearTimeout(callback) { timers.delete(callback); }
  });
  function tab(key) {
    const messages = [];
    const handlers = {};
    const port = {
      addEventListener(type, handler) { handlers[type] = handler; },
      postMessage(message) { messages.push(structuredClone(message)); },
      close() {}
    };
    self.onconnect({ ports: [port] });
    port.onmessage({ data: key });
    return { messages, leave: () => port.onmessage({ data: null }), disconnect: handlers.close };
  }
  function flush() {
    for (const callback of timers) callback();
    timers.clear();
    assert.ok(streams.filter(stream => !stream.closed).length <= 1);
    return streams.at(-1);
  }
  return { tab, flush };
}

test("paused events stay on the matching board across a worker retry", () => {
  const { tab, flush } = browser();
  const board = tab({ key: "board:team", fresh: true });
  const navigation = tab({ key: "nav:all", fresh: true });
  flush().onerror();
  const next = flush();
  next.send("paused", "1!board:team", null, 0);
  assert.deepEqual(board.messages.map(message => message.type), ["offline", "paused"]);
  assert.deepEqual(navigation.messages.map(message => message.type), ["offline"]);
  board.leave();
  assert.deepEqual(flush().keys, ["2!nav:all"]);
});

test("eight tabs share one stream and get only their board's updates", () => {
  const { tab, flush } = browser();
  const keys = Array.from({ length: 8 }, (_, index) => "board-" + index + "/chat");
  const tabs = keys.map(tab);
  const stream = flush();
  assert.deepEqual(stream.keys, keys);
  stream.send("conversation", keys[0], { title: "First" });
  stream.send("progress", keys[0], { percent: 50 });
  stream.send("preview", keys[0], { revision: 3 });
  assert.deepEqual(tabs[0].messages.map(message => message.type),
    ["conversation", "progress", "preview"]);
  assert.ok(tabs.slice(1).every(other => other.messages.length === 0));

  const duplicate = tab(keys[0]);
  assert.deepEqual(duplicate.messages, [{
    type: "conversation", data: { title: "First", progress: { percent: 50 }, preview: { revision: 3 } }
  }]);
  tabs[0].leave();
  assert.equal(flush(), stream);
  duplicate.disconnect();
  assert.deepEqual(flush().keys, keys.slice(1));
  for (const other of tabs.slice(1)) other.leave();
  assert.ok(flush().closed);
});

test("reconnect restores subscriptions and rejects late events from the old stream", () => {
  const { tab, flush } = browser();
  const first = tab("a/first");
  const second = tab("b/second");
  const stream = flush();
  stream.onerror();
  const next = flush();
  assert.ok(stream.closed);
  assert.deepEqual(next.keys, stream.keys);
  stream.send("conversation", "a/first", { title: "stale" });
  next.send("unavailable", "b/second", null);
  second.leave();
  flush().send("conversation", "a/first", { title: "current" });
  assert.deepEqual(first.messages, [
    { type: "offline", data: undefined }, { type: "conversation", data: { title: "current" } }
  ]);
  assert.deepEqual(second.messages.map(message => message.type), ["offline", "unavailable"]);
});

test("a joiner sees cached history as interrupted until the fresh snapshot arrives", () => {
  const { tab, flush } = browser();
  const key = "a/first";
  tab(key);
  const stream = flush();
  stream.send("conversation", key, { title: "Cached" });
  stream.onerror();
  const joining = tab(key);
  assert.deepEqual(joining.messages.map(m => m.type), ["conversation", "offline"]);
  const current = { title: "Updated", progress: { percent: 65 } };
  flush().send("conversation", key, current);
  assert.deepEqual(joining.messages.at(-1), { type: "conversation", data: current });
});

function displayScope(t) {
  const dataset = { displayScope: "fixture" };
  globalThis.document = { getElementById: () => ({ dataset }) };
  t.after(() => { delete globalThis.document; });
  return dataset;
}

test("renewal separates both live and cached views from the previous display scope", async t => {
  const dataset = displayScope(t);
  const page = globalThis.window = new EventTarget();
  const ports = [];
  globalThis.SharedWorker = class {
    constructor(url, { name }) {
      this.port = { name, addEventListener() {}, postMessage() {}, close() { this.closed = true; } };
      ports.push(this.port);
    }
  };
  const snapshot = { revision: "new", history: [], preview: {}, progress: {} };
  t.mock.method(globalThis, "fetch", async () => Response.json(snapshot));
  const received = [];
  const live = watchView("board:a", data => received.push(data));
  const chat = watchInvestigation("a", "chat", (_, data) => received.push(data.revision));
  t.after(() => {
    page.dispatchEvent(new Event("pagehide"));
    chat.close();
    delete globalThis.window;
    delete globalThis.SharedWorker;
  });
  const pending = live.fallback();
  dataset.displayScope = "renewed";
  page.dispatchEvent(new Event("canai-connected"));
  await setImmediate();
  assert.deepEqual(ports.map(p => p.name), ["fixture", "fixture", "renewed", "renewed"]);
  assert.ok(ports[0].closed && ports[1].closed);
  ports[0].onmessage({ data: { type: "init", data: "stale" } });
  ports[1].onmessage({ data: { type: "conversation", data: { revision: "stale" } } });
  ports[2].onmessage({ data: { type: "init", data: "current" } });
  assert.equal(pending(), false);
  assert.deepEqual(received, ["new", "current"]);
});

test("recovery cannot reopen hidden or permanently closed worker subscriptions", t => {
  displayScope(t);
  const page = globalThis.window = new EventTarget();
  const ports = [];
  globalThis.SharedWorker = class {
    constructor() {
      const messages = [];
      this.port = { postMessage: data => messages.push(data), close() {}, addEventListener() {} };
      ports.push(messages);
    }
  };
  t.after(() => { delete globalThis.window; delete globalThis.SharedWorker; });
  const watch = watchInvestigation("board", "chat", () => {});
  const recover = () => page.dispatchEvent(new Event("canai-connected"));
  const restore = () => page.dispatchEvent(Object.assign(new Event("pageshow"), { persisted: true }));
  page.dispatchEvent(new Event("pagehide"));
  recover();
  assert.deepEqual(ports, [["board/chat", null]]);
  restore();
  watch.close();
  restore();
  recover();
  assert.deepEqual(ports, [["board/chat", null], [{ key: "board/chat", fresh: true }, null]]);
});

test("a fresh subscription skips the cache and retires queued stream events for all ports", () => {
  const { tab, flush } = browser();
  const key = "a/chat";
  const first = tab(key);
  const old = flush();
  old.send("conversation", key, { revision: "old" });
  const joining = tab({ key, fresh: true });
  old.send("conversation", key, { revision: "late" });
  assert.deepEqual(joining.messages, []);
  assert.equal(first.messages.length, 1);
  flush().send("conversation", key, { revision: "current" });
  assert.equal(joining.messages[0].data.revision, "current");
  assert.equal(first.messages.at(-1).data.revision, "current");
});

test("acknowledged writes keep a responsive stream and read once if the stream stalls", async t => {
  displayScope(t);
  globalThis.window = new EventTarget();
  const ports = [];
  globalThis.SharedWorker = class {
    constructor() {
      this.port = { postMessage() {}, close() {}, addEventListener() {} };
      ports.push(this.port);
    }
  };
  const timers = new Map();
  t.mock.method(globalThis, "setTimeout", (callback, ms) => {
    timers.set(ms, callback);
    return ms;
  });
  t.mock.method(globalThis, "clearTimeout", id => timers.delete(id));
  const snapshot = { revision: "current", history: [], preview: {}, progress: {} };
  const fetch = t.mock.method(globalThis, "fetch", async () => Response.json(snapshot));
  const seen = [];
  const watch = watchInvestigation("board", "chat", (_, data) => seen.push(data.revision));
  t.after(() => { watch.close(); delete globalThis.SharedWorker; delete globalThis.window; });
  const send = revision => ports[0].onmessage({ data: { type: "conversation", data: { revision } } });
  watch.afterWrite();
  send("first");
  assert.equal(timers.size, 0);
  assert.equal(fetch.mock.callCount(), 0);
  watch.afterWrite();
  timers.get(2000)();
  await setImmediate();
  send("late");
  assert.equal(ports.length, 2);
  assert.equal(fetch.mock.callCount(), 1);
  assert.deepEqual(seen, ["first", "current"]);
});

test("reconnect and conflict supersede pending snapshots, restart suspends all reads", async t => {
  const page = globalThis.window = new EventTarget();
  const reads = [];
  t.mock.method(globalThis, "fetch", (_, { signal }) => {
    const pending = Promise.withResolvers();
    reads.push({ signal, send: revision => pending.resolve(Response.json({
      revision, history: [], progress: {}, preview: {}
    })) });
    return pending.promise;
  });
  const received = [];
  const watch = watchInvestigation("board", "chat", (_, data) => received.push(data.revision));
  t.after(() => { watch.close(); delete globalThis.window; });
  watch.refresh();
  assert.ok(reads[0].signal.aborted);
  page.dispatchEvent(new Event("canai-restarting"));
  watch.refresh();
  assert.equal(reads.length, 2);
  assert.ok(reads[1].signal.aborted);
  page.dispatchEvent(new Event("canai-connected"));
  reads[2].send("latest");
  await setImmediate();
  reads[1].send("stale");
  reads[0].send("older");
  await setImmediate();
  assert.deepEqual(received, ["latest"]);
});

test("failed polling recovers with the latest transcript and no sensitive diagnostics", async t => {
  globalThis.window = new EventTarget();
  t.after(() => { delete globalThis.window; });
  const diagnostics = [];
  t.mock.method(console, "warn", (...args) => diagnostics.push(args));
  t.mock.method(console, "info", (...args) => diagnostics.push(args));
  const next = Promise.withResolvers();
  const update = Promise.withResolvers();
  const snapshot = { title: "private-title", revision: "private-revision", history: [],
    preview: { attempt: "active" }, progress: { percent: 60 } };
  let count = 0;
  t.mock.method(globalThis, "fetch", async () => {
    if (++count === 1) throw new Error("private-error");
    return Response.json(snapshot);
  });
  t.mock.method(globalThis, "setTimeout", (callback, delay) => {
    if (delay === 5000) next.resolve(callback);
  });
  const received = [];
  const watcher = watchInvestigation("board", "private-chat", (type, data) => {
    received.push(type);
    if (type === "conversation") update.resolve(data);
  });
  await (await next.promise)();
  assert.deepEqual(await update.promise, snapshot);
  watcher.close();
  assert.deepEqual(received, ["offline", "conversation"]);
  assert.match(diagnostics[0].join(" "), /live updates interrupted poll.*ms/);
  assert.match(diagnostics[1].join(" "), /live updates recovered after \d+ ms/);
  assert.doesNotMatch(JSON.stringify(diagnostics), /private/);
});

test("a browser without shared workers reads a short snapshot and stops on page hide", async t => {
  const page = new EventTarget();
  globalThis.window = page;
  t.after(() => { delete globalThis.window; });
  const snapshot = { revision: "initial", history: [], progress: {}, preview: { attempt: null } };
  const request = t.mock.method(globalThis, "fetch", async () => ({
    ok: true, json: async () => snapshot
  }));
  const message = await new Promise(resolve => {
    watchInvestigation("board", "chat", (type, data) => resolve({ type, data }));
  });
  page.dispatchEvent(new Event("pagehide"));
  assert.deepEqual(message, { type: "conversation", data: snapshot });
  const [url, options] = request.mock.calls[0].arguments;
  assert.ok(url.pathname.endsWith("/r/board/investigations/chat/snapshot"));
  assert.ok(options.signal.aborted);
});

test("all live views share a stream and require an ordered init on reconnect", () => {
  const { tab, flush } = browser();
  const keys = ["nav:all", "board:a", "progress:a", "repair:a:id", "review:a", "a/chat"];
  const tabs = keys.map(tab);
  const source = flush();
  assert.deepEqual(source.keys, ["1!nav:all", "2!board:a", "3!progress:a", "4!repair:a:id",
    "5!review:a", "a/chat"]);
  const board = source.keys[1];
  source.keys.forEach(key => source.send("init", key, "initial", 1));
  source.send("update", board, "new", 2);
  source.send("update", board, "stale", 2);
  assert.deepEqual(tabs[1].messages.map(m => m.data), ["initial", "new"]);
  assert.equal(tabs[5].messages[0].type, "conversation");
  source.send("update", board, "gap", 4);
  const next = flush();
  assert.ok(source.closed);
  next.send("init", board, "restored", 1);
  source.send("update", board, "old", 3);
  assert.deepEqual(tabs[1].messages.map(m => m.data), ["initial", "new", undefined, "restored"]);
});

test("same-board tabs keep independent bases across connection loss and a single reload", () => {
  const { tab, flush } = browser();
  const open = () => tab({ key: "board:a", fresh: true });
  const first = open();
  const second = open();
  const old = flush();
  const [left, right] = old.keys;
  assert.notEqual(left, right);
  old.send("init", left, "first", 1);
  old.send("init", right, "second", 1);
  old.send("update", right, "only second", 2);
  old.onerror();
  const restored = flush();
  restored.send("init", left, "first restored", 1);
  restored.send("init", right, "second restored", 1);
  second.leave();
  const reload = open();
  restored.send("update", right, "stale", 2);
  const current = flush();
  const replacement = current.keys[1];
  assert.notEqual(replacement, right);
  current.send("init", left, "still open", 1);
  current.send("init", replacement, "reloaded", 1);
  current.send("update", left, "live", 2);
  assert.deepEqual(first.messages.map(m => m.data),
    ["first", undefined, "first restored", "still open", "live"]);
  assert.deepEqual(second.messages.map(m => m.data),
    ["second", "only second", undefined, "second restored"]);
  assert.deepEqual(reload.messages.map(m => m.data), ["reloaded"]);
  first.disconnect();
  reload.leave();
  assert.ok(flush().closed);
});

test("a transcript delta preserves the prefix and replaces revised turns for late joiners", () => {
  const { tab, flush } = browser();
  const key = "board/chat";
  const first = tab(key);
  const source = flush();
  source.send("init", key, { revision: "a", history: ["first", "pending"] });
  source.send("transcript", key, {
    base: "a", prefix: 1, tail: { revision: "b", history: ["approved", "reply"] }
  });
  const expected = { revision: "b", history: ["first", "approved", "reply"] };
  assert.deepEqual(first.messages.at(-1).data, expected);
  assert.deepEqual(tab(key).messages[0].data, expected);
});
