export function chatAttempt(chat, status) {
  const turn = chat?.history?.at(-1);
  return turn?.status === status && turn.kind === "CHAT" && !turn.interview
    && !chat.interview && !chat.yolo && !chat.archived;
}

// Live entries are append-only and do not advance the conversation revision.
function lastMessage(turn) {
  return turn.live?.findLast(entry => entry.kind !== "PROGRESS")?.id;
}

export function draftTarget(chat) {
  const revision = chat.revision;
  if (!chatAttempt(chat, "RUNNING")) return { revision };
  const turn = chat.history.at(-1);
  return { revision, turn: turn.id, exchange: turn.exchange, message: lastMessage(turn) };
}

export function finishedDuringDraft(draft, chat) {
  if (!draft.turn || !draft.exchange || !chatAttempt(chat, "COMPLETED")) return false;
  const turn = chat.history.at(-1);
  // Conversation.revision() for plain chat is modified/exchange/status. Require
  // the entire revision to match except for the final status.
  const modified = draft.revision.split("/", 1)[0];
  const base = modified + "/" + draft.exchange + "/";
  return turn.id === draft.turn && turn.exchange === draft.exchange
    && lastMessage(turn) === draft.message
    && draft.revision === base + "RUNNING" && chat.revision === base + "COMPLETED";
}
