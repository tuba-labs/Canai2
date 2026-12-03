document.addEventListener("click", event => {
  for (const menu of document.querySelectorAll(".ticket-priority-menu[open]")) {
    if (!menu.contains(event.target)) menu.open = false;
  }
});

document.addEventListener("keydown", event => {
  const menu = event.target.closest(".ticket-priority-menu[open]");
  if (event.key === "Escape" && menu) {
    menu.open = false;
    menu.querySelector("summary").focus();
  }
});
