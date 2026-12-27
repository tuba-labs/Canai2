import assert from "node:assert/strict";
import test from "node:test";
import { bindKnowledgeText, defaultKnowledgeSummary } from "../../main/resources/static/knowledge-text.js";

test("summary previews hide file IDs before measuring the first line", () => {
  const link = "$" + "{attachment:515c122a-d7e0-4e13-8b27-854a73a00d09}";
  for (const prefix of ["See ", "x".repeat(170)]) {
    assert.equal(defaultKnowledgeSummary(prefix + link + "\nDetails"), prefix + "[attachment]");
  }
});

const NativeFormData = globalThis.FormData;
test.before(() => {
  globalThis.FormData = class extends NativeFormData {
    constructor(form) {
      super();
      if (form.elements.mode) this.set("mode", form.elements.mode.value);
    }
  };
});
test.after(() => { globalThis.FormData = NativeFormData; });

function review(mutate, initialMode = "REPLACE") {
  const fields = new Map();
  function field(selector) {
    if (!fields.has(selector)) {
      const element = new EventTarget();
      element.querySelector = field;
      element.dataset = {};
      element.removeAttribute = name => { delete element[name]; };
      fields.set(selector, element);
    }
    return fields.get(selector);
  }
  const mode = initialMode ? field("[data-knowledge-choice]") : null;
  if (mode) mode.value = initialMode;
  fields.set("textarea[name=summary]", null);
  const editor = field("body");
  editor.form = field("form");
  editor.form.elements = { mode, forceFact: mode ? undefined : field("forceFact") };
  editor.closest = () => field("scope");
  editor.focus = () => {};
  editor.value = initialMode === "APPEND" ? "First\n\nSecond" : "Second";
  field("[data-knowledge-appended]").textContent = "First\n\nSecond";
  field("[data-knowledge-proposed]").textContent = "Second";
  field("[data-fact-limit]").dataset.factLimit = "4";
  field("[data-rewrite-url]").dataset.rewriteUrl = "/proposal/rewrite";
  const button = field("[data-rewrite-fact]");
  button.addEventListener = (_, click) => { button.click = click; };
  bindKnowledgeText(editor, mutate);
  return { editor, mode, button, field };
}

test("forcing a fact hides the reference preview without changing the text", () => {
  const { editor, field } = review(null, null);
  const toggle = editor.form.elements.forceFact;
  for (const checked of [true, false]) {
    toggle.checked = checked;
    toggle.dispatchEvent(new Event("change"));
    assert.equal(field("[data-knowledge-fact]").hidden, !checked);
    assert.equal(field("[data-knowledge-preview]").hidden, checked);
    assert.equal(editor.value, "Second");
  }
});

test("manual merge starts with both texts and remembers edits across mode changes", () => {
  const { editor, mode } = review();
  function select(value) {
    mode.value = value;
    mode.dispatchEvent(new Event("change"));
  }
  assert.equal(editor.value, "Second");
  assert.ok(editor.readOnly);
  select("MERGE");
  assert.equal(editor.value, "First\n\nSecond");
  assert.equal(editor.readOnly, false);
  editor.value = "My draft";
  select("APPEND");
  assert.equal(editor.value, "First\n\nSecond");
  select("REPLACE");
  assert.equal(editor.value, "Second");
  select("MERGE");
  assert.equal(editor.value, "My draft");
});

test("a suggested fact stays separate until applied to the editable merge result", async () => {
  const { editor, mode, button, field } = review(async () => Response.json({fact: "📝abc"}), "APPEND");
  assert.ok(editor.readOnly);
  assert.ok(field("[data-knowledge-fact]").hidden);
  assert.equal(button.disabled, false);
  await button.click();
  assert.equal(editor.value, "First\n\nSecond");
  assert.equal(field("[data-fact-text]").textContent, "📝abc");
  assert.equal(field("[data-fact-suggestion]").hidden, false);
  field("[data-use-fact]").dispatchEvent(new Event("click"));
  assert.equal(mode.value, "MERGE");
  assert.equal(editor.readOnly, false);
  assert.equal(editor.value, "📝abc");
  assert.equal(field("[data-knowledge-count]").textContent, "4 characters");
  assert.equal(field("[data-knowledge-fact]").hidden, false);
  assert.ok(button.disabled);
  assert.ok(field("[data-knowledge-reference]").hidden);
  editor.value += "!";
  editor.dispatchEvent(new Event("input"));
  assert.equal(field("[data-knowledge-reference]").hidden, false);
  assert.equal(button.disabled, false);
  assert.equal(field("[data-knowledge-summary]").textContent, "📝abc!");
});

test("late replies and failed rewrites preserve a new proposal draft", async () => {
  let finish;
  const { editor, button, field } = review(() => new Promise(resolve => { finish = resolve; }), null);
  const pending = button.click();
  assert.ok(button.disabled);
  editor.value = "Manual edit";
  editor.dispatchEvent(new Event("input"));
  finish(Response.json({fact: "Old"}));
  await pending;
  assert.ok(field("[data-fact-suggestion]").hidden);
  assert.equal(button.disabled, false);
  const failed = button.click();
  finish(Response.json({error: "Try again."}, {status: 502}));
  await failed;
  assert.equal(field("[data-fact-status]").textContent, "Try again.");
  assert.equal(editor.value, "Manual edit");
});
