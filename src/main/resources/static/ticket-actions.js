import { openDialog } from "./dialogs.js";
import { choiceValue, renderAdaptiveChoice } from "./single-choice.js";

const openMenu = ".ticket-menu[open], .ticket-priority-menu[open], .selection-menu[open]";

document.addEventListener("click", event => {
  if (!event.target.closest("#quick-register")) return;
  // Keep the open form outside the lanes so a board refresh preserves the draft.
  const template = document.getElementById("quick-register-template");
  const dialog = template.content.querySelector("dialog").cloneNode(true);
  document.body.append(dialog);
  const form = dialog.querySelector("form");
  const type = renderAdaptiveChoice(form.elements.ticketType);
  const warning = dialog.querySelector("[data-yolo-only]");
  const ready = dialog.querySelector("[data-quick-ready]");
  function showType() {
    const yolo = choiceValue(type) === "YOLO";
    if (warning) warning.hidden = !yolo;
    if (ready) ready.hidden = yolo;
    if (yolo) type.setAttribute("aria-describedby", warning.id);
    else type.removeAttribute("aria-describedby");
  }
  type.addEventListener("change", showType);
  form.addEventListener("reset", () => queueMicrotask(showType));
  showType();
  dialog.querySelector("button[type=button]").addEventListener("click", () => dialog.close());
  dialog.addEventListener("cancel", event => {
    if (form.inert) event.preventDefault();
  });
  dialog.addEventListener("close", () => {
    dialog.remove();
    document.getElementById("quick-register")?.focus({ preventScroll: true });
  });
  dialog.showModal();
});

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
    const id = CSS.escape(card.dataset.boardCard);
    openDialog(deletion, {
      opener: event.submitter,
      fallback: () => document.querySelector(`[data-board-card="${id}"] .ticket-delete-request button`)
        ?? document.querySelector('[data-stage="TODO"] [data-select-all]:enabled, #quick-register')
    });
  });
}

document.addEventListener("click", event => {
  if (event.target.closest("dialog")) return;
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
