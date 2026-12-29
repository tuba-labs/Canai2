import assert from "node:assert/strict";
import test from "node:test";

function row(key, depth, ...classes) {
  const item = {dataset: {key, depth, views: "all implementation without"},
    nextElementSibling: {}};
  item.buttons = classes.map(className => ({
    className,
    classList: {contains: name => name === className},
    expanded: "false",
    getAttribute() { return this.expanded; },
    setAttribute(name, value) { this.expanded = value; },
    closest(selector) { return selector === "tr" ? item : this; }
  }));
  item.querySelectorAll = () => item.buttons;
  return item;
}

function snapshot() {
  const iteration = row("iteration-1", 0, "stat-toggle");
  const run = row("run-1", 1, "stat-toggle", "stat-info");
  const coding = row("", 2);
  const manual = row("", 1);
  manual.dataset.views = "all";
  const waiting = row("", 0);
  waiting.dataset.views = "all without";
  const filters = ["all", "implementation", "without"].map(value => ({
    value, id: "stat-" + value,
    set checked(checked) { if (checked) selected = this; }
  }));
  let selected = filters[0];
  return {
    iteration, run, coding, manual, waiting,
    dataset: {live: "true"},
    querySelectorAll: selector => selector === "[data-views]" ? [waiting, iteration, run, coding, manual] : [],
    querySelector: selector => selector === "[name=stat-filter]:checked" ? selected
        : filters.find(filter => "#" + filter.id === selector) ?? {},
    addEventListener(name, listener) { this[name] = listener; }
  };
}

test("filters and nested details use the page snapshot without ticking or polling", async t => {
  const section = snapshot();
  globalThis.document = {getElementById: id => id === "ticket-statistics" ? section : null};
  t.after(() => { delete globalThis.document; });
  const interval = t.mock.method(globalThis, "setInterval", () => {});
  const timeout = t.mock.method(globalThis, "setTimeout", () => {});
  const fetch = t.mock.method(globalThis, "fetch", async () => {});
  await import("../../main/resources/static/ticket-statistics.js");
  const {iteration, run, coding, manual, waiting} = section;
  assert.equal(run.hidden, true);
  section.click({target: iteration.buttons[0]});
  section.click({target: run.buttons[0]});
  section.click({target: run.buttons[1]});
  assert.equal(manual.hidden, false);
  assert.equal(waiting.hidden, false);
  section.querySelector("#stat-without").checked = true;
  section.change();
  assert.equal(waiting.hidden, false);
  assert.equal(manual.hidden, true);
  assert.equal(coding.hidden, false);
  section.querySelector("#stat-implementation").checked = true;
  section.change();
  assert.equal(waiting.hidden, true);
  assert.equal(manual.hidden, true);
  assert.equal(coding.hidden, false);
  assert.equal(run.nextElementSibling.hidden, false);
  section.querySelector("#stat-all").checked = true;
  section.change();
  assert.equal(waiting.hidden, false);
  assert.equal(manual.hidden, false);
  section.click({target: iteration.buttons[0]});
  assert.equal(coding.hidden, true);
  assert.equal(run.nextElementSibling.hidden, true);
  assert.equal(interval.mock.callCount(), 0);
  assert.equal(timeout.mock.callCount(), 0);
  assert.equal(fetch.mock.callCount(), 0);
});
