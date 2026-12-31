import { disableFor } from "./button-state.js";
import { reviewDeletion } from "./board-deletion.js";

const selection = 'input[type="checkbox"][name="selected"]';
const checkbox = selection + ":enabled:not(.ticket-list > [hidden] *)";

// Only To do keeps selection across edits. Tests and investigations use the displayed revision.
function selectionKey(box) {
  return box.dataset.selectionKey ?? box.value;
}

export function checkedSelection(form) {
  return Array.from(form.elements).filter(box => box.matches(checkbox + ":checked"));
}

export function visibleFailures(root) {
  return root.querySelectorAll('[data-stage="NEEDS_INPUT"] [data-retry]:not([hidden])');
}

export function setupTicketSelection(board) {
  const key = "canai.board.selection." + board.dataset.boardId;
  let selected = new Set();
  try {
    const saved = JSON.parse(sessionStorage.getItem(key));
    if (Array.isArray(saved)) selected = new Set(saved);
  } catch {
    // Polling can still preserve selection without browser storage.
  }

  function save(root) {
    selected = new Set(Array.from(root.querySelectorAll(checkbox + ":checked"), selectionKey));
    try {
      if (selected.size) sessionStorage.setItem(key, JSON.stringify([...selected]));
      else sessionStorage.removeItem(key);
    } catch {
      // Keep the selection in memory for this page.
    }
  }

  function restore(root) {
    if (!root.querySelector(".lanes")) return;
    const retry = root.querySelector("#retry-failed");
    if (retry) {
      const count = visibleFailures(root).length;
      retry.textContent = `Retry failed (${count})`;
      disableFor(retry, !count && "No visible failed tickets can be retried.");
      retry.hidden = false;
    }
    let restored = 0;
    for (const box of root.querySelectorAll(selection)) {
      box.hidden = false;
      box.checked = box.matches(checkbox) && selected.has(selectionKey(box));
      if (box.checked) restored++;
    }
    if (restored !== selected.size) save(root);
    for (const button of root.querySelectorAll("[data-select-all]")) {
      updateSelection(button.closest(".lane"));
    }
  }

  board.addEventListener("click", event => {
    const button = event.target.closest("[data-select-all]");
    if (!button) {
      const merge = event.target.closest("button[data-merge][aria-expanded]");
      if (merge) {
        const modes = merge.nextElementSibling;
        modes.hidden = !modes.hidden;
        merge.setAttribute("aria-expanded", String(!modes.hidden));
      }
      return;
    }
    const lane = button.closest(".lane");
    const check = !!lane.querySelector(checkbox + ":not(:checked)");
    for (const box of lane.querySelectorAll(checkbox)) box.checked = check;
    updateSelection(lane);
    save(board);
  });
  board.addEventListener("change", event => {
    if (!event.target.matches(checkbox)) return;
    updateSelection(event.target.closest(".lane"));
    save(board);
  });
  let reviewing = false;
  let confirmed;
  board.addEventListener("submit", async event => {
    if (event.defaultPrevented || !event.target.closest(".selection-menu")) return;
    const checked = checkedSelection(event.target);
    if (!checked.length) return event.preventDefault();
    const button = event.submitter;
    if (!["DELETE", "TRASH"].includes(button?.value) || confirmed === button) return;
    event.preventDefault();
    if (reviewing) return;
    reviewing = true;
    try {
      confirmed = await reviewDeletion(event.target, button, checked, checkedSelection);
      if (confirmed) confirmed.form.requestSubmit(confirmed);
    } finally {
      confirmed = null;
      reviewing = false;
    }
  });
  return restore;
}

function updateSelection(lane) {
  const button = lane.querySelector("[data-select-all]");
  button.hidden = false;
  button.disabled = !lane.querySelector(checkbox);
  const all = !button.disabled && !lane.querySelector(checkbox + ":not(:checked)");
  button.toggleAttribute("data-all-selected", all);
  const label = all ? "Select none" : "Select all";
  button.title = button.disabled ? "No visible items can be selected in this column." : label;
  button.setAttribute("aria-label", label);

  const checked = lane.querySelectorAll(checkbox + ":checked");
  const count = checked.length;
  const heading = lane.querySelector("h2");
  // Keep the total or filtered "visible of total" supplied by the board.
  const prefix = count ? `(${count}/` : "(";
  heading.textContent = heading.textContent.replace(/\((?:\d+\/)?(?=\d)/, prefix);

  const menu = lane.querySelector(".selection-menu");
  if (!menu) return;
  menu.hidden = false;
  menu.querySelector("[aria-live]").textContent = count + " selected";
  const eligible = Array.from(checked).filter(box => box.dataset.mergeable === "true").length;
  for (const action of menu.querySelectorAll("button")) {
    if (action.hasAttribute("data-merge")) {
      disableFor(action, eligible < 2 && "Select at least two ordinary Implementation tickets.");
      if (action.disabled && action.hasAttribute("aria-expanded")) {
        action.setAttribute("aria-expanded", "false");
        action.nextElementSibling.hidden = true;
      }
      continue;
    }
    const approve = action.hasAttribute("data-approve");
    disableFor(action, approve && !Array.from(checked).some(box => !box.dataset.aiOnly)
      ? "Select a ticket that allows human testing."
      : !count && "Select at least one item in this column.");
  }
}
