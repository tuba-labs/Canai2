import assert from "node:assert/strict";
import test from "node:test";
import { investigationColumn } from "../../main/resources/static/investigation-visibility.js";

test("reading replies clears only their share of the investigation badge", () => {
  const storage = new Map();
  globalThis.localStorage = { getItem: key => storage.get(key) };
  globalThis.window = { addEventListener() {} };
  const card = { dataset: { chat: "chat", answers: "first,second", suggestions: "2" } };
  const lane = { querySelectorAll: () => [card] };
  const counter = { setAttribute(name, value) { this[name] = value; } };
  const toggle = { setAttribute() {}, querySelector: () => counter,
    classList: { toggle(name, value) { this[name] = value; } } };
  const board = { dataset: { boardId: "board" }, addEventListener() {}, querySelectorAll: () => [],
    querySelector: selector => selector === "#toggle-investigations" ? toggle : lane };
  const column = investigationColumn(board);
  const prefix = "canai.board.board.investigations.";
  storage.set(prefix + "hidden", "true");
  storage.set(prefix + "chat.seen", "first");
  column.render(board);
  assert.equal(lane.hidden, true);
  assert.equal(counter.textContent, "3");
  assert.equal(counter["aria-label"], "1 unseen answer · 2 pending ticket suggestions");
  storage.set(prefix + "chat.seen", "first,second");
  card.dataset.suggestions = "1";
  column.render(board);
  assert.equal(card.textContent, "1 pending ticket suggestion");
  assert.equal(card.hidden, false);
  assert.equal(counter.textContent, "1");
  assert.equal(toggle.classList["has-unread"], true);
  card.dataset.suggestions = "0";
  column.render(board);
  assert.equal(card.hidden, true);
  assert.equal(counter.textContent, "0");
  assert.equal(toggle.classList["has-unread"], false);
});
