import assert from "node:assert/strict";
import test from "node:test";
import { updateProgressTitles } from "../../main/resources/static/board-progress.js";

const start = new Date(2026, 11, 20, 12).getTime();
const minute = 60_000;

function progress(value, startedAt = start, activityStart) {
  const total = { textContent: "" };
  const activity = activityStart == null ? null : { dataset: { activityStartMs: String(activityStart) } };
  return {
    value,
    total,
    activity,
    parentElement: {
      querySelector: selector => selector === "[data-step-elapsed]" ? total : activity
    },
    hasAttribute: name => name === "value" && value !== null,
    dataset: { stepStartMs: String(startedAt) }
  };
}

test("the step total keeps advancing when the activity changes", () => {
  const bar = progress(25, start, start + 3 * minute);
  const other = progress(1, start + minute);
  const board = { querySelectorAll: () => [bar, other] };
  updateProgressTitles(board, start + 5 * minute);
  assert.equal(bar.total.textContent, "Total 5m 0s");
  assert.equal(bar.activity.textContent, "2m 0s");
  assert.match(bar.title, /Running for 5m 0s\nCurrent activity 2m 0s\nEstimated total running time 20m/);
  assert.equal(other.total.textContent, "Total 4m 0s");
  assert.doesNotMatch(other.title, /Current activity|Expected completion/);

  updateProgressTitles(board, start + 5 * minute + 5000);
  assert.equal(bar.total.textContent, "Total 5m 5s");
  assert.equal(bar.activity.textContent, "2m 5s");
  bar.activity.dataset.activityStartMs = String(start + 6 * minute);
  updateProgressTitles(board, start + 6 * minute);
  assert.equal(bar.total.textContent, "Total 6m 0s");
  assert.equal(bar.activity.textContent, "0s");
  assert.match(bar.title, /Current activity 0s/);
});

test("Running extrapolates each step independently on unchanged and updated polls", () => {
  const first = progress(25);
  const second = progress(50, start + 2 * minute);
  const board = { querySelectorAll: () => [first, second] };
  updateProgressTitles(board, start + 5 * minute);
  assert.equal(first.title, `Estimated 25%
Started 12:00
Running for 5m 0s
Estimated total running time 20m 0s
Expected completion 12:20`);
  assert.equal(second.title, `Estimated 50%
Started 12:02
Running for 3m 0s
Estimated total running time 6m 0s
Expected completion 12:08`);
  second.value = 80;
  updateProgressTitles(board, start + 6 * minute);
  assert.equal(first.title, `Estimated 25%
Started 12:00
Running for 6m 0s
Estimated total running time 24m 0s
Expected completion 12:24`);
  assert.equal(second.title, `Estimated 80%
Started 12:02
Running for 4m 0s
Estimated total running time 5m 0s
Expected completion 12:07`);
});

test("the current factual status stays with the step times across polls", () => {
  const bar = progress(50);
  bar.dataset.status = "Fixing the queue";
  const board = { querySelectorAll: () => [bar] };
  updateProgressTitles(board, start + minute);
  assert.equal(bar.title, `Estimated 50%
Fixing the queue
Started 12:00
Running for 1m 0s
Estimated total running time 2m 0s
Expected completion 12:02`);
  bar.dataset.status = "Checking the fix";
  updateProgressTitles(board, start + 2 * minute);
  assert.match(bar.title, /Checking the fix/);
  assert.doesNotMatch(bar.title, /Fixing the queue/);
});

test("Running shows time estimates only once progress exceeds 1%", () => {
  const bar = progress(1);
  const board = { querySelectorAll: () => [bar] };
  updateProgressTitles(board, start + minute);
  assert.equal(bar.title, "Estimated 1%\nStarted 12:00\nRunning for 1m 0s");

  bar.value = 2;
  updateProgressTitles(board, start + 2 * minute);
  assert.equal(bar.title, `Estimated 2%
Started 12:00
Running for 2m 0s
Estimated total running time 1h 40m 0s
Expected completion 13:40`);
});

test("known timing stays visible before the step can be extrapolated", () => {
  const bars = [progress(null), progress(0), progress(30, start + 5000)];
  updateProgressTitles({ querySelectorAll: () => bars }, start + 5000);
  assert.equal(bars[0].title, "Started 12:00\nRunning for 5s");
  assert.equal(bars[1].title, "Estimated 0%\nStarted 12:00\nRunning for 5s");
  assert.equal(bars[2].title, "Estimated 30%\nStarted 12:00\nRunning for 0s");
});

test("unusable start times leave only the percentage", () => {
  const bars = [progress(30, 0), progress(40, start + 2 * minute), progress(50, "invalid")];
  updateProgressTitles({ querySelectorAll: () => bars }, start + minute);
  for (const bar of bars) {
    assert.equal(bar.title, `Estimated ${bar.value}%`);
    assert.equal(bar.total.textContent, "");
  }
});

test("a step started yesterday includes its date and full elapsed hours", () => {
  const bar = progress(50, new Date(2026, 11, 20, 23, 10).getTime());
  updateProgressTitles({ querySelectorAll: () => [bar] }, new Date(2026, 11, 21, 0, 12, 5).getTime());
  assert.match(bar.title, /Started 20 Dec 2026.*23:10/);
  assert.match(bar.title, /Running for 1h 2m 5s\nEstimated total running time 2h 4m 10s/);
  assert.match(bar.title, /Expected completion 01:14/);
});

test("a finish after local midnight includes the date", () => {
  const bar = progress(50, new Date(2026, 11, 20, 23, 50).getTime());
  updateProgressTitles({ querySelectorAll: () => [bar] }, new Date(2026, 11, 20, 23, 58).getTime());
  assert.match(bar.title, /Expected completion 21 Dec 2026.*00:06/);
});
