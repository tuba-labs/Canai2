import assert from "node:assert/strict";
import test from "node:test";
import { review } from "../../main/resources/static/investigation-review.js";

// Minimal card template and input events used by the proposal review.
class Element {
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
    footer, dialog: new Element("dialog") };
  footer.fields = { "[name=ready]": new Element("input"), "[name=skipDesign]": new Element("input"),
    "[data-review]": new Element("a"), "[data-register]": new Element("button"),
    ".chat-info": new Element("span"), "[role=alert]": new Element("span") };
  item.append(...Object.values(item.fields));
  footer.append(...Object.values(footer.fields));
  return item;
}

function preview(promotions = []) {
  globalThis.location = { origin: "http://localhost" };
  globalThis.document = { createElement: tag => new Element(tag), importNode: card,
    getElementById: () => ({ content: {} }) };
  const proposals = [[], [1], [1], [2, 3]].map((dependsOn, index) => ({
    title: ["Base", "Left", "Right", "Join"][index], text: "Work", dependsOn,
    proposedTestableGoals: [], categories: [], attachmentIds: [],
    designEngine: { harness: "fixture" }, implementationEngine: { harness: "fixture" }
  }));
  let saved;
  const { area: form, update } = review({ proposals, promotions }, [], "board",
    async (_, { selected }) => { saved = selected; return true; }, { revision: "initial" });
  const submit = form.find("button").at(-1);
  const rows = form.find("fieldset").map(row =>
    row.find("input").filter(item => item.type === "checkbox"));
  return { form, rows, submit, update, result: () => saved, save: async () => { await submit.onclick(); return saved; } };
}

test("siblings, join and include prerequisite keep one-based positions", async () => {
  const { form, rows, submit, save } = preview();
  rows[0][0].checked = false;
  form.input();
  assert.ok(submit.disabled);
  assert.deepEqual(form.find("p").map(p => p.textContent), [
    "2. Left requires 1. Base. Include it or clear this link.",
    "3. Right requires 1. Base. Include it or clear this link."
  ]);
  form.find("button").find(control => control.textContent === "Include prerequisite").onclick();
  assert.ok(!submit.disabled);
  assert.deepEqual((await save()).map(edit => edit.dependsOn), [[], [1], [1], [2, 3]]);
});

test("correcting a link keeps the original number of a published prerequisite", async () => {
  const { form, rows, submit, save } = preview([{ number: 1, ticketId: "CA-261218-7E4A8B" }]);
  assert.equal(form.find("a")[0].href, "/r/board/tickets/CA-261218-7E4A8B");
  rows[0][0].checked = false;
  form.input();
  assert.ok(submit.disabled);
  rows[2][2].checked = false;
  form.input();
  assert.ok(!submit.disabled);
  assert.deepEqual((await save()).map(edit => [edit.number, edit.dependsOn]), [[3, [1]], [4, [3]]]);
});

test("individual registration and editor keep reviewed links and options after a receipt", async () => {
  const { form, rows, update, result } = preview();
  const footer = form.find("footer")[1];
  const submit = footer.querySelector("[data-register]");
  assert.ok(submit.disabled);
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
