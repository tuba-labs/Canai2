import assert from "node:assert/strict";
import test from "node:test";
import { setImmediate } from "node:timers/promises";

test("only a user submission can post, including after availability and session recovery", async t => {
  const page = { dataset: { token: "private-token" } };
  const state = { phase: "NORMAL", instance: "a", status: "/status", session: "/session" };
  const fields = { strong: {}, span: {} };
  const notice = { dataset: state, querySelector: key => fields[key] };
  globalThis.document = Object.assign(new EventTarget(), {
    getElementById: () => notice, querySelector: () => page,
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
  let check;
  let submit;
  t.mock.method(globalThis, "fetch", async (url, options) => {
    if (options.method === "POST") {
      writes.push(options);
      return submit();
    }
    if (url === state.session && check) return check();
    const headers = url === state.session ? { "X-Canai-Token": "private-renewed" } : {};
    return Response.json({ status: { phase, instance: "a" }, heading: phase,
      detail: phase === "NORMAL" ? "" : "Paused for restart." }, { headers });
  });
  const { investigationPost } = await import("../../main/resources/static/investigation-post.js");
  let warning;
  const uncertain = [];
  const post = investigationPost(page, () => "private-revision",
    message => { warning = message; }, action => uncertain.push(action));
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
    check = () => new Response("Restart in progress.", {
      status: 503, headers: { "X-Canai-Restart": "RESTARTING" }
    });
    assert.equal(await send(), false);
    assert.equal(warning, "Message not sent. Restart in progress.");
    assert.equal(writes.length, 0);
    check = undefined;
    await refresh();
    assert.equal(warning, "");
  });

  await t.test("validation and revision errors survive refresh, restart clears on recovery", async () => {
    for (const status of [400, 409]) {
      submit = () => new Response("private-detail " + status, { status });
      assert.equal(await send(), false);
      await refresh();
      assert.equal(warning, "private-detail " + status);
    }
    submit = () => new Response("New AI requests paused.", {
      status: 503, headers: { "X-Canai-Restart": "AI" }
    });
    assert.equal(await send(), false);
    assert.equal(warning, "New AI requests paused.");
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
});
