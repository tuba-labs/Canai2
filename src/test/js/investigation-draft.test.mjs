import assert from "node:assert/strict";
import test from "node:test";
import { draftTarget, finishedDuringDraft } from "../../main/resources/static/investigation-draft.js";

function snapshot(status, turn = {}, chat = {}) {
  const message = { id: "question", exchange: "attempt", kind: "CHAT", status, live: [], ...turn };
  return { revision: "time/" + message.exchange + "/" + status, history: [message], ...chat };
}

const running = snapshot("RUNNING");
const completed = snapshot("COMPLETED");
const draft = draftTarget(running);

test("only normal completion of the original running turn permits a follow-up", () => {
  assert.ok(finishedDuringDraft(draft, completed));
  for (const status of ["RUNNING", "STOPPED", "FAILED"]) {
    assert.ok(!finishedDuringDraft(draft, snapshot(status)));
  }
  for (const change of [{ id: "another" }, { exchange: "retry" }, { kind: "COMPACT" },
    { kind: "SINGLE" }, { interview: true }]) {
    assert.ok(!finishedDuringDraft(draft, snapshot("COMPLETED", change)));
  }
  assert.ok(!finishedDuringDraft(draftTarget(completed), completed));
  assert.ok(!finishedDuringDraft({ revision: running.revision }, completed));
});

test("restricted workflows and unrelated revision changes never qualify", () => {
  for (const change of [{ archived: true }, { yolo: true }, { interview: {} }]) {
    assert.ok(!finishedDuringDraft(draftTarget({ ...running, ...change }), completed));
    assert.ok(!finishedDuringDraft(draft, { ...completed, ...change }));
  }
  for (const revision of ["later/attempt/COMPLETED", "time/attempt/COMPLETED/review/edit",
    "time/attempt/COMPLETED/compact/other/COMPLETED"]) {
    assert.ok(!finishedDuringDraft(draft, { ...completed, revision }));
  }
});

test("progress can continue during composition but intervening messages require review", () => {
  const prior = { kind: "USER", id: "earlier" };
  const origin = draftTarget(snapshot("RUNNING", { live: [prior] }));
  const progress = { kind: "PROGRESS", id: "update" };
  assert.ok(finishedDuringDraft(origin, snapshot("COMPLETED", { live: [prior, progress] })));
  for (const kind of ["USER", "REPLY"]) {
    const live = [prior, { kind, id: "new" }, progress];
    assert.ok(!finishedDuringDraft(origin, snapshot("COMPLETED", { live })));
  }
});
