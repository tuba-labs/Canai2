import assert from "node:assert/strict";
import test from "node:test";
import { setupTicketFilter } from "../../main/resources/static/board-filter.js";

// Run the worker's message handler in this test file's isolated process.
globalThis.self = {};
await import("../../main/resources/static/board-filter-worker.js");
globalThis.Worker = class {
  postMessage(data) {
    queueMicrotask(() => {
      self.postMessage = result => this.onmessage?.({ data: result });
      self.onmessage({ data });
    });
  }
  terminate() { this.onmessage = null; }
};

function card(title, filterDescription, categories = []) {
  return {
    dataset: { filterDescription },
    querySelector: () => ({ textContent: title }),
    querySelectorAll: () => categories.map(textContent => ({ textContent }))
  };
}

function view(cards) {
  const input = {
    addEventListener(type, handler) { this[type] = handler; },
    setAttribute(name, value) { this[name] = value; }
  };
  const status = {};
  const bar = { querySelector: name => name === "input" ? input : status };
  const board = {
    querySelector: name => name === ".board-filter" ? bar : true,
    querySelectorAll: name => name === "[data-board-card]" ? cards : []
  };
  const apply = setupTicketFilter(board, () => {});
  return { input, status, apply, filter(value) { input.value = value; return input.input(); } };
}

test("matches each title, description and category separately, excluding manual IDs", async () => {
  const manual = card("CA-123 · Receipts", "");
  manual.dataset.filterTitle = "Receipts";
  const cards = [manual, card("Print", "Use PDF\nPage 2"), card("Pay", "", ["Sales", "Billing"])];
  const { filter, input, status } = view(cards);
  await filter("^receipts$|pdf\\s+page|^billing$");
  assert.equal(status.textContent, "3 of 3 tickets");
  await filter("^CA-|Sales.*Billing");
  assert.ok(cards.every(item => item.hidden));
  await filter("[");
  assert.equal(input["aria-invalid"], "true");
  assert.ok(cards.every(item => !item.hidden));
  await filter("print");
  assert.equal(input["aria-invalid"], "false");
  assert.deepEqual(cards.map(item => item.hidden), [true, false, true]);
  await filter("");
  assert.ok(cards.every(item => !item.hidden));
});

test("clearing the filter supersedes a pending poll and stale matches", async () => {
  const cards = [card("Print", "")];
  const { filter, apply, status } = view(cards);
  await filter("missing");
  const poll = apply({ querySelector: () => true, querySelectorAll: () => [] });
  await filter("");
  assert.equal(await poll, false);
  assert.equal(status.textContent, "");
  assert.equal(cards[0].hidden, false);
});
