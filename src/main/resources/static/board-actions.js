import { checkedSelection } from "./board-selection.js";
import { forgetReplies } from "./investigation-visibility.js";
import { readOperation } from "./operation-stream.js";
import { askApproval } from "./test-approval.js";

const labels = {
  READY: ["Marking tickets ready", "marked ready"],
  UNREADY: ["Marking tickets unready", "marked unready"],
  DELETE: ["Deleting tickets", "deleted"],
  ARCHIVE: ["Archiving investigations", "archived"],
  TRASH: ["Trashing investigations", "trashed"],
  APPROVE: ["Approving goals", "with all goals passed"]
};

// The dialog and request snapshot survive replacement of the board lanes.
export function setupBoardActions(board, mutate) {
  const dialog = board.querySelector("#test-approval");
  const title = dialog.querySelector("h2");
  const status = dialog.querySelector("[role=status]");
  const issues = dialog.querySelector("ul");
  const buttons = dialog.querySelectorAll("button");
  let pending;
  let busy = false;
  let reload = false;

  function actions(...values) {
    for (const button of buttons) button.hidden = !values.includes(button.value);
  }

  function bar(label) {
    const progress = dialog.ownerDocument.createElement("progress");
    progress.setAttribute("aria-label", label);
    status.after(progress);
    return progress;
  }

  function showStatistics(count) {
    title.textContent = "Loading statistics";
    status.textContent = count === 1 ? "1 selected ticket" : count + " selected tickets";
    actions("done");
    const loading = bar("Loading statistics");
    dialog.showModal();
    const view = dialog.ownerDocument.defaultView;
    const leave = () => dialog.close();
    view.addEventListener("pagehide", leave, { once: true });
    dialog.addEventListener("close", () => {
      loading.remove();
      view.removeEventListener("pagehide", leave);
    }, { once: true });
  }

  board.addEventListener("submit", event => {
    const form = event.target;
    if (event.defaultPrevented ||
        !["approve-tests", "todo-actions", "investigation-actions"].includes(form.id)) return;
    const checked = checkedSelection(form);
    if (dialog.open || !checked.length) {
      event.preventDefault();
      return;
    }
    const button = event.submitter;
    if (button?.value === "statistics") {
      // Keep native navigation for the HTML report, bypassing the redirect-only save handler.
      event.stopPropagation();
      showStatistics(checked.length);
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
    if (busy) event.preventDefault();
  });
  dialog.addEventListener("close", () => {
    pending = null;
    if (reload) location.reload();
  });
  dialog.addEventListener("click", event => {
    const button = event.target.closest("button");
    if (!button || button.hidden) return;
    if (button.value === "cancel" || button.value === "done") {
      dialog.close();
      return;
    }
    pending.body.set("approveAllGoals", String(button.value === "all"));
    return run();
  });

  async function run() {
    const { action, url, body, count } = pending;
    pending = null;
    busy = true;
    // Browsers can send a non-cancelable close request after repeated Escape presses.
    dialog.closedBy = "none";
    reload = true;
    actions();
    const [heading, outcome] = labels[action];
    title.textContent = heading;
    status.textContent = `0 of ${count} processed`;
    const investigations = action === "ARCHIVE" || action === "TRASH";
    const progress = bar(investigations ? "Investigations processed" : "Tickets processed");
    progress.max = 100;
    progress.value = 0;
    try {
      const response = await mutate(url, {
        method: "POST", body, localProgress: true, headers: { Accept: "application/x-ndjson" }
      });
      const result = await readOperation(response, (percent, message) => {
        progress.value = percent;
        status.textContent = message;
      });
      for (const id of result.trashed ?? []) forgetReplies(board.dataset.boardId, id);
      const succeeded = result.succeeded ?? result.total - result.issues.length;
      title.textContent = result.issues.length ? "Completed with issues" : "Complete";
      progress.value = 100;
      status.textContent = `${result.total} of ${result.total} processed. ${succeeded} ${outcome}.`;
      for (const message of result.issues) {
        const item = dialog.ownerDocument.createElement("li");
        item.textContent = message;
        issues.append(item);
      }
      issues.hidden = !result.issues.length;
    } catch {
      progress.hidden = true;
      title.textContent = "Action interrupted";
      status.textContent = "Some changes may have been saved. Check the board before retrying.";
    } finally {
      busy = false;
      dialog.closedBy = "closerequest";
      actions("done");
      dialog.querySelector('[value="done"]').focus();
    }
  }
}
