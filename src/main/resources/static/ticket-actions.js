const openMenu = ".ticket-priority-menu[open], .selection-menu[open]";

document.addEventListener("click", event => {
  for (const menu of document.querySelectorAll(openMenu)) {
    if (!menu.contains(event.target)) menu.open = false;
  }
});

document.addEventListener("keydown", event => {
  const menu = event.target.closest(openMenu);
  if (event.key === "Escape" && menu) {
    menu.open = false;
    menu.querySelector("summary").focus();
  }
});
