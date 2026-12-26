import assert from "node:assert/strict";
import test from "node:test";

test("search keeps selected tickets and the editor recomputes only unpublished prerequisites", async () => {
  const input = { value: "", addEventListener(type, handler) { this[type] = handler; } };
  const targets = ["Foundation CA-261219-ABC234", "Feature CA-261219-DEF567"].map(textContent => {
    const box = { checked: false };
    return { textContent, box, querySelector: () => box };
  });
  const items = [2, 3].map(proposal => ({ dataset: { proposal } }));
  const preview = { querySelectorAll: () => items };
  const selected = new Set([3]);
  const reviewOptions = { value: JSON.stringify([
    { number: 1, dependsOn: [] }, { number: 2, dependsOn: [1] }, { number: 3, dependsOn: [2] }
  ]) };
  const handlers = [];
  const field = {
    closest: () => ({ elements: { reviewOptions } }),
    querySelector: selector => selector === "[data-registration-preview]" ? preview : {},
    querySelectorAll: selector => selector === "[data-targets] > div" ? targets
      : [...selected].map(value => ({ value })),
    addEventListener: (_, handler) => handlers.push(handler)
  };
  input.closest = () => field;
  globalThis.document = { querySelectorAll: () => [input] };
  await import("../../main/resources/static/ticket-dependencies.js");
  assert.deepEqual(items.map(item => item.hidden), [false, false]);
  input.value = "founD";
  input.input();
  assert.deepEqual(targets.map(row => row.hidden), [false, true]);
  targets[0].box.checked = true;
  input.value = "def567";
  input.input();
  assert.deepEqual(targets.map(row => row.hidden), [false, false]);
  targets[1].box.checked = true;
  input.value = "";
  input.input();
  assert.deepEqual(targets.map(row => row.hidden), [false, false]);
  targets[0].box.checked = false;
  selected.delete(3);
  selected.add(2);
  handlers.forEach(handler => handler());
  assert.deepEqual(targets.map(row => row.hidden), [true, false]);
  assert.deepEqual(items.map(item => item.hidden), [false, true]);
  selected.clear();
  handlers.forEach(handler => handler());
  assert.ok(preview.hidden);
});
