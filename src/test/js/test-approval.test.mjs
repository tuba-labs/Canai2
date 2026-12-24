import assert from "node:assert/strict";
import test from "node:test";
import { setupBoardActions } from "../../main/resources/static/board-actions.js";

function ticket(value, unapproved, replacements = 0) {
  return { name: "selected", checked: true, value,
    matches() { return this.checked && !this.disabled && !this.filtered; },
    dataset: { unapproved, replacements, revision: "snapshot" } };
}

function approval(checks, mutate, id = "approve-tests") {
  const buttons = ["all", "unanswered", "cancel", "done", "retry", "confirm"]
    .map(value => ({ value, focus() {} }));
  const checkbox = { focus() {}, reportValidity() { return this.checked; } };
  const status = { after(node) { this.bar = node; } };
  const progress = { hidden: false, setAttribute(name, value) { this[name] = value; } };
  const issues = [];
  const nodes = { "h2": {}, "[role=status]": status, '[value="done"]': buttons[3],
    "[data-recovery-confirm]": { querySelector: () => checkbox },
    ul: { set textContent(value) { issues.length = 0; }, append(item) { issues.push(item.textContent); } } };
  const dialog = {
    ownerDocument: { defaultView: new EventTarget(), getElementById: () => null,
      createElement: tag => tag === "progress" ? progress : {} },
    addEventListener(type, handler) { this[type + "Handler"] = handler; },
    removeEventListener() {},
    querySelector: name => nodes[name],
    querySelectorAll: () => buttons,
    showModal() { this.open = true; },
    close() { this.open = false; this.closeHandler(); }
  };
  const replacement = { focus() { this.focused = true; } };
  const cancel = Object.assign(new EventTarget(), { hidden: true });
  const board = { addEventListener(type, handler) { this[type] = handler; },
    querySelector: selector => selector === "#cancel-statistics" ? cancel
      : selector === "#retry-failed" ? replacement : dialog,
    querySelectorAll: () => checks.filter(card => !card.hidden) };
  setupBoardActions(board, mutate);
  const elements = Object.assign(checks, { ticketToken: { value: "token" } });
  const form = { id, getAttribute: () => "/submit", elements };
  const submit = (event = {}) => board.submit({ target: form, preventDefault() {}, ...event });
  const click = value => dialog.clickHandler({ target: { closest: () => buttons.find(b => b.value === value) } });
  const retry = (button = { dataset: { url: "/retry" } }) =>
    board.click({ target: { closest: () => button } });
  return { submit, click, retry, dialog, status, progress, issues, checkbox, replacement, cancel,
    visible: () => buttons.filter(b => !b.hidden).map(b => b.value) };
}

test("card retry closes and refreshes only after the queued result finishes streaming", async t => {
  const reload = t.mock.fn();
  globalThis.location = { reload };
  t.after(() => delete globalThis.location);
  let stream;
  const view = approval([], () =>
    new Response(new ReadableStream({ start(controller) { stream = controller; } }),
      { headers: { "Content-Type": "application/x-ndjson" } }));
  const work = view.retry({ closest: () => ({}),
    dataset: { url: "/retry-card", cardRetry: "A:1" } });
  const result = { total: 1, queued: ["A"], skipped: 0, failed: 0, issues: [] };
  stream.enqueue(new TextEncoder().encode(JSON.stringify({ type: "result", result }) + "\n"));
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(view.dialog.open, true);
  assert.equal(view.dialog.closedBy, "none");
  assert.equal(reload.mock.callCount(), 0);
  stream.close();
  await work;
  assert.equal(view.dialog.open, false);
  assert.equal(view.dialog.closedBy, "closerequest");
  assert.deepEqual(view.visible(), []);
  assert.equal(reload.mock.callCount(), 1);
});

