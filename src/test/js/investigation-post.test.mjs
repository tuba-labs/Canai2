import assert from "node:assert/strict";
import test from "node:test";
import { setImmediate } from "node:timers/promises";
import { watchInvestigation } from "../../main/resources/static/investigation-events.js";

test("only a user submission can post, including after availability and session recovery", async t => {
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
  let phase = "NORMAL";
  let aiPaused;
  let check;
  let submit;
  let snapshot;
  t.mock.method(globalThis, "fetch", async (url, options) => {
    if (options.method === "POST") {
      writes.push(options);
      return submit();
    }
    if (url === state.session && check) return check();
    if (url.pathname?.endsWith("/snapshot")) return snapshot();
    const headers = url === state.session ? { "X-Canai-Token": "private-renewed" } : {};
    return Response.json({ status: { phase, aiPaused, instance: "a" }, heading: phase,
      detail: phase === "NORMAL" && !aiPaused ? "" : "Paused for restart." }, { headers });
  });
  const { investigationPost } = await import("../../main/resources/static/investigation-post.js");
  let warning;
  const uncertain = [];
  const conflicts = [];
  const post = investigationPost(page, () => "private-revision",
    message => { warning = message; }, (action, conflict) => {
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

  await t.test("timeout blocks delivery until the session GET itself recovers", async () => {
    check = () => { throw new DOMException("private-cause", "TimeoutError"); };
    assert.equal(await send(), false);
    assert.match(warning, /Message not sent.*session check timed out/);
    await refresh();
    assert.equal(state.phase, "OFFLINE");
    assert.equal(writes.length, 0);
    check = undefined;
    await refresh();
    assert.equal(warning, "");
    assert.equal(page.dataset.token, "private-renewed");
    assert.equal(form.get("text"), "private-message");
    assert.equal(form.get("attachments").name, "private-file");
    assert.equal(writes.length, 0);
  });

  await t.test("missing session token and restart restrictions stop before POST", async () => {
    check = () => Response.json({ status: { phase, instance: "a" } });
    assert.equal(await send(), false);
    assert.match(warning, /Message not sent.*session/);
    check = undefined;
    await refresh();
    for (const restricted of ["AI", "RESTARTING"]) {
      phase = restricted;
      assert.equal(await send(), false);
      assert.equal(warning, "Message not sent. Paused for restart.");
      await refresh();
      assert.ok(warning);
      phase = "NORMAL";
      await refresh();
      assert.equal(warning, "");
    }
    assert.equal(writes.length, 0);
    assert.deepEqual(uncertain, []);
  });

  await t.test("restart response during session renewal keeps its explanation", async () => {
    let renewals = 0;
    check = () => {
      renewals++;
      return new Response("Restart in progress.", {
        status: 503, headers: { "X-Canai-Restart": "RESTARTING" }
      });
    };
    assert.equal(await send(), false);
    assert.equal(warning, "Message not sent. Restart in progress.");
    assert.equal(writes.length, 0);
    phase = "RESTARTING";
    await refresh();
    assert.equal(renewals, 1);
    assert.equal(warning, "Message not sent. Restart in progress.");
    phase = "NORMAL";
    check = undefined;
    await refresh();
    assert.equal(warning, "");
  });

  await t.test("a pause while earlier writes finish blocks sends even in NORMAL", async () => {
    aiPaused = true;
    assert.equal(await send(), false);
    assert.equal(warning, "Message not sent. Paused for restart.");
    await refresh();
    assert.ok(warning);
    aiPaused = false;
    await refresh();
    assert.equal(warning, "");
    assert.equal(writes.length, 0);
    assert.equal(form.get("text"), "private-message");
    assert.equal(await form.get("attachments").text(), "private-content");
  });

  await t.test("validation survives refresh, conflicts request a read and restart clears", async () => {
    submit = () => new Response("private-detail", { status: 400 });
    assert.equal(await send(), false);
    await refresh();
    assert.equal(warning, "private-detail");
    submit = () => new Response("private-detail", { status: 409 });
    assert.equal(await send(), false);
    await refresh();
    assert.deepEqual(conflicts, ["messages"]);
    assert.equal(warning, "");
    // The last ticket finishes between the session check and the POST.
    phase = "TICKETS";
    submit = () => {
      phase = "NORMAL";
      aiPaused = true;
      return new Response("New AI requests paused.", {
        status: 503, headers: { "X-Canai-Restart": "AI" }
      });
    };
    assert.equal(await send(), false);
    await refresh();
    assert.equal(warning, "Message not sent. New AI requests paused.");
    aiPaused = false;
    await refresh();
    assert.equal(warning, "");
    assert.deepEqual(uncertain, []);
    assert.equal(writes.length, 3);
  });

  await t.test("lost response and gateway failure remain unconfirmed across reads", async () => {
    submit = () => { throw new TypeError("private-cause"); };
    assert.equal(await send(), false);
    await refresh();
    window.dispatchEvent(new Event("canai-connected"));
    assert.equal(writes.length, 4);
    assert.deepEqual(uncertain, ["messages"]);
    submit = () => new Response(null, { status: 502 });
    assert.equal(await send(), false);
    await refresh();
    assert.equal(writes.length, 5);
    assert.deepEqual(uncertain, ["messages", "messages"]);
    submit = () => new Response(null, { status: 202 });
    assert.equal(await send(), true);
    assert.equal(writes.length, 6);
    assert.equal(writes.at(-1).body.get("revision"), "private-revision");
    assert.equal(writes.at(-1).headers["X-Canai-Token"], "private-renewed");
    assert.doesNotMatch(JSON.stringify(diagnostics), /private/);
    assert.match(JSON.stringify(diagnostics), /session check.*timeout.*submission rejected.*submission unconfirmed/);
  });

  await t.test("an unexpected success page is not an acknowledgement", async () => {
    submit = () => new Response("<html>Sign in</html>", { status: 200 });
    const prior = uncertain.length;
    assert.equal(await send(), false);
    assert.equal(uncertain.length, prior + 1);
    submit = () => new Response(null, { status: 204 });
    assert.equal(await post("update", { title: "Updated" }), true);
  });

  await t.test("a message can be sent while tickets finish", async () => {
    phase = "TICKETS";
    const before = writes.length;
    submit = () => new Response(null, { status: 202 });
    assert.equal(await send(), true);
    await refresh();
    assert.equal(writes.length, before + 1);
    assert.equal(warning, "");
    phase = "NORMAL";
  });

  await t.test("a stale revision refreshes once, then only explicit send uses the new revision", async () => {
    let revision = "private-before";
    let reads = 0;
    const initial = Promise.withResolvers();
    const refreshed = Promise.withResolvers();
    snapshot = () => ++reads === 1 ? initial.promise : refreshed.promise;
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
      const count = writes.length;
      submit = () => new Response("private-conflict", { status: 409 });
      assert.equal(await sendDraft("messages", form), false);
      assert.equal(writes.at(-1).body.get("revision"), "private-before");
      assert.equal(reads, 2);
      const fields = { history: [], preview: {}, progress: {} };
      refreshed.resolve(Response.json({ ...fields, revision: "private-current" }));
      await setImmediate();
      initial.resolve(Response.json({ ...fields, revision: "private-stale" }));
      await setImmediate();
      assert.equal(writes.length, count + 1);
      assert.equal(revision, "private-current");
      submit = () => new Response(null, { status: 202 });
      assert.equal(await sendDraft("messages", form), true);
      assert.equal(writes.length, count + 2);
      const { body } = writes.at(-1);
      assert.equal(body.get("revision"), "private-current");
      assert.equal(body.get("text"), "private-message");
      assert.equal(await body.get("attachments").text(), "private-content");
      assert.doesNotMatch(JSON.stringify(diagnostics), /private/);
    } finally {
      watch.close();
    }
  });
});
