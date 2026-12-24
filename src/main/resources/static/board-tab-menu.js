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
  menu.addEventListener("focusout", event => {
    if (event.relatedTarget && !menu.contains(event.relatedTarget)) menu.hidePopover();
  });
  menu.addEventListener("keydown", event => {
    const item = event.target;
    const next = {
      ArrowDown: item.nextElementSibling ?? menu.firstElementChild,
      ArrowUp: item.previousElementSibling ?? menu.lastElementChild,
      Home: menu.firstElementChild,
      End: menu.lastElementChild
    }[event.key];
    if (next) {
      event.preventDefault();
      next.focus();
    }
  });
}
