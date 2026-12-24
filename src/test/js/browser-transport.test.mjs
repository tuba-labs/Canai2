import assert from "node:assert/strict";
import test from "node:test";
import { BrowserTransport } from "./fixtures/browser-transport.mjs";

function page(t) {
  const dataset = { phase: "NORMAL", instance: "one", status: "/status", session: "/session" };
  const fields = { strong: {}, span: {} };
  const notice = { dataset, querySelector: key => fields[key] };
  const globals = {
    window: new EventTarget(),
    document: Object.assign(new EventTarget(), {
      getElementById: id => id === "restart-notice" ? notice : null,
      querySelector: () => null, querySelectorAll: () => []
    }),
    MutationObserver: class { observe() {} }
  };
  for (const [key, value] of Object.entries(globals)) {
    const previous = Object.getOwnPropertyDescriptor(globalThis, key);
    globalThis[key] = value;
    t.after(() => {
      if (previous) Object.defineProperty(globalThis, key, previous);
      else delete globalThis[key];
    });
  }
  return dataset;
}

test("reconnect reads current status without replaying an unconfirmed submission", async t => {
  const state = page(t);
  const transport = new BrowserTransport();
  transport.install(t);
  t.mock.method(console, "warn", () => {});
  t.mock.method(console, "info", () => {});
  const { mutate } = await import("../../main/resources/static/restart.js");
  const normal = () => Response.json({ status: { phase: "NORMAL", instance: "one" },
    heading: "", detail: "" }, { headers: { "X-Canai-Token": "fixture" } });
  let reconnects = 0;
  window.addEventListener("canai-connected", () => reconnects++);
  transport.expect("GET", "/session", normal);
  transport.loseAcknowledgement("/submit");
  const reply = await mutate("/submit", { method: "POST", localProgress: true });
  await assert.rejects(reply.text(), /Interrupted response body/);
  assert.equal(transport.accepted.length, 1);
  transport.disconnect("/status");
  transport.disconnect("/status");
  await transport.nextTimer();
  await transport.nextTimer();
  assert.equal(state.phase, "OFFLINE");
  transport.expect("GET", "/status", normal);
  await transport.nextTimer();
  assert.equal(state.phase, "NORMAL");
  assert.equal(reconnects, 1);
  assert.deepEqual(transport.calls.filter(call => call.method === "POST"),
    [{ method: "POST", url: "/submit" }]);
});

test("independent replies and timers can finish out of order", async () => {
  const first = new BrowserTransport();
  const second = new BrowserTransport();
  const old = first.defer("GET", "/read");
  const reply = first.fetch("/read");
  first.setTimeout(() => old.resolve(new Response("old")), 500);
  const cancelled = first.setTimeout(() => assert.fail("Cancelled timer ran"), 100);
  first.clearTimeout(cancelled);
  second.expect("GET", "/read", () => new Response("new"));
  assert.equal(await (await second.fetch("/read")).text(), "new");
  await first.nextTimer();
  assert.equal(await (await reply).text(), "old");
  assert.equal(first.now, 500);
  assert.equal(second.now, 0);
  assert.equal(second.calls.length, 1);
  first.verify();
  second.verify();
  await assert.rejects(second.fetch("/extra"), /Unexpected fetch GET/);
  assert.throws(() => second.verify(), /Unexpected fetch GET/);
});
