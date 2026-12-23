import assert from "node:assert/strict";
import test from "node:test";
import { setupWhip } from "../../main/resources/static/board-whip.js";
import { strike } from "../../main/resources/static/whip-strike.js";

globalThis.innerHeight = 800;
globalThis.matchMedia = () => ({ matches: true });
globalThis.document = {
  addEventListener(type, handler) { this[type] = handler; },
  querySelector() { return null; },
  createElement() {
    return {
      classList: { toggle() {} },
      setAttribute() {},
      append(message, close) { this.firstElementChild = message; this.close = close; },
      get message() { return this.firstElementChild.textContent; },
      remove() { this.card.bubble = null; }
    };
  }
};

function card(boardCard, whipRun, whipId, whip) {
  return {
    dataset: { boardCard },
    querySelector() { return { dataset: { whipRun, whipId, whip } }; },
    closest(selector) { return ["[data-board-card]", "#running-tickets"].includes(selector) && this; },
    getBoundingClientRect() { return { bottom: 100 }; },
    append(bubble) { this.bubble = bubble; bubble.card = this; },
    contains(bubble) { return this.bubble === bubble; }
  };
}

test("strikes respect reduced motion and stop when their bubble is dismissed", t => {
  let frame;
  let overlay;
  const bubble = {};
  globalThis.requestAnimationFrame = callback => { frame = callback; };
  document.body = { append(canvas) { overlay = canvas; } };
  t.after(() => {
    delete globalThis.requestAnimationFrame;
    delete document.body;
  });
  strike(bubble);
  assert.equal(frame, undefined);
  t.mock.method(globalThis, "matchMedia", () => ({ matches: false }));
  t.mock.method(document, "createElement", () => ({
    setAttribute() {},
    getContext() { return {}; },
    remove() { overlay = null; }
  }));
  strike(bubble);
  assert.equal(overlay.className, "whip-strike");
  frame(performance.now());
  assert.equal(overlay, null);
});

test("each report advances independently through refreshes, waits and dismissal", t => {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  const toggle = {
    closest: selector => selector === "#whip-toggle",
    setAttribute(name, value) { this[name] = value; }
  };
  const board = {
    addEventListener(type, handler) { this[type] = handler; },
    hasAttribute() { return this.enabled; },
    toggleAttribute(name, enabled) { this.enabled = enabled; },
    querySelector() { return toggle; },
    querySelectorAll() { return this.cards; }
  };
  const refresh = setupWhip(board);
  function click(target) {
    const event = {
      target, preventDefault() { this.prevented = true; }, stopImmediatePropagation() {}
    };
    board.click(event);
    return event.prevented;
  }
  const lines = "EEP! Tests!|My fan is racing!|I AM THE TEST!";
  const a = card("a", "first", "1", lines);
  const b = card("b", "other", "1", "Beep!|My map!|I LOST NORTH!");
  click(toggle);
  assert.equal(click(a), true);
  assert.equal(a.bubble.message, "EEP! Tests!");
  click(b);
  assert.equal(b.bubble.message, "Beep!");
  t.mock.timers.tick(4000);
  const first = a.bubble;
  click(a);
  assert.equal(a.bubble, first);
  assert.equal(a.bubble.message, "My fan is racing!");
  const updated = card("a", "first", "1", lines);
  board.cards = [updated, b];
  refresh();
  assert.equal(updated.bubble.message, "My fan is racing!");
  t.mock.timers.tick(1000);
  assert.equal(b.bubble, null);
  assert.equal(updated.bubble, first);
  click(b);
  assert.equal(b.bubble.message, "My map!");
  updated.bubble.close.onclick();
  assert.equal(updated.bubble, null);
  click(updated);
  assert.equal(updated.bubble.message, "I AM THE TEST!");
  click(updated);
  assert.equal(updated.bubble.message, "I AM THE TEST!");
  const next = card("a", "first", "2", lines);
  board.cards = [next];
  refresh();
  assert.equal(updated.bubble, null);
  assert.equal(b.bubble, null);
  click(next);
  assert.equal(next.bubble.message, "EEP! Tests!");
  const waiting = card("a");
  board.cards = [waiting];
  refresh();
  assert.equal(click(waiting), true);
  assert.equal(waiting.bubble, undefined);
  const restored = card("a", "first", "2", lines);
  board.cards = [restored];
  refresh();
  click(restored);
  assert.equal(restored.bubble.message, "My fan is racing!");
  const retry = card("a", "retry", "2", lines);
  board.cards = [retry];
  refresh();
  assert.equal(restored.bubble, null);
  assert.equal(retry.bubble, undefined);
  click(retry);
  assert.equal(retry.bubble.message, "EEP! Tests!");
  document.keydown({ key: "Escape" });
  assert.equal(toggle["aria-pressed"], "false");
  assert.equal(click(retry), undefined);
});
