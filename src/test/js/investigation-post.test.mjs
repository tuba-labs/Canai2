import assert from "node:assert/strict";
import { registerHooks } from "node:module";
import test from "node:test";
import { setImmediate } from "node:timers/promises";
import { watchInvestigation } from "../../main/resources/static/investigation-events.js";

// restart.js owns the session and installs listeners at module initialization.
async function sessionModule(name) {
  const suffix = "?" + encodeURIComponent(name);
  const hooks = registerHooks({
    resolve(specifier, context, next) {
      return next(specifier === "./restart.js" ? specifier + suffix : specifier, context);
    }
  });
  try {
    return await import("../../main/resources/static/investigation-post.js" + suffix);
  } finally {
    hooks.deregister();
  }
}

async function fixture(t) {
  const page = { dataset: { token: "private-token" } };
  const state = { phase: "NORMAL", instance: "a", status: "/status", session: "/session" };
  const fields = { strong: {}, span: {} };
  const notice = { dataset: state, querySelector: key => fields[key] };
  globalThis.document = Object.assign(new EventTarget(), {
    body: { append(dialog) { dialog.isConnected = true; } },
    createElement: () => Object.assign(new EventTarget(), {
      ownerDocument: { defaultView: window }, append() {}, setAttribute() {}, showModal() {},
      close() {}, remove() { this.isConnected = false; }
    }),
    getElementById: id => id === "restart-notice" ? notice : null, querySelector: () => page,
    querySelectorAll: key => key === ".investigation" ? [page] : []
  });
  globalThis.window = new EventTarget();
  globalThis.location = { pathname: "/private-chat" };
  globalThis.MutationObserver = class { observe() {} };
  t.after(() => {
    for (const key of ["document", "window", "location", "MutationObserver"]) delete globalThis[key];
  });
  const diagnostics = [];
  t.mock.method(console, "warn", (...args) => diagnostics.push(args));
  t.mock.method(globalThis, "setTimeout", () => {});
  const writes = [];
  const server = { phase: "NORMAL" };
  t.mock.method(globalThis, "fetch", async (url, options) => {
    if (options.method === "POST") {
      writes.push(options);
      return server.submit();
    }
    if (url === state.session && server.check) return server.check();
    if (url.pathname?.endsWith("/snapshot")) return server.snapshot();
    const { phase, aiPaused } = server;
    const headers = url === state.session ? { "X-Canai-Token": "private-renewed" } : {};
    return Response.json({ status: { phase, aiPaused, instance: "a" }, heading: phase,
      detail: phase === "NORMAL" && !aiPaused ? "" : "Paused for restart." }, { headers });
  });
  const { investigationPost } = await sessionModule(t.name);
  t.after(() => assert.doesNotMatch(JSON.stringify(diagnostics), /private/));
  const view = {};
  const uncertain = [];
  const conflicts = [];
  const post = investigationPost(page, () => "private-revision",
    message => { view.warning = message; }, (action, conflict) => {
      (conflict ? conflicts : uncertain).push(action);
    });
  const form = new FormData();
  form.set("text", "private-message");
  form.set("attachments", new File(["private-content"], "private-file"));
  const send = () => post("messages", form);
  async function refresh() {
    await setImmediate();
    window.dispatchEvent(new Event("pageshow"));
    await setImmediate();
  }
  return { server, view, state, page, writes, diagnostics, uncertain, conflicts,
    post, send, form, refresh, investigationPost };
}

test("timeout blocks delivery until the session GET itself recovers", async t => {
  const { server, view, state, page, writes, diagnostics, send, form, refresh } = await fixture(t);
  server.check = () => { throw new DOMException("private-cause", "TimeoutError"); };
  assert.equal(await send(), false);
  assert.match(view.warning, /Message not sent.*session check timed out/);
  await refresh();
  assert.equal(state.phase, "OFFLINE");
  assert.equal(writes.length, 0);
  server.check = undefined;
  await refresh();
  assert.equal(view.warning, "");
  assert.equal(page.dataset.token, "private-renewed");
  assert.equal(form.get("text"), "private-message");
  assert.equal(form.get("attachments").name, "private-file");
  assert.equal(writes.length, 0);
  assert.match(JSON.stringify(diagnostics), /session check.*timeout/);
});

test("missing session token and restart restrictions stop before POST", async t => {
  const { server, view, writes, uncertain, send, refresh } = await fixture(t);
  server.check = () => Response.json({ status: { phase: server.phase, instance: "a" } });
  assert.equal(await send(), false);
  assert.match(view.warning, /Message not sent.*session/);
  server.check = undefined;
  await refresh();
  for (const restricted of ["AI", "RESTARTING"]) {
    server.phase = restricted;
    assert.equal(await send(), false);
    assert.equal(view.warning, "Message not sent. Paused for restart.");
    await refresh();
    assert.ok(view.warning);
    server.phase = "NORMAL";
    await refresh();
    assert.equal(view.warning, "");
  }
  assert.equal(writes.length, 0);
  assert.deepEqual(uncertain, []);
});

test("restart response during session renewal keeps its explanation", async t => {
  const { server, view, writes, send, refresh } = await fixture(t);
  let renewals = 0;
  server.check = () => {
    renewals++;
    return new Response("Restart in progress.", {
      status: 503, headers: { "X-Canai-Restart": "RESTARTING" }
    });
  };
  assert.equal(await send(), false);
  assert.equal(view.warning, "Message not sent. Restart in progress.");
  assert.equal(writes.length, 0);
  server.phase = "RESTARTING";
  await refresh();
  assert.equal(renewals, 1);
  assert.equal(view.warning, "Message not sent. Restart in progress.");
  server.phase = "NORMAL";
  server.check = undefined;
  await refresh();
  assert.equal(view.warning, "");
});

