import assert from "node:assert/strict";
import test from "node:test";

test("copy reads only the diagnostic and selects it if clipboard access fails", async () => {
  const text = {
    value: "Canai · Needs input\nOnly sanitized evidence",
    hidden: true,
    focus() { this.focused = true; },
    select() { this.selected = true; }
  };
  const status = {};
  const button = {
    parentElement: {
      textContent: "private prompt and raw failure",
      querySelector: selector => ({
        "[data-diagnostic-text]": text,
        "[data-copy-status]": status
      })[selector]
    },
    addEventListener(type, handler) { this[type] = handler; }
  };
  globalThis.document = { querySelectorAll: () => [button] };
  const copies = [];
  Object.defineProperty(globalThis, "navigator", {
    configurable: true,
    value: { clipboard: { writeText: async value => copies.push(value) } }
  });
  await import("../../main/resources/static/ticket-diagnostic.js");
  assert.deepEqual(copies, []);
  await button.click();
  assert.deepEqual(copies, [text.value]);
  assert.equal(status.textContent, "Diagnostic copied.");
  assert.equal(text.hidden, true);
  navigator.clipboard = undefined;
  await button.click();
  assert.ok(text.focused && text.selected && !text.hidden);
  assert.match(status.textContent, /manually/);
});
