import assert from "node:assert/strict";
import test from "node:test";
import { enableMessages } from "../../main/resources/static/exchange-messages.js";

function control() {
  return {
    addEventListener(event, handler) { this[event] = handler; },
    removeEventListener(event) { delete this[event]; },
    setAttribute(name, value) { this[name] = value; },
    focus() { this.focused = true; }
  };
}

function messageBlock() {
  const fields = {"h3": {}, "pre": {}, '[role="status"]': {}};
  const buttons = [control(), control()];
  return {
    fields, buttons,
    querySelector: selector => fields[selector],
    querySelectorAll: () => buttons
  };
}

test("refreshes history on selection while preserving the unsaved editor", async () => {
  const draft = {title: "Unsaved", uploads: ["file.txt"]};
  const editor = {...control(), id: "ticket-panel", draft, querySelectorAll: () => []};
  const retry = control();
  const content = {
    replaceChildren(rows) { this.rows = rows; },
    querySelectorAll: () => []
  };
  const fields = {"[data-history-status]": {}, "[data-history-retry]": retry,
    "[data-history-content]": content};
  const panel = {...control(), id: "ai-history", dataset: {url: "/history"},
    querySelector: selector => fields[selector]};
  const ticket = {...control(), hash: "#ticket-panel"};
  const historyTab = {...control(), hash: "#ai-history"};
  const list = {...control(), querySelectorAll: () => [ticket, historyTab], dataset: {},
    contains: () => false};
  const elements = {"ticket-panel": editor, "ai-history": panel, "history-tab": historyTab};
  globalThis.document = {
    querySelector: () => list,
    getElementById: id => elements[id]
  };
  globalThis.window = control();
  globalThis.location = {hash: ""};
  globalThis.history = {pushState(data, title, hash) { location.hash = hash; }};
  globalThis.MutationObserver = class {
    constructor(callback) { this.callback = callback; }
    observe(target) { target.changed = this.callback; }
  };
  const rows = {dataset: {historyCount: "3"}};
  globalThis.DOMParser = class {
    parseFromString() { return {querySelector: () => rows}; }
  };
  const calls = [];
  globalThis.fetch = async url => {
    calls.push(url);
    return {ok: calls.length > 1, text: async () => "<div data-history-count='3'></div>"};
  };
  await import("../../main/resources/static/ticket-history.js");
  assert.equal(ticket["aria-selected"], "true");
  assert.equal(panel.hidden, true);
  assert.deepEqual(calls, []);
  list.click({target: {closest: () => historyTab}, button: 0, preventDefault() {}});
  assert.equal(panel.hidden, false);
  assert.equal(editor.hidden, true);
  await panel.changed();
  assert.equal(retry.hidden, false);
  await retry.click();
  assert.equal(retry.hidden, true);
  assert.equal(historyTab.textContent, "AI history (3)");
  assert.equal(content.rows, rows);
  list.keydown({target: historyTab, key: "ArrowLeft", preventDefault() {}});
  await panel.changed();
  assert.deepEqual(calls, ["/history", "/history"]);
  assert.equal(editor.hidden, false);
  assert.equal(ticket.focused, true);
  assert.equal(editor.draft, draft);
  assert.equal(editor.draft.title, "Unsaved");
});

function exchangeFixture() {
  const details = {...control(), open: false};
  const status = {};
  const retry = control();
  const target = {
    dataset: {exchange: "exchange-id"},
    closest: () => details,
    querySelector: selector => selector === "button" ? retry : status,
    replaceChildren(...children) { this.messages = children; }
  };
  const downloads = [];
  const copies = [];
  globalThis.document = {
    getElementById: () => ({content: {firstElementChild: {cloneNode: messageBlock}}}),
    createElement: () => ({click() { downloads.push(this); }})
  };
  enableMessages({querySelectorAll: () => [target]}, "/history");
  return {target, details, status, retry, downloads, copies};
}

test("loads on expansion only and copies and downloads exact untrusted text", async () => {
  Object.defineProperty(globalThis, "navigator", {
    configurable: true,
    value: {clipboard: {writeText: async text => copies.push(text)}}
  });
  const messages = {
    request: "\n  context\r\n<script>alert('x')</script>\t ",
    response: "{broken\n</pre><img onerror=alert(1)>β\n"
  };
  const calls = [];
  globalThis.fetch = async url => {
    calls.push(url);
    return {ok: calls.length > 1, json: async () => messages};
  };
  const {target, details, retry, downloads, copies} = exchangeFixture();
  assert.deepEqual(calls, []);
  details.open = true;
  await details.toggle();
  assert.equal(retry.hidden, false);
  await retry.click();
  assert.deepEqual(calls, ["/history/exchange-id", "/history/exchange-id"]);
  assert.equal(details.toggle, undefined);
  const blobs = [];
  URL.createObjectURL = blob => { blobs.push(blob); return "blob:test"; };
  for (const [index, name] of ["request", "response"].entries()) {
    const block = target.messages[index];
    assert.equal(block.fields.pre.textContent, messages[name]);
    assert.equal(block.fields.pre.innerHTML, undefined);
    await block.buttons[0].click();
    assert.equal(copies[index], messages[name]);
    block.buttons[1].click();
    assert.equal(downloads[index].download, "exchange-id-" + name + ".txt");
    assert.equal(await blobs[index].text(), messages[name]);
  }
});

test("a request without a response remains inspectable", async () => {
  globalThis.fetch = async () => ({ok: true, json: async () => ({request: "pending\n"})});
  const {target, details, status} = exchangeFixture();
  details.open = true;
  await details.toggle();
  assert.equal(target.messages[0].fields.pre.textContent, "pending\n");
  assert.equal(target.messages[1], status);
  assert.equal(status.textContent, "No response recorded.");
});
