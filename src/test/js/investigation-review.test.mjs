import assert from "node:assert/strict";
import test from "node:test";
import { review } from "../../main/resources/static/investigation-review.js";

// Minimal card template and input events used by the proposal review.
class Element {
  checked = false;
  children = [];
  dataset = {};
  fields = {};
  constructor(tag) { this.tag = tag; }
  contains() { return false; }
  querySelector(selector) {
    const field = this.fields[selector];
    return this.children.includes(field) ? field : null;
  }
  removeAttribute(name) { delete this[name]; }
  remove() { this.parentElement.children = this.parentElement.children.filter(c => c !== this); }
  before(child) {
    const siblings = this.parentElement.children;
    siblings.splice(siblings.indexOf(this), 0, child);
  }
  replaceWith(child) { this.before(child); this.remove(); }
  append(...items) {
    for (const item of items) {
      const child = typeof item === "string" ? { textContent: item } : item;
      child.parentElement = this;
      this.children.push(child);
    }
  }
  setAttribute(name, value) { this[name] = value; }
  replaceChildren(...items) { this.children = []; this.append(...items); }
  addEventListener(event, handler) { this[event] = handler; }
  find(tag) {
    return [this, ...this.children.flatMap(item => item.find?.(tag) || [])]
      .filter(node => node.tag === tag);
  }
}

function card() {
  const item = new Element("li");
  const footer = new Element("footer");
  item.fields = { "h3 button": new Element("button"), ".ticket-category-labels": new Element("ul"),
    ".proposal-summary": new Element("div"), footer, dialog: new Element("dialog") };
  footer.fields = { ".chat-info": new Element("span"), "[role=alert]": new Element("span"),
    "[data-review]": new Element("a"), "[data-register]": new Element("button"),
    ".reject-suggestion": new Element("button"), "[name=ready]": new Element("input"),
    "[name=skipDesign]": new Element("input"), "[name=aiTests]": new Element("input") };
  footer.fields[".reject-suggestion"].textContent = "Reject";
  item.append(...Object.values(item.fields));
  footer.append(...Object.values(footer.fields));
  return item;
}

function preview(promotions = [], accepted = true, existing = []) {
  globalThis.location = { origin: "http://localhost" };
  globalThis.document = { createElement: tag => new Element(tag), importNode: card,
    getElementById: () => ({ content: {} }) };
  const proposals = [[], [1], [1], [2, 3]].map((dependsOn, index) => ({
    title: ["Base", "Left", "Right", "Join"][index], text: "Work", dependsOn,
    dependsOnTicketIds: existing[index] || [],
    proposedTestableGoals: [], categories: index === 1 ? ["Storage"] : [], attachmentIds: [],
    designEngine: { harness: "fixture" }, implementationEngine: { harness: "fixture" }
  }));
  let saved, request;
  const { area: form, update } = review({ proposals, promotions }, [], "board",
    async (action, data) => {
      request = { action, data };
      saved = data.selected;
      return accepted;
    }, { revision: "initial" });
  const submit = form.find("button").find(button => button.textContent === "Create selected in To do");
  const rows = form.find("fieldset").map(row =>
    row.find("input").filter(item => item.type === "checkbox"));
  return { form, rows, submit, update, request: () => request, result: () => saved,
    save: async () => { await submit.onclick(); return saved; } };
}

test("reject waits for confirmation and the saved review before excluding a prerequisite", async () => {
  const { form, request, update, save } = preview();
  const reject = form.find("button").find(item => item.textContent === "Reject");
  globalThis.confirm = message => {
    assert.match(message, /Base.*prerequisite/);
    return false;
  };
  await reject.onclick();
  assert.equal(request(), undefined);
  globalThis.confirm = () => true;
  await reject.onclick();
  assert.equal(request().action, "reject-suggestion");
  assert.equal(request().data.number, 1);
  assert.equal(form.find("footer").length, 4);
  update([], "changed", [1]);
  assert.equal(form.find("footer").length, 3);
  const editor = new URL(form.find("footer")[0].querySelector("[data-review]").href);
  assert.equal(editor.searchParams.get("revision"), "changed");
  assert.deepEqual(editor.searchParams.getAll("prerequisites"), []);
  assert.deepEqual((await save()).map(row => [row.number, row.dependsOn]),
    [[2, []], [3, []], [4, [2, 3]]]);
});

