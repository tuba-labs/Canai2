import assert from "node:assert/strict";
import test from "node:test";
import { review } from "../../main/resources/static/investigation-review.js";

// Only the element, text sibling and input events used by the review form.
class Element {
  children = [];
  constructor(tag) { this.tag = tag; }
  append(...items) {
    for (const item of items) {
      const child = typeof item === "string" ? { textContent: item } : item;
      if (this.children.length) this.children.at(-1).nextSibling = child;
      this.children.push(child);
    }
  }
  setAttribute(name, value) { this[name] = value; }
  replaceChildren() { this.children = []; }
  addEventListener(event, handler) { this[event] = handler; }
  find(tag) {
    return [this, ...this.children.flatMap(item => item.find?.(tag) || [])]
      .filter(node => node.tag === tag);
  }
}

function preview(promotions = []) {
  globalThis.document = { createElement: tag => new Element(tag) };
  const proposals = [[], [1], [1], [2, 3]].map((dependsOn, index) => ({
    title: ["Base", "Left", "Right", "Join"][index], text: "Work", dependsOn,
    proposedTestableGoals: [], categories: [], attachmentIds: [],
    designEngine: { harness: "fixture" }, implementationEngine: { harness: "fixture" }
  }));
  let saved;
  const form = review({ proposals, promotions }, [], "board",
    async (_, { selected }) => { saved = selected; return true; }, true);
  const submit = form.find("button").at(-1);
  const rows = form.find("fieldset").map(row =>
    row.find("input").filter(item => item.type === "checkbox"));
  return { form, rows, submit, save: async () => { await submit.onclick(); return saved; } };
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
