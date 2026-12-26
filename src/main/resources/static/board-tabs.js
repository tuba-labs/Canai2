import { openDialog } from "./dialogs.js";

const key = "canai.board.tabs";

export function setupBoardTabs(menu) {
  const trigger = menu.previousElementSibling;
  const add = menu.parentElement;
  const dialog = document.getElementById("board-tab-settings");
  const list = dialog.querySelector("ol");
  const template = dialog.querySelector("template");
  const tabs = new Map(Array.from(add.parentElement.querySelectorAll("[data-counts]"),
    marker => [marker.dataset.counts, marker.closest(".board-tab")]));
  let order;
  let reorder;

  function restore() {
    const remaining = new Map(tabs);
    order = [];
    try {
      const saved = JSON.parse(localStorage.getItem(key));
      if (Array.isArray(saved)) {
        for (const entry of saved) {
          if (!remaining.delete(entry?.id)) continue;
          tabs.get(entry.id).hidden = entry.hidden === true;
          order.push(entry.id);
        }
      }
    } catch {
      // Use the server order when preferences are unavailable.
    }
    for (const [id, tab] of remaining) {
      tab.hidden = false;
      order.push(id);
    }
    add.before(...order.map(id => tabs.get(id)));
    if (dialog.open) render();
  }

  function save() {
    try {
      const entries = order.map(id => ({ id, hidden: tabs.get(id).hidden }));
      localStorage.setItem(key, JSON.stringify(entries));
    } catch {
      dialog.querySelector("[role=status]").hidden = false;
    }
  }

  function movement(button, label, boundary, move) {
    button.ariaLabel = label;
    button.disabled = boundary;
    button.title = boundary ? "Already " + (button.hasAttribute("data-up") ? "first" : "last") : label;
    button.onclick = move;
  }

  function render(selected = document.activeElement.closest("li")?.dataset.board,
      focusUp = document.activeElement.hasAttribute("data-up")) {
    list.replaceChildren();
    order.forEach((id, index) => {
      const tab = tabs.get(id);
      const name = tab.querySelector(".board-name").textContent;
      const row = template.content.firstElementChild.cloneNode(true);
      row.dataset.board = id;
      row.querySelector("span").textContent = name;
      const checkbox = row.querySelector("input");
      const up = row.querySelector("[data-up]");
      const down = row.querySelector("[data-down]");
      if (reorder) {
        checkbox.remove();
        movement(up, "Move " + name + " up", index === 0, () => move(index, -1));
        movement(down, "Move " + name + " down", index === order.length - 1, () => move(index, 1));
      } else {
        up.remove();
        down.remove();
        checkbox.checked = !tab.hidden;
        checkbox.onchange = () => {
          tab.hidden = !checkbox.checked;
          save();
        };
      }
      list.append(row);
      if (selected === id) {
        const button = focusUp ? up : down;
        (reorder && !button.disabled ? button : row.querySelector(":enabled"))?.focus();
      }
    });
  }

  function move(index, step) {
    const next = index + step;
    const id = order[index];
    order.splice(index, 1);
    order.splice(next, 0, id);
    add.before(...order.map(id => tabs.get(id)));
    save();
    render(id, step < 0);
  }

  menu.addEventListener("click", event => {
    const action = event.target.closest("button");
    if (!action) return;
    menu.hidePopover();
    reorder = action.hasAttribute("data-order");
    dialog.querySelector("h2").textContent = action.textContent;
    dialog.querySelector("[data-hint]").textContent = reorder
      ? "Move boards up or down to set the tab order in this browser. Hidden boards keep their place."
      : "Checked boards appear in this browser’s tab bar. Hidden boards keep running.";
    render();
    openDialog(dialog, { opener: trigger });
  });
  dialog.querySelector(".primary-action").onclick = () => dialog.close();
  restore();
  trigger.hidden = false;
  window.addEventListener("storage", event => {
    if (event.key === key || event.key === null) restore();
  });
  window.addEventListener("pageshow", event => {
    if (event.persisted) restore();
  });
}
