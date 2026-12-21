import assert from "node:assert/strict";
import test from "node:test";
import { OperationFailure, readOperation } from "../../main/resources/static/operation-stream.js";

function stream(...events) {
  return new Response(events.map(event => JSON.stringify(event) + "\n").join(""), {
    headers: { "Content-Type": "application/x-ndjson" }
  });
}

test("a complete Git step can be followed by a new step before the board is connected", async () => {
  const events = [
    { type: "progress", progress: 100, message: "Receiving objects" },
    { type: "progress", progress: null, message: "Opening board history" },
    { type: "result", result: { path: "/r/team/" } }
  ];
  const updates = [];
  const board = await readOperation(stream(...events), (p, text) => updates.push([p, text]), 100);
  assert.deepEqual(updates, [[100, "Receiving objects"], [null, "Opening board history"]]);
  assert.equal(board.path, "/r/team/");

  const defaults = [];
  await readOperation(stream(...events), p => defaults.push(p));
  assert.deepEqual(defaults, [null]);
});

test("only a terminal rejection confirms failure when a connection stream ends", async () => {
  const progress = { type: "progress", progress: null, message: "Checking GitHub App access" };
  const denied = { type: "error", message: "Grant access on GitHub." };
  await assert.rejects(readOperation(stream(progress, denied), () => {}),
    error => error instanceof OperationFailure && error.message === denied.message);
  await assert.rejects(readOperation(stream(progress), () => {}),
    error => !(error instanceof OperationFailure) && error.message.includes("interrupted"));
});