test("card confirmation resets on dismissal and submits the reviewed evidence once", async () => {
  const requests = [];
  const view = approval([], (url, { body }) => {
    requests.push({ url, body });
    const result = { total: 1, queued: [], issues: ["A skipped. Recovery changed."] };
    return new Response(JSON.stringify({ type: "result", result }) + "\n",
      { headers: { "Content-Type": "application/x-ndjson" } });
  });
  const card = { dataset: { boardCard: "A" }, querySelector: () => ({ textContent: "Fix" }) };
  const button = { closest: () => card,
    dataset: { url: "/retry-card", cardRetry: "A:1", confirmation: "verified" } };
  view.retry(button);
  view.checkbox.checked = true;
  view.click("cancel");
  view.retry(button);
  view.dialog.closeHandler();
  assert.equal(view.checkbox.checked, false);
  view.click("confirm");
  assert.equal(requests.length, 0);
  button.dataset.cardRetry = "A:2";
  button.dataset.confirmation = "changed";
  view.checkbox.checked = true;
  const pending = view.click("confirm");
  view.click("confirm");
  await pending;
  assert.equal(requests.length, 1);
  assert.equal(requests[0].url, "/retry-card");
  assert.equal(requests[0].body.get("failure"), "A:1");
  assert.equal(requests[0].body.get("recoveryConfirmation"), "verified");
  assert.equal(view.dialog.open, true);
  assert.deepEqual(view.visible(), ["done"]);
  assert.equal(view.status.textContent, "A skipped. Recovery changed.");
});

test("retry keeps the confirmed attempts across polls and reports each outcome", async () => {
  const card = id => ({ dataset: { retry: id + ":1:attempt", boardCard: id },
    querySelector: () => ({ textContent: "Title " + id }) });
  const cards = [card("A"), card("B"), card("C"), card("D"), { ...card("E"), hidden: true }];
  const requests = [];
  const result = { total: 3, queued: ["A"], skipped: 1, failed: 1,
    issues: ["B skipped. Already queued.", "C failed. Check Problems."] };
  const view = approval(cards, (url, { body }) => {
    requests.push({ url, body });
    return new Response(JSON.stringify({ type: "result", result }) + "\n",
      { headers: { "Content-Type": "application/x-ndjson" } });
  });
  view.retry();
  assert.match(view.status.textContent, /agent tokens/);
  assert.deepEqual(view.issues, ["A · Title A", "B · Title B", "C · Title C", "D · Title D"]);
  await view.click("cancel");
  assert.equal(requests.length, 0);
  assert.equal(view.replacement.focused, true);
  view.retry();
  cards[3].dataset.retry = "D:2:new";
  cards[4].hidden = false;
  await view.click("retry");
  assert.equal(requests.length, 1);
  assert.equal(requests[0].url, "/retry");
  assert.deepEqual(requests[0].body.getAll("selected"), ["A:1:attempt", "B:1:attempt", "C:1:attempt"]);
  assert.equal(requests[0].body.has("approveAllGoals"), false);
  assert.equal(view.status.textContent, "4 of 4 processed. 1 queued. 2 skipped. 1 failed.");
  assert.deepEqual(view.issues, [...result.issues,
    "D skipped. The ticket changed or is no longer visible.", "A queued."]);
});

function navigateToStatistics(t, view, count) {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  let strip;
  globalThis.window = Object.assign(new EventTarget(), { stop: t.mock.fn() });
  globalThis.document = {
    createElement: () => ({ setAttribute(name, value) { this[name] = value; },
      remove() { strip = undefined; } }),
    body: { append(node) { strip = node; } }
  };
  t.after(() => {
    window.dispatchEvent(new Event("pagehide"));
    delete globalThis.window;
    delete globalThis.document;
  });
  let stopped = false;
  view.submit({ submitter: { value: "statistics" },
    preventDefault() { assert.fail("statistics blocked"); },
    stopPropagation() { stopped = true; } });
  assert.ok(stopped);
  assert.ok(!view.dialog.open);
  assert.ok(view.cancel.hidden);
  assert.equal(strip, undefined);
  t.mock.timers.tick(200);
  assert.equal(strip.role, "progressbar");
  assert.equal(strip["aria-valuenow"], undefined);
  assert.equal(view.cancel.hidden, false);
  assert.equal(view.cancel.textContent, `Cancel loading statistics (${count} selected)`);
  view.cancel.dispatchEvent(new Event("click"));
  assert.equal(window.stop.mock.callCount(), 1);
  assert.ok(view.cancel.hidden);
  assert.equal(strip, undefined);
}

