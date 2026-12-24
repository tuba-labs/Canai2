let sequence = 0;

// Keep the visible heading as the name even when the same template is cloned.
export function openDialog(dialog, { focus, opener = document.activeElement, fallback } = {}) {
  const heading = dialog.querySelector("h1, h2, h3");
  if (heading) {
    if (!heading.id || document.getElementById(heading.id) !== heading) {
      heading.id = "dialog-heading-" + ++sequence;
    }
    dialog.setAttribute("aria-labelledby", heading.id);
    dialog.removeAttribute("aria-label");
  }
  dialog.addEventListener("close", () => {
    if (dialog.open) return;
    const target = opener?.isConnected && !opener.matches(":disabled") && opener.getClientRects().length
      ? opener : fallback?.();
    if (target && (!document.querySelector("dialog:modal") || target.closest("dialog:modal"))) {
      target.focus({ preventScroll: true });
    }
  }, { once: true });
  dialog.showModal();
  if (focus === "heading") {
    heading.tabIndex = -1;
    heading.focus();
  } else {
    focus?.focus();
  }
}

// A dismissed dialog never authorises a write. Use plain text for user-provided titles.
export function confirmRemoval({ title, message, items = [], keep, action, opener, fallback }) {
  const dialog = document.createElement("dialog");
  dialog.className = "removal-confirmation";
  const heading = document.createElement("h2");
  heading.textContent = title;
  const detail = document.createElement("p");
  detail.id = "removal-detail-" + ++sequence;
  detail.textContent = message;
  dialog.setAttribute("aria-describedby", detail.id);
  dialog.append(heading, detail);
  if (items.length) {
    const list = document.createElement("ul");
    for (const text of items) {
      const item = document.createElement("li");
      item.textContent = text;
      list.append(item);
    }
    dialog.append(list);
  }
  const actions = document.createElement("div");
  actions.className = "ticket-feedback-actions";
  const cancel = document.createElement("button");
  cancel.type = "button";
  cancel.className = "secondary-action";
  cancel.textContent = keep;
  cancel.autofocus = true;
  cancel.onclick = () => dialog.close();
  const remove = document.createElement("button");
  remove.type = "button";
  remove.className = "primary-action ticket-delete-submit";
  remove.textContent = action;
  remove.onclick = () => dialog.close("confirmed");
  actions.append(cancel, remove);
  dialog.append(actions);
  document.body.append(dialog);
  openDialog(dialog, { focus: cancel, opener, fallback });
  return new Promise(resolve => {
    dialog.addEventListener("close", () => {
      dialog.remove();
      resolve(dialog.returnValue === "confirmed");
    }, { once: true });
  });
}
