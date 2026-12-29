// Completed chat answers are append-only and ordered by turn in both views.
function newAnswers(board, chat, turns, previous, notify) {
  if (previous === undefined) return turns.length;
  for (const turn of turns.slice(previous)) {
    notify(board, "investigation_answer", chat, turn);
  }
  return Math.max(previous, turns.length);
}

export function conversationNotifications(board, chat, notify, answerCount) {
  // An answer can finish between rendering the page and opening the event stream.
  let count = Number.isInteger(answerCount) ? answerCount : undefined;
  return snapshot => {
    const completed = snapshot.history
      .filter(turn => turn.kind === "CHAT" && turn.status === "COMPLETED" && turn.answer)
      .map(turn => turn.id);
    count = newAnswers(board, chat, completed, count, notify);
  };
}

// A managed Deploy now can replace Canai before the launcher returns. Wait for
// the new owner to confirm its running revision, even across a reconnect.
export function deploymentNotifications(board, notify) {
  let replacing;
  let initial = true;
  const observed = new Set();
  function update(root) {
    if (!root.querySelector(".lanes")) return;
    const status = root.querySelector("#deployment-status")?.dataset;
    const { manualCompletion, replacingOwner, confirmedOwner } = status ?? {};
    const handover = replacing && confirmedOwner && replacing !== confirmedOwner;
    const completion = handover ? confirmedOwner : manualCompletion;
    if (replacingOwner || confirmedOwner) replacing = replacingOwner;
    if (completion && !observed.has(completion)) {
      observed.add(completion);
      if (!initial) notify(board.dataset.boardId, "deploy_now", "deployment", completion);
    }
    initial = false;
  }
  update(board);
  return {
    update,
    requested(result) {
      if (result.running && result.managedOwner) replacing = result.managedOwner;
    }
  };
}

export function boardNotifications(board, notify) {
  const id = board.dataset.boardId;
  const counts = new Map();
  const observed = new Set();
  let initialTickets = true;
  let initialChats = true;

  function ticket(type, ticketId, reference) {
    if (!reference) return;
    const key = JSON.stringify([type, ticketId, reference]);
    if (observed.has(key)) return;
    observed.add(key);
    if (!initialTickets) notify(id, type, ticketId, reference);
  }

  function update(root) {
    if (!root.querySelector(".lanes")) return;
    for (const { dataset } of root.querySelectorAll("[data-ticket-id]")) {
      ticket("ticket_goes_need_input", dataset.ticketId, dataset.blocker);
      ticket("ticket_goes_manual_test", dataset.ticketId, dataset.responseVersion);
    }
    initialTickets = false;
    if (root.querySelector("#investigation-load-error")) return;
    if (initialChats) {
      // Reopening an archived chat must not announce its original transcript.
      for (const { dataset } of root.querySelectorAll("[data-archived-chat]")) {
        counts.set(dataset.archivedChat, Number(dataset.answerCount));
      }
    }
    for (const { dataset } of root.querySelectorAll("[data-chat]")) {
      const turns = (dataset.answers || "").split(",").filter(Boolean);
      const previous = initialChats ? undefined : counts.get(dataset.chat) ?? 0;
      counts.set(dataset.chat, newAnswers(id, dataset.chat, turns, previous, notify));
    }
    initialChats = false;
  }

  update(board);
  return update;
}
