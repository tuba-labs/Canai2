import assert from "node:assert/strict";
import test from "node:test";

test("details refresh factual work independently of percentage and clear it on completion", async t => {
  const status = { hidden: true, textContent: "" };
  const element = {
    dataset: { progressTicket: "a", progressUrl: "/progress" },
    textContent: "Running",
    closest() { return { querySelector: () => status }; },
    removeAttribute(name) { delete this[name]; }
  };
  let poll;
  let estimates = {};
  globalThis.document = {
    getElementById: () => null,
    querySelectorAll: () => [element], querySelector: () => null, addEventListener() {}
  };
  globalThis.window = new EventTarget();
  t.after(() => {
    delete globalThis.window;
    delete globalThis.document;
  });
  t.mock.method(globalThis, "setInterval", callback => { poll = callback; });
  t.mock.method(globalThis, "fetch", async () => ({
    ok: !!estimates, headers: new Headers(), json: async () => estimates
  }));
  await import("../../main/resources/static/ticket-progress.js");
  estimates.a = { step: "IMPLEMENTATION", percent: 55, activity: { status: "Building the view" } };
  await poll();
  assert.equal(element.textContent, "Running · Implementing · ~55%");
  assert.equal(status.hidden, false);
  assert.equal(status.textContent, "Building the view");
  estimates.a.activity.status = "Checking the view";
  await poll();
  assert.equal(status.textContent, "Checking the view");
  estimates = null;
  await poll();
  assert.equal(status.textContent, "Checking the view");
  estimates = {};
  await poll();
  assert.equal(status.hidden, true);
  assert.equal(status.textContent, "");
  assert.equal(element.textContent, "Running · Implementing");
});
