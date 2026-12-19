const selection = 'input[type="checkbox"][name="selected"]';
const checkbox = selection + ":enabled";

// Only To do keeps selection across edits. Tests and investigations use the displayed revision.
function selectionKey(box) {
  return box.dataset.selectionKey ?? box.value;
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
    let restored = 0;
    for (const box of root.querySelectorAll(selection)) {
      box.hidden = false;
      box.checked = !box.disabled && selected.has(selectionKey(box));
      if (box.checked) restored++;
    }
    if (restored !== selected.size) save(root);
    for (const button of root.querySelectorAll("[data-select-all]")) {
      updateButton(button.closest(".lane"));
    }
  }

  board.addEventListener("click", event => {
    const button = event.target.closest("[data-select-all]");
    if (!button) return;
    const lane = button.closest(".lane");
    const check = !!lane.querySelector(checkbox + ":not(:checked)");
    for (const box of lane.querySelectorAll(checkbox)) box.checked = check;
    updateButton(lane);
    save(board);
  });
  board.addEventListener("change", event => {
    if (!event.target.matches(checkbox)) return;
    updateButton(event.target.closest(".lane"));
    save(board);
  });
  board.addEventListener("submit", event => {
    if (!event.target.closest(".selection-menu")) return;
    const checked = event.target.closest(".lane").querySelectorAll(checkbox + ":checked");
    if (!checked.length || (event.submitter?.value === "DELETE" && !confirmDeletion(checked))) {
      event.preventDefault();
    }
  });
  restore(board);
  return restore;
}

function confirmDeletion(checked) {
  const count = checked.length;
  const tickets = count === 1 ? "ticket" : "tickets";
  const preview = Array.from(checked).slice(0, 5).map(box => {
    const title = box.closest(".ticket-card")?.querySelector("h3")?.textContent.trim();
    return title ? `${selectionKey(box)} · ${title}` : selectionKey(box);
  });
  if (count > preview.length) preview.push(`… and ${count - preview.length} more`);
  return confirm(`Delete ${count} selected To do ${tickets} from the board, `
    + "including attachments and history?\n\n" + preview.join("\n"));
}

function updateButton(lane) {
  const button = lane.querySelector("[data-select-all]");
  button.hidden = false;
  button.disabled = !lane.querySelector(checkbox);
  const all = !button.disabled && !lane.querySelector(checkbox + ":not(:checked)");
  button.textContent = all ? "Select none" : "Select all";

  const approve = lane.querySelector("#approve-tests button[type=submit]");
  if (approve) approve.disabled = !lane.querySelector(checkbox + ":checked");

  const menu = lane.querySelector(".selection-menu");
  if (!menu) return;
  menu.hidden = false;
  const checked = lane.querySelectorAll(checkbox + ":checked");
  menu.querySelector("[aria-live]").textContent = checked.length + " selected";
  for (const action of menu.querySelectorAll("button")) action.disabled = !checked.length;
}
