const openMenu = ".ticket-priority-menu[open], .selection-menu[open]";

document.addEventListener("click", event => {
  for (const menu of document.querySelectorAll(openMenu)) {
    if (!menu.contains(event.target)) menu.open = false;
  }
});

function showHookTip(event) {
  event.target.closest(".manual-hook")?.classList.remove("dismissed");
}

document.addEventListener("focusin", showHookTip);
document.addEventListener("pointerover", showHookTip);
document.addEventListener("keydown", event => {
  if (event.key !== "Escape") return;
  for (const hook of document.querySelectorAll(".manual-hook:is(:hover, :focus)")) {
    hook.classList.add("dismissed");
  }
  const menu = event.target.closest(openMenu);
  if (menu) {
    menu.open = false;
    menu.querySelector("summary").focus();
  }
});
