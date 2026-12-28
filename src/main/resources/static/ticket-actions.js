import { onFilePaste } from "./attachment-paste.js";
import { openDialog } from "./dialogs.js";
import { choiceValue, renderAdaptiveChoice } from "./single-choice.js";

const openMenu = ".ticket-menu[open], .ticket-priority-menu[open], .selection-menu[open]";

function ticketText(button) {
  const card = button.closest("[data-board-card], .active-release");
  const title = card.dataset.filterTitle ?? card.querySelector("h3 a, h2 a").textContent;
  const heading = button.value + " · " + title;
  const description = card.dataset.filterDescription;
  return description ? heading + "\n\n" + description : heading;
}

let copyTimer;
document.addEventListener("click", async event => {
  const button = event.target.closest("[data-copy-ticket]");
  if (!button) return;
  const menu = button.closest(".ticket-menu");
  const opener = menu.querySelector("summary");
  const idOnly = button.dataset.copyTicket === "id";
  const text = idOnly ? button.value : ticketText(button);
  menu.open = false;
  opener.focus({ preventScroll: true });

  const status = document.getElementById("ticket-copy-status");
  clearTimeout(copyTimer);
  status.textContent = "";
  try {
    await navigator.clipboard.writeText(text);
  } catch {
    const dialog = document.getElementById("ticket-copy");
    const field = dialog.querySelector("textarea");
    field.value = text;
    openDialog(dialog, { focus: field, opener, fallback: () => document.getElementById(opener.id) });
    field.select();
    return;
  }
  status.textContent = idOnly ? "Ticket ID copied." : "Ticket copied.";
  copyTimer = setTimeout(() => { status.textContent = ""; }, 2500);
});

function quickAttachments(form) {
  const list = form.querySelector(".ticket-upload-list");
  const uploads = new Map();
  onFilePaste(form, files => {
    for (const file of files) {
      const row = document.createElement("li");
      const filename = file.name || "attachment";
      const name = document.createElement("span");
      name.dataset.attachmentName = "";
      name.textContent = filename;
      const remove = document.createElement("button");
      remove.type = "button";
      remove.className = "secondary-action";
      remove.textContent = "Remove";
      remove.setAttribute("aria-label", "Remove " + filename);
      remove.addEventListener("click", () => {
        uploads.delete(row);
        row.remove();
        form.elements.title.focus();
      });
      uploads.set(row, { file, filename });
      row.append(name, remove);
      list.append(row);
    }
  });
  form.addEventListener("formdata", ({ formData }) => {
    for (const { file, filename } of uploads.values()) {
      formData.append("attachments", file, filename);
    }
  });
  form.addEventListener("reset", () => {
    uploads.clear();
    list.replaceChildren();
  });
}

document.addEventListener("click", event => {
  if (!event.target.closest("#quick-register")) return;
  // Keep the open form outside the lanes so a board refresh preserves the draft.
  const template = document.getElementById("quick-register-template");
  const dialog = template.content.querySelector("dialog").cloneNode(true);
  document.body.append(dialog);
  const form = dialog.querySelector("form");
  quickAttachments(form);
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