test("undo waits for confirmation and restores reviewed choices in proposal order", async () => {
  const { form, rows, request, update, save } = preview();
  const base = form.find("footer")[0];
  base.querySelector("[name=ready]").checked = true;
  rows[2][1].checked = false;
  update([], "rejected", [1, 3]);
  const undo = form.find("button").find(item => item.textContent === "Undo rejection");
  await undo.onclick();
  assert.equal(request().action, "undo-rejection");
  assert.equal(request().data.number, 1);
  assert.equal(form.inert, true);
  assert.equal(form.find("footer").length, 2);
  update([], "restored", [3]);
  assert.equal(form.inert, false);
  assert.equal(form.find("footer")[0], base);
  const left = new URL(form.find("footer")[1].querySelector("[data-review]").href);
  assert.equal(left.searchParams.get("revision"), "restored");
  assert.deepEqual(left.searchParams.getAll("prerequisites"), ["1"]);
  assert.deepEqual((await save()).map(row => [row.number, row.dependsOn, row.ready]),
    [[1, [], true], [2, [1], false], [4, [2], false]]);
  update([{ number: 1, ticketId: "CA-261218-7E4A8B" }], "registered", [3]);
  update([{ number: 1, ticketId: "CA-261218-7E4A8B" }], "all restored", []);
  assert.deepEqual((await save()).map(row => [row.number, row.dependsOn]),
    [[2, [1]], [3, []], [4, [2, 3]]]);
});

test("a failed undo keeps the rejection available for retry", async () => {
  const { form, update } = preview([], false);
  update([], "rejected", [1, 2, 3, 4]);
  const undo = form.find("button").find(item => item.textContent === "Undo rejection");
  await undo.onclick();
  assert.equal(form.inert, false);
  assert.ok(form.find("button").includes(undo));
  assert.equal(form.find("footer").length, 0);
});

test("Create all includes unchecked suggestions with reviewed options and skips receipts", async () => {
  const { form, rows, submit, update, result } = preview();
  const createAll = form.find("button").find(button => button.textContent === "Create all");
  assert.equal(createAll.hidden, false);
  const footers = form.find("footer");
  footers[1].querySelector("[name=ready]").checked = true;
  footers[3].querySelector("[name=skipDesign]").checked = true;
  rows[3][3].checked = false;
  for (const row of rows) row[0].checked = false;
  form.input();
  const base = { number: 1, ticketId: "CA-261218-7E4A8B" };
  update([base]);
  assert.ok(submit.disabled);
  assert.ok(!createAll.disabled && !createAll.hidden);
  await createAll.onclick();
  assert.equal(form.inert, true);
  assert.deepEqual(result().map(item => [item.number, item.dependsOn, item.ready, item.skipDesign]),
    [[2, [1], true, false], [3, [1], false, false], [4, [2], false, true]]);
  update([base, { number: 2, ticketId: "CA-261218-7E4A8C" },
    { number: 3, ticketId: "CA-261218-7E4A8D" }]);
  assert.equal(createAll.hidden, true);
});

test("rejected Create all restores the review without changing the selection", async () => {
  const { form, rows, save } = preview([], false);
  rows[3][0].checked = false;
  form.input();
  await form.find("button").find(button => button.textContent === "Create all").onclick();
  assert.equal(form.inert, false);
  assert.deepEqual((await save()).map(item => item.number), [1, 2, 3]);
});

test("selected join previews and registers unchecked prerequisites once in dependency order", async () => {
  const { form, rows, submit, save } = preview();
  for (const row of rows.slice(0, 3)) row[0].checked = false;
  form.input();
  assert.match(form.find("p").at(-1).textContent, /1. Base, 2. Left, 3. Right/);
  assert.ok(!submit.disabled);
  assert.deepEqual((await save()).map(edit => edit.dependsOn), [[], [1], [1], [2, 3]]);
});

