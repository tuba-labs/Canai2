import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { runInNewContext } from "node:vm";
import { watchInvestigation } from "../../main/resources/static/investigation-events.js";

const script = new URL("../../main/resources/static/investigation-worker.js", import.meta.url);

function browser() {
  const self = { location: { href: "http://canai.test/investigation-worker.js" } };
  const streams = [];
  const timers = new Set();
  class EventSource {
    handlers = {};
    constructor(url) {
      this.keys = url.searchParams.getAll("watch");
      streams.push(this);
    }
    addEventListener(type, handler) { this.handlers[type] = handler; }
    send(type, key, data) { this.handlers[type]({ data: JSON.stringify({ key, data }) }); }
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

test("recovery cannot reopen hidden or permanently closed worker subscriptions", t => {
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
  assert.deepEqual(ports, [["board/chat", null], ["board/chat", null]]);
});

test("failed polling recovers with the latest transcript and no sensitive diagnostics", async t => {
  globalThis.window = new EventTarget();
  t.after(() => { delete globalThis.window; });
  const diagnostics = [];
  t.mock.method(console, "warn", (...args) => diagnostics.push(args));
  const next = Promise.withResolvers();
  const update = Promise.withResolvers();
  const snapshot = { title: "private-title", preview: { attempt: "active" }, progress: { percent: 60 } };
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
  assert.match(JSON.stringify(diagnostics), /live updates interrupted.*poll/);
  assert.doesNotMatch(JSON.stringify(diagnostics), /private/);
});

test("a browser without shared workers reads a short snapshot and stops on page hide", async t => {
  const page = new EventTarget();
  globalThis.window = page;
  t.after(() => { delete globalThis.window; });
  const snapshot = { preview: { attempt: null } };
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
