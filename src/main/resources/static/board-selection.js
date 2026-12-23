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
      retry.disabled = !count;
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
    if (!button) return;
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
  board.addEventListener("submit", event => {
    if (!event.target.closest(".selection-menu")) return;
    const checked = checkedSelection(event.target);
    const action = event.submitter?.value;
    if (!checked.length || (action === "DELETE" && !confirmDeletion(checked))
        || (action === "TRASH" && !confirmTrash(checked))) {
      event.preventDefault();
    }
  });
  return restore;
}

function selectionPreview(checked, describe) {
  const preview = Array.from(checked).slice(0, 5).map(describe);
  if (checked.length > preview.length) preview.push(`… and ${checked.length - preview.length} more`);
  return preview.join("\n");
}

function confirmTrash(checked) {
  const count = checked.length;
  const noun = count === 1 ? "investigation" : "investigations";
  const title = box => box.closest(".investigation-choice")?.querySelector("strong")?.textContent.trim()
    || box.value.split(":")[0];
  if (!confirm(`Delete ${count} selected ${noun}, including all messages and files? `
      + "Created tickets will remain.\n\n" + selectionPreview(checked, title))) return false;
  const ongoing = checked.filter(box =>
    box.closest(".investigation-choice")?.querySelector(".ongoing-interview"));
  if (!ongoing.length) return true;
  const warning = ongoing.length === 1 ? "One interview is in progress."
    : `${ongoing.length} interviews are in progress.`;
  return confirm(warning + " You won't be able to resume after deletion. Delete anyway?\n\n"
    + selectionPreview(ongoing, title));
}

function confirmDeletion(checked) {
  const count = checked.length;
  const tickets = count === 1 ? "ticket" : "tickets";
  const preview = selectionPreview(checked, box => {
    const title = box.closest(".ticket-card")?.querySelector("h3")?.textContent.trim();
    return title ? `${selectionKey(box)} · ${title}` : selectionKey(box);
  });
  return confirm(`Delete ${count} selected To do ${tickets} from the board, `
    + "including attachments and history?\n\n" + preview);
}

function updateSelection(lane) {
  const button = lane.querySelector("[data-select-all]");
  button.hidden = false;
  button.disabled = !lane.querySelector(checkbox);
  const all = !button.disabled && !lane.querySelector(checkbox + ":not(:checked)");
  button.toggleAttribute("data-all-selected", all);
  button.title = all ? "Select none" : "Select all";
  button.setAttribute("aria-label", button.title);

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
  for (const action of menu.querySelectorAll("button")) {
    action.disabled = action.hasAttribute("data-approve")
      ? !Array.from(checked).some(box => !box.dataset.aiOnly) : !count;
  }
}
