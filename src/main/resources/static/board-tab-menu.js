import { setupBoardTabs } from "./board-tabs.js";

const actions = document.getElementById("board-tab-actions");
if (actions) setupBoardTabs(actions);

function position(menu) {
  const button = menu.previousElementSibling.getBoundingClientRect();
  const { width, height } = menu.getBoundingClientRect();
  const viewport = document.documentElement;
  const left = Math.min(button.left, viewport.clientWidth - width - 8);
  const below = button.bottom + 4;
  const top = below + height <= viewport.clientHeight - 8 ? below : button.top - height - 4;
  menu.style.left = Math.max(8, left) + "px";
  menu.style.top = Math.max(8, Math.min(top, viewport.clientHeight - height - 8)) + "px";
}

for (const menu of document.querySelectorAll(".board-tab-menu")) {
  const place = () => position(menu);
  menu.addEventListener("toggle", event => {
    if (event.newState === "open") {
      place();
      window.addEventListener("resize", place);
      window.addEventListener("scroll", place, true);
    } else {
      window.removeEventListener("resize", place);
      window.removeEventListener("scroll", place, true);
    }
  });
  menu.addEventListener("click", event => {
    if (event.target.closest("a")) menu.hidePopover();
  });
  menu.parentElement.addEventListener("focusout", event => {
    const next = event.relatedTarget;
    // Let the trigger's native click toggle the popover after it takes focus.
    if (next && next !== menu.previousElementSibling && !menu.contains(next)
        && menu.matches(":popover-open")) {
      menu.hidePopover();
    }
  });
  menu.addEventListener("keydown", event => {
    const items = Array.from(menu.querySelectorAll("a, button"));
    const index = items.indexOf(event.target);
    const next = {
      ArrowDown: items[index + 1] ?? items[0],
      ArrowUp: items.at(index - 1),
      Home: items[0],
      End: items.at(-1)
    }[event.key];
    if (next) {
      event.preventDefault();
      next.focus();
    }
  });
}
