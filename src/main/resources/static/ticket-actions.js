const openMenu = ".ticket-menu[open], .ticket-priority-menu[open], .selection-menu[open]";

const deletion = document.getElementById("delete-ticket");
if (deletion?.showModal) {
  const confirmation = deletion.querySelector("form");
  deletion.querySelector("button[type=button]").addEventListener("click", () => deletion.close());
  deletion.addEventListener("cancel", event => {
    if (confirmation.inert) event.preventDefault();
  });
  document.addEventListener("submit", event => {
    const request = event.target;
    if (!request.matches(".ticket-delete-request")) return;
    event.preventDefault();
    // Keep the reviewed ticket and version together even if polling replaces the card.
    const card = request.closest("[data-board-card]");
    const title = card.querySelector("h3").textContent.trim();
    deletion.querySelector("#delete-target").textContent = `${card.dataset.boardCard} · ${title}`;
    confirmation.querySelector("[data-submit-error]")?.remove();
    confirmation.action = request.action;
    confirmation.elements.version.value = request.dataset.version;
    deletion.showModal();
  });
}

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
