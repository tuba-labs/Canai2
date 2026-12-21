import { readOperation } from "./operation-stream.js";

// The dialog survives lane refreshes. Capture the checked iterations before asking for consent.
export function setupTestApproval(board, mutate) {
  const dialog = board.querySelector("#test-approval");
  const title = dialog.querySelector("h2");
  const status = dialog.querySelector("[role=status]");
  const issues = dialog.querySelector("ul");
  const buttons = dialog.querySelectorAll("button");
  let pending;
  let busy = false;

  function actions(...values) {
    for (const button of buttons) button.hidden = !values.includes(button.value);
  }

  function ask(checked) {
    const unapproved = checked.reduce((n, box) => n + Number(box.dataset.unapproved), 0);
    const replacements = checked.reduce((n, box) => n + Number(box.dataset.replacements), 0);
    const failed = checked.reduce((n, box) => n + Number(box.dataset.aiFailed || 0), 0);
    const unknown = checked.reduce((n, box) => n + Number(box.dataset.unverified || 0), 0);
    const warning = failed || unknown
      ? " AI results include " + failed + " failed and " + unknown
        + " unverified goals. Review these before approving." : "";
    if (!unapproved) {
      title.textContent = "No goals to approve";
      status.textContent = "All existing goals have human approval. Tickets without goals still need review."
        + warning;
      actions("done");
      return;
    }
    title.textContent = "Approve all goals?";
    const tickets = checked.length === 1 ? "1 selected ticket" : checked.length + " selected tickets";
    const goals = unapproved === 1 ? "1 remaining goal" : unapproved + " remaining goals";
    status.textContent = `Mark ${goals} as Yes on ${tickets} for the current test iteration?`;
    if (replacements) {
      const results = replacements === 1 ? "1 result" : replacements + " results";
      status.textContent += ` This replaces ${results} for failed, blocked or edited goals.`;
    }
    status.textContent += warning;
    if (replacements && replacements < unapproved) actions("cancel", "unanswered", "all");
    else actions("cancel", "all");
  }

  board.addEventListener("submit", event => {
    const form = event.target;
    if (form.id !== "approve-tests" || event.defaultPrevented) return;
    if (event.submitter?.value === "statistics") {
      // Let the browser display the report. The window's save handler expects a redirect.
      event.stopPropagation();
      return;
    }
    event.preventDefault();
    if (dialog.open) return;
    const checked = Array.from(form.elements).filter(box =>
      box.name === "selected" && box.checked && !box.disabled);
    if (!checked.length) return;
    pending = {
      url: form.action,
      token: form.elements.ticketToken.value,
      checks: checked.map(box => box.value + ":" + box.dataset.revision)
    };
    ask(checked);
    dialog.showModal();
  });

  dialog.addEventListener("cancel", event => {
    if (busy) event.preventDefault();
  });
  dialog.addEventListener("close", () => {
    if (!pending) location.reload();
    pending = null;
  });
  dialog.addEventListener("click", async event => {
    const button = event.target.closest("button");
    if (!button || button.hidden) return;
    if (button.value === "cancel" || button.value === "done") {
      dialog.close();
      return;
    }
    const { url, token, checks } = pending;
    pending = null;
    busy = true;
    const all = button.value === "all";
    const body = new URLSearchParams({ ticketToken: token, approveAllGoals: String(all) });
    for (const check of checks) body.append("selected", check);
    actions();
    title.textContent = "Approving goals";
    status.textContent = `0 of ${checks.length} processed`;
    const progress = dialog.ownerDocument.createElement("progress");
    progress.max = 100;
    progress.value = 0;
    progress.setAttribute("aria-label", "Tickets processed");
    status.after(progress);
    try {
      const response = await mutate(url, {
        method: "POST", body, headers: { Accept: "application/x-ndjson" }
      });
      const result = await readOperation(response, (percent, message) => {
        progress.value = percent;
        status.textContent = message;
      });
      title.textContent = "Approval complete";
      progress.value = 100;
      status.textContent = `${result.total} of ${result.total} processed. `
        + `${result.total - result.issues.length} with all goals passed.`;
      for (const message of result.issues) {
        const item = dialog.ownerDocument.createElement("li");
        item.textContent = message;
        issues.append(item);
      }
      issues.hidden = !result.issues.length;
    } catch {
      progress.hidden = true;
      title.textContent = "Approval interrupted";
      status.textContent = "Some results may have been saved. Check the board before retrying.";
    } finally {
      busy = false;
      actions("done");
      dialog.querySelector('[value="done"]').focus();
    }
  });
}
