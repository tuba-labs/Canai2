import assert from "node:assert/strict";
import test from "node:test";
import { setupTicketFilter } from "../../main/resources/static/board-filter.js";
import { filterContext } from "../../main/resources/static/investigation-filter.js";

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
    dataset: { boardCard: "CA-261219-ABC234", filterDescription },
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
  const board = Object.assign(new EventTarget(), {
    querySelector: name => name === ".board-filter" ? bar : name === ".lanes",
    querySelectorAll: name => name === ".ticket-list > *" ? cards : []
  });
  const apply = setupTicketFilter(board, () => {});
  return { input, status, apply, filter(value) { input.value = value; return input.input(); } };
}

test("matches titles, descriptions, categories and manual IDs as separate fields", async () => {
  const manual = card("CA-261219-R37YCT · Receipts", "");
  manual.dataset.boardCard = "CA-261219-R37YCT";
  manual.dataset.filterTitle = "Receipts";
  const cards = [manual, card("Print", "Use PDF\nPage 2"), card("Pay", "", ["Sales", "Billing"])];
  const { filter, input, status } = view(cards);
  await filter("^receipts$|pdf\\s+page|^billing$");
  assert.equal(status.textContent, "3 of 3 items");
  await filter("^CA-261219-R37YCT$");
  assert.deepEqual(cards.map(item => item.hidden), [false, true, true]);
  await filter("^CA-.*Receipts|Sales.*Billing");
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

test("filters investigations by title alongside tickets and clears invalid expressions", async () => {
  const investigation = { dataset: {}, querySelector: selector => {
    assert.equal(selector, "strong");
    return { textContent: "Refund methods" };
  } };
  const cards = [investigation, card("Export", "PDF")];
  const { filter, status } = view(cards);
  await filter("^refund");
  assert.deepEqual(cards.map(item => item.hidden), [false, true]);
  assert.equal(status.textContent, "1 of 2 items");
  await filter("pdf");
  assert.deepEqual(cards.map(item => item.hidden), [true, false]);
  await filter("[");
  assert.ok(cards.every(item => !item.hidden));
  assert.equal(status.textContent, "Invalid regular expression. Search ignored.");
});

test("only ID matches include dependents, independent of display order", async () => {
  const parent = card("Review", "");
  parent.dataset.boardCard = "CA-261219-R37YCT";
  parent.dataset.filterTitle = "Review";
  const child = card("Print", "");
  child.dataset.filterDependencies = "CA-261219-XYZ234 " + parent.dataset.boardCard;
  const last = card("Deliver", "");
  last.dataset.boardCard = "CA-261219-DEF567";
  last.dataset.filterDependencies = child.dataset.boardCard;
  const other = card("Save", "");
  other.dataset.boardCard = "CA-261219-GHJ567";
  const cards = [last, child, other, parent];
  const { filter } = view(cards);
  await filter("^ca-261219-r37yct$");
  assert.deepEqual(cards.map(item => item.hidden), [false, false, true, false]);
  await filter("^CA-261219-XYZ234$");
  assert.deepEqual(cards.map(item => item.hidden), [false, false, true, true]);
  await filter("review");
  assert.deepEqual(cards.map(item => item.hidden), [true, true, true, false]);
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

async function context(rows, query, filters = {}) {
  const result = await filterContext(rows, { query, ...filters }, new AbortController().signal);
  assert.ifError(result.error);
  return result.rows.map(row => row.id);
}

test("context uses cached fields only, even with an empty or incomplete index", async t => {
  const requests = t.mock.method(globalThis, "fetch", () => assert.fail("Unexpected lookup"));
  const rows = [
    { id: "chat", kind: "investigation", title: "Search", body: ["Use C++ for this"] },
    { id: "Layout", kind: "category", title: "Layout", body: ["Allow wide margins"] }
  ];
  assert.deepEqual(await context([], "missing"), []);
  assert.deepEqual(await context(rows, "C++", { field: "messages" }), ["chat"]);
  assert.deepEqual(await context(rows, "wide", { field: "instructions" }), ["Layout"]);
  assert.deepEqual(await context(rows, "wide", { field: "title" }), []);
  assert.deepEqual(await context(rows, "wide.*margins"), []);
  assert.deepEqual(await context(rows, "wide.*margins", { regex: true }), ["Layout"]);
  assert.equal(requests.mock.callCount(), 0);
});

test("context identifies the field that needs correcting", async () => {
  const { signal } = new AbortController();
  assert.equal((await filterContext([], { query: "[", regex: true }, signal)).field, "query");
  const incomplete = { kind: "ticket", id: "id", categories: [], body: [] };
  const unavailable = await filterContext([incomplete], { query: "id" }, signal);
  assert.deepEqual(unavailable, { error: "Search unavailable." });
  const reversed = { query: "", from: "2026-12-20", through: "2026-12-19" };
  assert.equal((await filterContext([], reversed, signal)).field, "through");
});

test("context intersects archive, status and inclusive dates after expanding ID matches", async () => {
  const ticket = { kind: "ticket", title: "Work", body: [], categories: [], status: "DONE",
    created: "2026-12-20", archived: true };
  const parent = "CA-261219-R37YCT";
  const child = "CA-261219-ABC234";
  const last = "CA-261219-DEF567";
  const rows = [
    { ...ticket, id: last, dependencies: [child] },
    { ...ticket, id: child, dependencies: [parent], status: "TEST", archived: false },
    { ...ticket, id: parent, dependencies: [], title: "Review", created: "2026-12-19" }
  ];
  assert.deepEqual(await context(rows, "r37yct"), [last, child, parent]);
  assert.deepEqual(await context(rows.slice(0, 2), "r37yct"), [last, child]);
  assert.deepEqual(await context(rows, "Review"), [parent]);
  const filters = { status: "DONE", archive: "true", from: "2026-12-20", through: "2026-12-20" };
  assert.deepEqual(await context(rows, parent, filters), [last]);
  assert.deepEqual(await context(rows, parent, { ...filters, archive: "false" }), []);
  assert.deepEqual(await context(rows, parent, { ...filters, status: "TEST" }), []);
});
