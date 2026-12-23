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
    closest: () => null,
    contains: () => false,
    addEventListener(name, listener) { this[name] = listener; },
    replaceWith(next) { this.replaced = next; }
  };
}

test("refresh preserves both expansion choices and nested execution details", async t => {
  const old = snapshot();
  const next = snapshot();
  globalThis.document = {getElementById: () => old};
  globalThis.location = {pathname: "/ticket"};
  globalThis.window = {getSelection: () => ({isCollapsed: true})};
  globalThis.DOMParser = class {
    parseFromString() { return {getElementById: () => next}; }
  };
  t.mock.method(globalThis, "fetch", async () => ({ok: true, text: async () => ""}));
  t.mock.method(globalThis, "setInterval", () => {});
  let refresh;
  t.mock.method(globalThis, "setTimeout", callback => { refresh = callback; });
  await import("../../main/resources/static/ticket-statistics.js");
  assert.equal(old.run.hidden, true);
  old.click({target: old.iteration.buttons[0]});
  old.click({target: old.run.buttons[0]});
  old.click({target: old.run.buttons[1]});
  assert.equal(old.manual.hidden, false);
  assert.equal(old.waiting.hidden, false);
  old.querySelector("#stat-without").checked = true;
  old.change();
  assert.equal(old.waiting.hidden, false);
  assert.equal(old.manual.hidden, true);
  assert.equal(old.coding.hidden, false);
  old.querySelector("#stat-implementation").checked = true;
  old.change();
  assert.equal(old.waiting.hidden, true);
  assert.equal(old.manual.hidden, true);
  await refresh();
  assert.equal(old.replaced, next);
  assert.equal(next.querySelector("[name=stat-filter]:checked").value, "implementation");
  assert.equal(next.waiting.hidden, true);
  assert.equal(next.manual.hidden, true);
  assert.equal(next.coding.hidden, false);
  assert.equal(next.run.nextElementSibling.hidden, false);
  next.querySelector("#stat-all").checked = true;
  next.change();
  assert.equal(next.waiting.hidden, false);
  assert.equal(next.manual.hidden, false);
  next.click({target: next.iteration.buttons[0]});
  assert.equal(next.coding.hidden, true);
  assert.equal(next.run.nextElementSibling.hidden, true);
});
