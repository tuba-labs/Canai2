import assert from "node:assert/strict";
import test from "node:test";
import { deletionReviews } from "../../main/resources/static/board-deletion.js";
import { setupTicketSelection } from "../../main/resources/static/board-selection.js";

function column(title, size) {
  const heading = { textContent: title };
  const button = { closest: () => board, toggleAttribute() {}, setAttribute() {} };
  const boxes = Array.from({ length: size }, (_, value) => ({
    value, dataset: {}, closest: () => board, matches: () => true
  }));
  const board = {
    dataset: { boardId: "example" },
    addEventListener(type, handler) { this[type] = handler; },
    querySelector(selector) {
      if (selector === ".lanes") return this;
      if (selector === "h2") return heading;
      if (selector === ".selection-menu") return null;
      return this.querySelectorAll(selector)[0];
    },
    querySelectorAll(selector) {
      if (selector === "[data-select-all]") return [button];
      if (selector.endsWith(":not(:checked)")) return boxes.filter(box => !box.checked);
      if (selector.endsWith(":checked")) return boxes.filter(box => box.checked);
      return boxes;
    }
  };
  return { board, heading, boxes, button };
}

test("each selection replaces the previous count and clearing restores the total", () => {
  const { board, heading, boxes, button } = column("To do (12)", 12);
  const restore = setupTicketSelection(board);
  restore(board);
  assert.equal(heading.textContent, "To do (12)");
  for (const [index, target] of boxes.slice(0, 3).entries()) {
    target.checked = true;
    board.change({ target });
    assert.equal(heading.textContent, `To do (${index + 1}/12)`);
  }
  board.click({ target: { closest: () => button } });
  assert.equal(heading.textContent, "To do (12/12)");
  board.click({ target: { closest: () => button } });
  assert.equal(heading.textContent, "To do (12)");
});

test("restored selections retain the refreshed filter counts", () => {
  const { board, boxes } = column("Ready for RC (3)", 3);
  const restore = setupTicketSelection(board);
  restore(board);
  boxes[0].checked = true;
  board.change({ target: boxes[0] });
  const next = column("Ready for RC (2 of 4)", 2);
  restore(next.board);
  assert.equal(next.heading.textContent, "Ready for RC (1/2 of 4)");
});

test("trash warns about selected interviews even beyond the five-title preview", () => {
  const { board, boxes } = column("Investigations (7)", 7);
  setupTicketSelection(board);
  boxes.forEach((box, index) => {
    box.matches = () => box.checked;
    box.checked = index < 6;
    box.closest = () => ({
      querySelector: selector => selector === "strong" ? { textContent: "Chat " + index } : index >= 5
    });
  });
  const reviews = () => deletionReviews("TRASH", boxes.filter(box => box.checked));
  const [first, ongoing] = reviews();
  assert.equal(reviews().length, 2);
  assert.match(first.title, /6 selected investigations/);
  assert.match(first.message, /Created tickets will remain/);
  assert.deepEqual(first.items, ["Chat 0", "Chat 1", "Chat 2", "Chat 3", "Chat 4", "… and 1 more"]);
  assert.match(ongoing.message, /interview is in progress.*resume/);
  assert.deepEqual(ongoing.items, ["Chat 5"]);
  boxes[5].checked = false;
  assert.equal(reviews().length, 1);
});