test("a pause while earlier writes finish blocks sends even in NORMAL", async t => {
  const { server, view, writes, send, form, refresh } = await fixture(t);
  server.aiPaused = true;
  assert.equal(await send(), false);
  assert.equal(view.warning, "Message not sent. Paused for restart.");
  await refresh();
  assert.ok(view.warning);
  server.aiPaused = false;
  await refresh();
  assert.equal(view.warning, "");
  assert.equal(writes.length, 0);
  assert.equal(form.get("text"), "private-message");
  assert.equal(await form.get("attachments").text(), "private-content");
});

test("validation survives refresh, conflicts request a read and restart clears", async t => {
  const { server, view, writes, diagnostics, uncertain, conflicts, send, refresh } = await fixture(t);
  server.submit = () => new Response("private-detail", { status: 400 });
  assert.equal(await send(), false);
  await refresh();
  assert.equal(view.warning, "private-detail");
  server.submit = () => new Response("private-detail", { status: 409 });
  assert.equal(await send(), false);
  await refresh();
  assert.deepEqual(conflicts, ["messages"]);
  assert.equal(view.warning, "");
  // The last ticket finishes between the session check and the POST.
  server.phase = "TICKETS";
  server.submit = () => {
    server.phase = "NORMAL";
    server.aiPaused = true;
    return new Response("New AI requests paused.", {
      status: 503, headers: { "X-Canai-Restart": "AI" }
    });
  };
  assert.equal(await send(), false);
  await refresh();
  assert.equal(view.warning, "Message not sent. New AI requests paused.");
  server.aiPaused = false;
  await refresh();
  assert.equal(view.warning, "");
  assert.deepEqual(uncertain, []);
  assert.equal(writes.length, 3);
  assert.match(JSON.stringify(diagnostics), /submission rejected/);
});

test("lost response and gateway failure remain unconfirmed across reads", async t => {
  const { server, writes, diagnostics, uncertain, send, refresh } = await fixture(t);
  let accepted = 0;
  server.submit = () => { accepted++; throw new TypeError("private-cause"); };
  assert.equal(await send(), false);
  await refresh();
  window.dispatchEvent(new Event("canai-connected"));
  await refresh();
  assert.equal(accepted, 1);
  assert.equal(writes.length, 1);
  assert.deepEqual(uncertain, ["messages"]);
  server.submit = () => new Response(null, { status: 502 });
  assert.equal(await send(), false);
  await refresh();
  assert.equal(writes.length, 2);
  assert.deepEqual(uncertain, ["messages", "messages"]);
  server.submit = () => new Response(null, { status: 202 });
  assert.equal(await send(), true);
  assert.equal(writes.length, 3);
  assert.equal(writes.at(-1).body.get("revision"), "private-revision");
  assert.equal(writes.at(-1).headers["X-Canai-Token"], "private-renewed");
  assert.match(JSON.stringify(diagnostics), /submission unconfirmed/);
});

test("an unexpected success page is not an acknowledgement", async t => {
  const { server, uncertain, post, send } = await fixture(t);
  server.submit = () => new Response("<html>Sign in</html>", { status: 200 });
  assert.equal(await send(), false);
  assert.equal(uncertain.length, 1);
  server.submit = () => new Response(null, { status: 204 });
  assert.equal(await post("update", { title: "Updated" }), true);
});

test("a message can be sent while tickets finish", async t => {
  const { server, view, writes, send, refresh } = await fixture(t);
  server.phase = "TICKETS";
  server.submit = () => new Response(null, { status: 202 });
  assert.equal(await send(), true);
  await refresh();
  assert.equal(writes.length, 1);
  assert.equal(view.warning, "");
  server.phase = "NORMAL";
});

test("a stale revision refreshes once, then only explicit send uses the new revision", async t => {
  const { server, page, writes, form, investigationPost } = await fixture(t);
  let revision = "private-before";
  let reads = 0;
  const initial = Promise.withResolvers();
  const refreshed = Promise.withResolvers();
  server.snapshot = () => ++reads === 1 ? initial.promise : refreshed.promise;
  const watch = watchInvestigation("board", "private-chat", (type, data) => {
    assert.equal(type, "conversation");
    revision = data.revision;
  });
  try {
    const sendDraft = investigationPost(page, () => revision, assertEmpty,
      (action, conflict) => {
        assert.equal(action, "messages");
        assert.equal(conflict.revision, "private-before");
        watch.refresh();
      });
    function assertEmpty(message) { assert.equal(message, ""); }
    server.submit = () => new Response("private-conflict", { status: 409 });
    assert.equal(await sendDraft("messages", form), false);
    assert.equal(writes.at(-1).body.get("revision"), "private-before");
    assert.equal(reads, 2);
    const fields = { history: [], preview: {}, progress: {} };
    refreshed.resolve(Response.json({ ...fields, revision: "private-current" }));
    await setImmediate();
    initial.resolve(Response.json({ ...fields, revision: "private-stale" }));
    await setImmediate();
    assert.equal(writes.length, 1);
    assert.equal(revision, "private-current");
    server.submit = () => new Response(null, { status: 202 });
    assert.equal(await sendDraft("messages", form), true);
    assert.equal(writes.length, 2);
    const { body } = writes.at(-1);
    assert.equal(body.get("revision"), "private-current");
    assert.equal(body.get("text"), "private-message");
    assert.equal(await body.get("attachments").text(), "private-content");
  } finally {
    watch.close();
  }
});