test("quick and full registration carry per-ticket choices and omit unrelated edits", async () => {
  const { form, rows, result } = preview();
  const footers = form.find("footer");
  footers[0].querySelector("[name=skipDesign]").checked = true;
  footers[1].querySelector("[name=ready]").checked = true;
  footers[1].querySelector("[name=aiTests]").checked = true;
  rows[3][3].checked = false;
  rows[2][1].checked = false;
  form.input();
  const join = footers[3];
  assert.equal(join.querySelector(".chat-info").textContent, "Will register first · 1. Base, 2. Left");
  const params = new URL(join.querySelector("[data-review]").href).searchParams;
  assert.deepEqual(params.getAll("prerequisites"), ["2"]);
  assert.deepEqual(JSON.parse(params.get("reviewOptions")), [
    { number: 1, ready: false, skipDesign: true, aiTests: false, dependsOn: [], dependsOnTicketIds: [] },
    { number: 2, ready: true, skipDesign: false, aiTests: true, dependsOn: [1], dependsOnTicketIds: [] },
    { number: 3, ready: false, skipDesign: false, aiTests: false, dependsOn: [], dependsOnTicketIds: [] }
  ]);
  await join.querySelector("[data-register]").onclick();
  assert.deepEqual(result().map(item => item.categories), [[], ["Storage"], []]);
  assert.deepEqual(result().map(item => [item.number, item.ready, item.skipDesign]),
    [[1, false, true], [2, true, false], [4, false, false]]);
});

test("correcting a link keeps the original number of a published prerequisite", async () => {
  const { form, rows, submit, save } = preview([{ number: 1, ticketId: "CA-261218-7E4A8B" }]);
  assert.equal(form.find("a")[0].href, "/r/board/tickets/CA-261218-7E4A8B");
  rows[0][0].checked = false;
  form.input();
  assert.ok(!submit.disabled);
  assert.match(form.find("p").at(-1).textContent, /2. Left/);
  rows[2][2].checked = false;
  form.input();
  assert.ok(!submit.disabled);
  assert.deepEqual((await save()).map(edit => [edit.number, edit.dependsOn]), [[3, [1]], [4, [3]]]);
});

test("individual registration and editor keep reviewed links and options after a receipt", async () => {
  const { form, rows, update, result } = preview();
  const footer = form.find("footer")[1];
  const submit = footer.querySelector("[data-register]");
  assert.ok(!submit.disabled);
  footer.querySelector("[name=ready]").checked = true;
  footer.querySelector("[name=skipDesign]").checked = true;
  rows[2][1].checked = false;
  form.input();
  update([{ number: 1, ticketId: "CA-261218-7E4A8B" }], "updated");
  assert.ok(!submit.disabled);
  const params = new URL(footer.querySelector("[data-review]").href).searchParams;
  assert.equal(params.get("revision"), "updated");
  assert.deepEqual(params.getAll("prerequisites"), ["1"]);
  assert.equal(params.get("ready"), "true");
  assert.equal(params.get("skipDesign"), "true");
  assert.equal(rows[2][1].checked, false);
  await submit.onclick();
  assert.deepEqual(result().map(edit => [edit.number, edit.dependsOn, edit.ready, edit.skipDesign]),
    [[2, [1], true, true]]);
});

test("reviewed IDs follow their proposal through editor links and receipt updates", async () => {
  const id = "CA-261218-7E4A8B";
  const corrected = "CA-261218-7E4A8C";
  const { form, rows, save, update } = preview([], true, [[], [id], [id]]);
  const selected = rows[1].at(-1);
  assert.equal(selected.checked, true);
  selected.checked = false;
  rows[2].at(-1).checked = false;
  form.find("fieldset")[1].find("input").at(-1).value = corrected;
  form.input();
  update([{ number: 1, ticketId: "CA-261218-7E4A8D" }], "current");
  const editor = form.find("footer").map(row => new URL(row.querySelector("[data-review]").href));
  assert.deepEqual(editor[0].searchParams.getAll("existing"), [corrected]);
  assert.deepEqual(editor[1].searchParams.getAll("existing"), []);
  const earlier = JSON.parse(editor[2].searchParams.get("reviewOptions"));
  assert.deepEqual(earlier.map(row => row.dependsOnTicketIds), [[corrected], []]);
  assert.deepEqual((await save()).map(row => row.dependsOnTicketIds), [[corrected], [], []]);
});
