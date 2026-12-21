import assert from "node:assert/strict";
import test from "node:test";
import { boardNotifications, conversationNotifications } from "../../main/resources/static/notification-events.js";

const answer = "investigation_answer";
const input = "ticket_goes_need_input";
const manual = "ticket_goes_manual_test";

function board({ tickets = [], chats = [], archived = [], error, missing } = {}) {
  return {
    dataset: { boardId: "a" },
    querySelector: selector => selector === ".lanes" ? !missing : error,
    querySelectorAll: selector => ({
      "[data-ticket-id]": tickets, "[data-chat]": chats, "[data-archived-chat]": archived
    })[selector].map(dataset => ({ dataset }))
  };
}

test("only new actionable blockers and test iterations count, including between polls", () => {
  const events = [];
  const ticketId = "CA-1";
  const blocked = { ticketId, blocker: "round" };
  const snapshot = (...tickets) => board({ tickets });
  const update = boardNotifications(snapshot(blocked, { ticketId: "CA-2", responseVersion: "1" }),
    (...event) => events.push(event));
  update(snapshot({ ...blocked, title: "Edited" }, { ticketId: "CA-2", responseVersion: "1" }));
  update(snapshot({ ticketId }));
  update(snapshot(blocked));
  assert.deepEqual(events, []);
  update(snapshot({ ticketId, blocker: "next-round" }));
  update(snapshot({ ticketId, blocker: "failed-cleanup" }));
  update(snapshot({ ticketId, responseVersion: "1" }));
  update(snapshot({ ticketId, responseVersion: "1" }));
  update(snapshot());
  update(snapshot({ ticketId, responseVersion: "2" }));
  assert.deepEqual(events, [["a", input, ticketId, "next-round"],
    ["a", input, ticketId, "failed-cleanup"], ["a", manual, ticketId, "1"],
    ["a", manual, ticketId, "2"]]);
});

test("first usable snapshots establish separate baselines, including archived conversations", () => {
  const events = [];
  const update = boardNotifications(board({ missing: true }), (...event) => events.push(event));
  update(board({ tickets: [{ ticketId: "CA-1", blocker: "old" }], error: true }));
  update(board({ chats: [{ chat: "one", answers: "first" }],
    archived: [{ archivedChat: "two", answerCount: "2" }] }));
  update(board({ error: true }));
  const chats = [{ chat: "two", answers: "a,b" }, { chat: "one", answers: "first" }];
  update(board({ chats }));
  assert.deepEqual(events, []);
  const next = board({ chats: [...chats, { chat: "new", answers: "second,third" }] });
  update(next);
  update(next);
  boardNotifications(next, (...event) => events.push(event))(next);
  assert.deepEqual(events, [["a", answer, "new", "second"], ["a", answer, "new", "third"]]);
});

test("an answer completed while opening the stream is new relative to the page", () => {
  const events = [];
  const update = conversationNotifications("a", "chat", (...event) => events.push(event), 1);
  const history = ["old", "new"].map(id => ({ id, kind: "CHAT", status: "COMPLETED", answer: "Hi" }));
  update({ history });
  update({ history });
  assert.deepEqual(events, [["a", answer, "chat", "new"]]);
});

test("chat, reconnect and delayed board snapshots produce identical answer IDs, no previews or suggestions", () => {
  const events = [];
  const notify = (...event) => events.push(event);
  const update = conversationNotifications("a", "chat", notify);
  const refresh = boardNotifications(board({ chats: [{ chat: "chat", answers: "first" }] }), notify);
  const first = { kind: "CHAT", status: "COMPLETED", id: "first", answer: "Text" };
  const initial = { history: [first] };
  update(initial);
  for (const turn of [{ status: "FAILED" }, { status: "STOPPED" }, { status: "RUNNING" },
      { kind: "SINGLE" }, { kind: "BREAKDOWN" }, { answer: "" }]) {
    update({ history: [first, { ...first, id: "turn", ...turn }], preview: { html: "preview" } });
  }
  assert.deepEqual(events, []);
  const completed = { history: [first, { ...first, id: "turn" }] };
  update(completed);
  update(initial);
  update(completed);
  conversationNotifications("a", "chat", notify)(completed);
  assert.deepEqual(events, [["a", answer, "chat", "turn"]]);
  refresh(board({ chats: [{ chat: "chat", answers: "first,turn" }] }));
  assert.deepEqual(events, [events[0], events[0]]);
});
