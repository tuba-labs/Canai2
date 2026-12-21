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
      append(message, close) { this.message = message.textContent; this.close = close; },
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

test("repeat strikes replay the latest reaction across card replacement, waits and retries", t => {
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
  const a = card("a", "first", "1", "New boots!");
  const b = card("b", "other", "1", "More ink!");
  click(toggle);
  assert.equal(click(a), true);
  assert.equal(a.bubble.message, "New boots!");
  click(b);
  assert.equal(b.bubble.message, "More ink!");
  t.mock.timers.tick(4000);
  const first = a.bubble;
  click(a);
  assert.equal(a.bubble, first);
  assert.equal(a.bubble.message, "New boots!");
  const updated = card("a", "first", "2", "A quill!");
  board.cards = [updated, b];
  refresh();
  assert.equal(updated.bubble.message, "New boots!");
  t.mock.timers.tick(1000);
  assert.equal(b.bubble, null);
  assert.equal(updated.bubble, first);
  click(updated);
  assert.equal(updated.bubble.message, "A quill!");
  t.mock.timers.tick(5000);
  assert.equal(updated.bubble, null);
  click(updated);
  assert.equal(updated.bubble.message, "A quill!");
  updated.bubble.close.onclick();
  assert.equal(updated.bubble, null);
  const waiting = card("a");
  board.cards = [waiting];
  refresh();
  assert.equal(click(waiting), true);
  assert.equal(waiting.bubble, undefined);
  const restored = card("a", "first", "2", "A quill!");
  board.cards = [restored];
  refresh();
  click(restored);
  assert.equal(restored.bubble.message, "A quill!");
  const retry = card("a", "retry", "2", "A new quill!");
  board.cards = [retry];
  refresh();
  assert.equal(restored.bubble, null);
  assert.equal(retry.bubble, undefined);
  click(retry);
  assert.equal(retry.bubble.message, "A new quill!");
  document.keydown({ key: "Escape" });
  assert.equal(toggle["aria-pressed"], "false");
  assert.equal(click(retry), undefined);
});
