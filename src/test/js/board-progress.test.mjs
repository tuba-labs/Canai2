import assert from "node:assert/strict";
import test from "node:test";
import { updateProgressTitles } from "../../main/resources/static/board-progress.js";

const start = new Date(2026, 11, 20, 12).getTime();
const minute = 60_000;

function progress(value, startedAt = start) {
  return { value, dataset: { stepStartMs: String(startedAt) } };
}

test("Running extrapolates each step independently on unchanged and updated polls", () => {
  const first = progress(25);
  const second = progress(50, start + 2 * minute);
  const board = { querySelectorAll: () => [first, second] };
  updateProgressTitles(board, start + 5 * minute);
  assert.equal(first.title, "Estimated 25% · Expected completion 12:20");
  assert.equal(second.title, "Estimated 50% · Expected completion 12:08");
  second.value = 80;
  updateProgressTitles(board, start + 6 * minute);
  assert.equal(first.title, "Estimated 25% · Expected completion 12:24");
  assert.equal(second.title, "Estimated 80% · Expected completion 12:07");
});

test("zero progress or unusable elapsed time leaves only the percentage", () => {
  const bars = [progress(0), progress(30, start + minute), progress(40, start + 2 * minute),
    progress(50, "invalid")];
  updateProgressTitles({ querySelectorAll: () => bars }, start + minute);
  for (const bar of bars) assert.equal(bar.title, `Estimated ${bar.value}%`);
});

test("a finish after local midnight includes the date", () => {
  const bar = progress(50, new Date(2026, 11, 20, 23, 50).getTime());
  updateProgressTitles({ querySelectorAll: () => [bar] }, new Date(2026, 11, 20, 23, 58).getTime());
  assert.match(bar.title, /Expected completion 21 Dec 2026.*00:06/);
});