test("statistics uses delayed cancellable progress and submits to its own action", t => {
  const view = approval([ticket("first:1", 2)], () => assert.fail("unexpected approval"));
  navigateToStatistics(t, view, 1);
});

test("AI-only tickets stay selectable for statistics and never enter approval requests", async t => {
  const ai = ticket("ai:1", 2);
  ai.dataset.aiOnly = "true";
  const checks = [ai];
  const requests = [];
  const view = approval(checks, (url, { body }) => {
    requests.push(body.getAll("selected"));
    return new Response(JSON.stringify({ type: "result", result: { total: 1, issues: [] } }) + "\n",
      { headers: { "Content-Type": "application/x-ndjson" } });
  });
  view.submit();
  assert.ok(!view.dialog.open);
  checks.push(ticket("manual:1", 1));
  view.submit();
  assert.match(view.status.textContent, /1 remaining goal.*1 selected ticket/);
  await view.click("all");
  assert.deepEqual(requests, [["manual:1:snapshot"]]);
  const statistics = approval([ai], () => assert.fail("unexpected approval"));
  navigateToStatistics(t, statistics, 1);
});

test("investigation statistics navigates without archiving the selection", t => {
  const view = approval([ticket("a"), ticket("b")], () => assert.fail("unexpected archive"),
    "investigation-actions");
  navigateToStatistics(t, view, 2);
});

test("empty, complete and cancelled selections send no approval", async () => {
  const checks = [];
  const view = approval(checks, () => assert.fail("unexpected request"));
  view.submit();
  assert.ok(!view.dialog.open);
  checks.push(ticket("first:1", 0), { ...ticket("other:1", 2), checked: false });
  view.submit();
  assert.deepEqual(view.visible(), ["done"]);
  await view.click("done");
  checks.push(ticket("last:2", 1));
  view.submit();
  assert.deepEqual(view.visible(), ["all", "cancel"]);
  await view.click("cancel");
  assert.ok(!view.dialog.open);
});

test("one confirmation captures checked revisions and shows streamed progress", async () => {
  let stream;
  let processed;
  const update = new Promise(resolve => { processed = resolve; });
  const requests = [];
  const checks = [ticket("first:1", 2, 1), ticket("second:3", 1), { ...ticket("third:1", 1), checked: false }];
  const view = approval(checks, (url, options) => {
    requests.push(options);
    return new Response(new ReadableStream({ start(controller) { stream = controller; } }),
      { headers: { "Content-Type": "application/x-ndjson" } });
  });
  view.submit();
  assert.match(view.status.textContent, /3 remaining goals.*2 selected tickets.*replaces 1 result/);
  assert.deepEqual(view.visible(), ["all", "unanswered", "cancel"]);
  assert.equal(view.status.bar, undefined);
  checks[0].value = "first:2";
  const work = view.click("all");
  await view.click("all");
  assert.equal(requests.length, 1);
  assert.deepEqual(requests[0].body.getAll("selected"), ["first:1:snapshot", "second:3:snapshot"]);
  assert.equal(requests[0].body.get("approveAllGoals"), "true");
  assert.equal(view.status.bar, view.progress);
  assert.equal(view.progress.max, 100);
  assert.equal(view.progress["aria-label"], "Tickets processed");
  assert.equal(view.progress.value, 0);
  let blocked = false;
  view.dialog.cancelHandler({ preventDefault() { blocked = true; } });
  assert.ok(blocked);
  assert.equal(view.dialog.closedBy, "none");
  Object.defineProperty(view.progress, "value", { set: processed });
  stream.enqueue(new TextEncoder().encode('{"type":"progress","progress":50,"message":"1 of 2"}\n'));
  assert.equal(await update, 50);
  assert.equal(view.status.textContent, "1 of 2");
  stream.enqueue(new TextEncoder().encode('{"type":"result","result":{"total":2,"issues":[]}}\n'));
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(view.dialog.closedBy, "none");
  assert.deepEqual(view.visible(), []);
  stream.close();
  await work;
  assert.equal(view.dialog.closedBy, "closerequest");
  assert.deepEqual(view.visible(), ["done"]);
  assert.match(view.status.textContent, /2 of 2 processed/);
});

