import { lockDialog } from "./modal-progress.js";
import { checkedSelection, visibleFailures } from "./board-selection.js";
import { forgetReplies } from "./investigation-visibility.js";
import { readOperation } from "./operation-stream.js";
import { askApproval } from "./test-approval.js";

const labels = {
  READY: ["Marking tickets ready", "marked ready"],
  UNREADY: ["Marking tickets unready", "marked unready"],
  DELETE: ["Deleting tickets", "deleted"],
  ARCHIVE: ["Archiving investigations", "archived"],
  TRASH: ["Trashing investigations", "trashed"],
  APPROVE: ["Approving goals", "with all goals passed"],
  RETRY: ["Queuing retries", "queued"]
};

// The dialog and request snapshot survive replacement of the board lanes.
export function setupBoardActions(board, mutate) {
  const dialog = board.querySelector("#test-approval");
  const title = dialog.querySelector("h2");
  const status = dialog.querySelector("[role=status]");
  const issues = dialog.querySelector("ul");
  const buttons = dialog.querySelectorAll("button");
  let pending;
  let opener;
  let fallback;
  let loadingStatistics = false;
  let reload = false;

  function actions(...values) {
    for (const button of buttons) button.hidden = !values.includes(button.value);
  }

  function list(messages) {
    issues.textContent = "";
    for (const message of messages) {
      const item = dialog.ownerDocument.createElement("li");
      item.textContent = message;
      issues.append(item);
    }
    issues.hidden = !messages.length;
  }

  board.addEventListener("click", event => {
    const button = event.target.closest("#retry-failed");
    if (!button || button.disabled || dialog.open) return;
    const cards = visibleFailures(board);
    if (!cards.length) return;
    const body = new URLSearchParams({ ticketToken: "" });
    for (const card of cards) body.append("selected", card.dataset.retry);
    pending = { action: "RETRY", url: button.dataset.url, body, count: cards.length };
    opener = button;
    fallback = "#retry-failed";
    title.textContent = cards.length === 1 ? "Retry 1 failed ticket?"
      : `Retry ${cards.length} failed tickets?`;
    status.textContent = "Retries may consume agent tokens. Changed tickets will be skipped.";
    list(Array.from(cards, card =>
      `${card.dataset.boardCard} · ${card.querySelector("h3 a").textContent}`));
    actions("cancel", "retry");
    dialog.showModal();
  });

  function bar(label) {
    const progress = dialog.ownerDocument.createElement("progress");
    progress.setAttribute("aria-label", label);
    status.after(progress);
    return progress;
  }

  function showStatistics(count, noun) {
    title.textContent = "Loading statistics";
    status.textContent = `${count} selected ${noun}${count === 1 ? "" : "s"}`;
    actions("cancel");
    loadingStatistics = true;
    dialog.closedBy = "none";
    const loading = bar("Loading statistics");
    dialog.showModal();
    const view = dialog.ownerDocument.defaultView;
    const leave = () => dialog.close();
    view.addEventListener("pagehide", leave, { once: true });
    dialog.addEventListener("close", () => {
      loadingStatistics = false;
      dialog.closedBy = "closerequest";
      loading.remove();
      view.removeEventListener("pagehide", leave);
    }, { once: true });
  }

  board.addEventListener("submit", event => {
    const form = event.target;
    if (event.defaultPrevented ||
        !["approve-tests", "todo-actions", "investigation-actions"].includes(form.id)) return;
    const checked = checkedSelection(form).filter(box =>
      event.submitter?.value === "statistics" || !box.dataset.aiOnly);
    if (dialog.open || !checked.length) {
      event.preventDefault();
      return;
    }
    const button = event.submitter;
    opener = button;
    fallback = `.selection-menu:has(#${form.id}) summary`;
    if (button?.value === "statistics") {
      // Keep native navigation for the HTML report, bypassing the redirect-only save handler.
      event.stopPropagation();
      showStatistics(checked.length, form.id === "investigation-actions" ? "investigation" : "ticket");
      return;
    }
    event.preventDefault();
    const approval = form.id === "approve-tests";
    const action = approval ? "APPROVE" : button?.value || "ARCHIVE";
    // To do buttons named "action" shadow form.action.
    const url = button?.hasAttribute("formaction") ? button.formAction : form.getAttribute("action");
    const body = new URLSearchParams({ ticketToken: form.elements.ticketToken.value });
    if (form.id === "todo-actions") body.set("action", action);
    for (const box of checked) {
      body.append("selected", approval ? box.value + ":" + box.dataset.revision : box.value);
    }
    pending = { action, url, body, count: checked.length };
    if (approval) askApproval(checked, title, status, actions);
    else run();
    dialog.showModal();
  });

  dialog.addEventListener("cancel", event => {
    if (loadingStatistics) event.preventDefault();
  });
  dialog.addEventListener("close", () => {
    pending = null;
    list([]);
    if (reload) location.reload();
    else if (opener && (!opener.isConnected || !opener.getClientRects().length)) {
      board.querySelector(fallback)?.focus({ preventScroll: true });
    }
    opener = null;
  });
  dialog.addEventListener("click", event => {
    const button = event.target.closest("button");
    if (!button || button.hidden) return;
    if (button.value === "cancel" || button.value === "done") {
      if (loadingStatistics) dialog.ownerDocument.defaultView.stop();
      dialog.close();
      return;
    }
    if (pending.action === "APPROVE") {
      pending.body.set("approveAllGoals", String(button.value === "all"));
    }
    return run();
  });

  async function run() {
    const { action, url, body, count } = pending;
    pending = null;
    const unlock = lockDialog(dialog);
    reload = true;
    actions();
    list([]);
    const [heading, outcome] = labels[action];
    title.textContent = heading;
    status.textContent = `0 of ${count} processed`;
    const investigations = action === "ARCHIVE" || action === "TRASH";
    const progress = bar(investigations ? "Investigations processed" : "Tickets processed");
    progress.max = 100;
    progress.value = 0;
    try {
      const skipped = action === "RETRY" ? excludeHidden(board, body) : [];
      const result = skipped.length === count ? { queued: [], issues: [], skipped: 0, failed: 0 }
        : await submit(url, body, progress);
      for (const id of result.trashed ?? []) forgetReplies(board.dataset.boardId, id);
      const succeeded = result.queued?.length ?? result.succeeded ?? result.total - result.issues.length;
      title.textContent = result.issues.length || skipped.length ? "Completed with issues" : "Complete";
      progress.value = 100;
      const total = action === "RETRY" ? count : result.total;
      status.textContent = `${total} of ${total} processed. ${succeeded} ${outcome}.`;
      if (action === "RETRY") {
        status.textContent += ` ${result.skipped + skipped.length} skipped. ${result.failed} failed.`;
        list([...result.issues, ...skipped, ...result.queued.map(id => id + " queued.")]);
      } else {
        list(result.issues);
      }
    } catch {
      progress.hidden = true;
      title.textContent = "Action interrupted";
      status.textContent = "Some changes may have been saved. Check the board before retrying.";
    } finally {
      unlock();
      actions("done");
      dialog.querySelector('[value="done"]').focus();
    }
  }

  async function submit(url, body, progress) {
    const response = await mutate(url, {
      method: "POST", body, localProgress: true, headers: { Accept: "application/x-ndjson" }
    });
    return readOperation(response, (percent, message) => {
      progress.value = percent;
      status.textContent = message;
    });
  }
}

// Polling can hide or replace a card while the confirmation is open.
function excludeHidden(board, body) {
  const visible = new Set(Array.from(visibleFailures(board), card => card.dataset.retry));
  const skipped = [];
  for (const value of body.getAll("selected")) {
    if (!visible.has(value)) {
      body.delete("selected", value);
      skipped.push(value.split(":")[0] + " skipped. The ticket changed or is no longer visible.");
    }
  }
  return skipped;
}
