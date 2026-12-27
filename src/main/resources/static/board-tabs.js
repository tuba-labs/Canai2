import { openDialog } from "./dialogs.js";

export function setupBoardTabs(menu) {
  const trigger = menu.previousElementSibling;
  const nav = menu.closest(".board-tabs");
  const dialog = document.getElementById("board-tab-settings");
  const list = dialog.querySelector("ol");
  const template = dialog.querySelector("template");
  let reorder;

  function tabs() {
    return Array.from(nav.querySelectorAll("[data-counts]"), marker => ({
      id: marker.dataset.counts, tab: marker.closest(".board-tab")
    }));
  }

  function save() {
    try {
      const entries = tabs().map(({ id, tab }) => ({ id, hidden: tab.hidden }));
      localStorage.setItem(nav.dataset.preferences, JSON.stringify(entries));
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
    const order = tabs();
    order.forEach(({ id, tab }, index) => {
      const name = tab.querySelector(".board-name").textContent;
      const row = template.content.firstElementChild.cloneNode(true);
      row.dataset.board = id;
      row.querySelector("span").textContent = name;
      const checkbox = row.querySelector("input");
      const up = row.querySelector("[data-up]");
      const down = row.querySelector("[data-down]");
      if (reorder) {
        checkbox.remove();
        movement(up, "Move " + name + " up", index === 0, () => move(tab, id, true));
        movement(down, "Move " + name + " down", index === order.length - 1,
          () => move(tab, id, false));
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

  function move(tab, id, up) {
    if (up) tab.previousElementSibling.before(tab);
    else tab.nextElementSibling.after(tab);
    save();
    render(id, up);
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
  nav.addEventListener("canai-tabs-restored", () => {
    if (dialog.open) render();
  });
  trigger.hidden = false;
}