test("reports skipped tickets separately at completion", async () => {
  const result = { total: 2, issues: ["second changed and was skipped."] };
  const view = approval([ticket("first:1", 1, 1), ticket("second:1", 1, 1)],
    () => new Response(JSON.stringify({ type: "result", result }) + "\n",
      { headers: { "Content-Type": "application/x-ndjson" } }));
  view.submit();
  assert.deepEqual(view.visible(), ["all", "cancel"]);
  await view.click("all");
  assert.equal(view.progress.value, 100);
  assert.deepEqual(view.issues, result.issues);
  assert.match(view.status.textContent, /1 with all goals passed/);
});

test("fifty tickets with unanswered goals need one confirmation and one request", async () => {
  const checks = Array.from({ length: 50 }, (_, i) => ticket("ticket" + i + ":1", 2));
  const requests = [];
  const view = approval([...checks, { ...ticket("unavailable:1", 5), disabled: true }],
    (url, options) => {
      requests.push(options.body.getAll("selected"));
      return new Response('{"type":"result","result":{"total":50,"issues":[]}}\n',
        { headers: { "Content-Type": "application/x-ndjson" } });
    });
  view.submit();
  assert.equal(requests.length, 0);
  assert.match(view.status.textContent, /100 remaining goals.*50 selected tickets/);
  assert.deepEqual(view.visible(), ["all", "cancel"]);
  await view.click("all");
  assert.deepEqual(requests, [checks.map(box => box.value + ":snapshot")]);
  assert.match(view.status.textContent, /50 of 50 processed.*50 with all goals passed/);
});

test("unanswered only never authorizes replacements or retries interrupted writes", async () => {
  const requests = [];
  const view = approval([ticket("first:1", 2, 1)], (_, options) => {
    requests.push(options.body);
    throw new Error("offline");
  });
  view.submit();
  await view.click("unanswered");
  assert.equal(requests.length, 1);
  assert.equal(requests[0].get("approveAllGoals"), "false");
  assert.deepEqual(requests[0].getAll("selected"), ["first:1:snapshot"]);
  assert.match(view.status.textContent, /Check the board/);
  assert.deepEqual(view.visible(), ["done"]);
});

for (const [id, value, outcome] of [
  ["todo-actions", "READY", "marked ready"],
  ["todo-actions", "UNREADY", "marked unready"],
  ["todo-actions", "DELETE", "deleted"],
  ["investigation-actions", "", "archived"],
  ["investigation-actions", "TRASH", "trashed"]
]) {
  test("streams one request for visible checked items when " + outcome, async () => {
    const checks = [ticket("first:2"), ticket("second:4"), { ...ticket("hidden:1"), filtered: true },
      { ...ticket("working:1"), disabled: true }, { ...ticket("other:3"), checked: false }];
    const requests = [];
    const result = { total: 2, succeeded: 1, issues: ["Skipped 1"] };
    const view = approval(checks, (url, options) => {
      requests.push({ url, ...options });
      return new Response(JSON.stringify({ type: "result", result }) + "\n",
        { headers: { "Content-Type": "application/x-ndjson" } });
    }, id);
    const submitter = { value, hasAttribute: () => value === "TRASH", formAction: "/trash" };
    view.submit({ submitter, defaultPrevented: true });
    assert.equal(requests.length, 0);
    view.submit({ submitter });
    view.submit({ submitter });
    assert.equal(requests.length, 1);
    const { url, body, headers } = requests[0];
    assert.equal(url, value === "TRASH" ? "/trash" : "/submit");
    assert.equal(headers.Accept, "application/x-ndjson");
    assert.equal(body.get("action"), id === "todo-actions" ? value : null);
    assert.deepEqual(body.getAll("selected"), ["first:2", "second:4"]);
    assert.equal(view.progress.value, 0);
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(view.progress.value, 100);
    assert.deepEqual(view.issues, result.issues);
    assert.equal(view.status.textContent, "2 of 2 processed. 1 " + outcome + ".");
  });
}
