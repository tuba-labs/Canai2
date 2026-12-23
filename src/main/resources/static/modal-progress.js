// Native modality keeps the rest of the document inert. Guard scripted submits
// too, and ask before leaving the page through browser navigation.
export function lockDialog(dialog) {
  const view = dialog.ownerDocument.defaultView;
  const prevent = event => event.preventDefault();
  function blockOutside(event) {
    if (!dialog.contains(event.target)) {
      event.preventDefault();
      event.stopImmediatePropagation();
    }
  }
  function confirmLeave(event) {
    event.preventDefault();
    event.returnValue = true;
  }
  dialog.closedBy = "none";
  dialog.addEventListener("cancel", prevent);
  view.addEventListener("submit", blockOutside, true);
  view.addEventListener("click", blockOutside, true);
  view.addEventListener("beforeunload", confirmLeave);
  return () => {
    dialog.closedBy = "closerequest";
    dialog.removeEventListener("cancel", prevent);
    view.removeEventListener("submit", blockOutside, true);
    view.removeEventListener("click", blockOutside, true);
    view.removeEventListener("beforeunload", confirmLeave);
  };
}

export function beginModal(message, trigger = document.activeElement, content) {
  const dialog = document.createElement("dialog");
  dialog.className = "modal-progress";
  dialog.setAttribute("aria-label", message);
  const origin = content?.parentNode;
  const next = content?.nextSibling;
  const status = content?.querySelector("[role=status]") ?? document.createElement("strong");
  const bar = content?.querySelector("progress") ?? document.createElement("progress");
  if (content) {
    dialog.append(content);
  } else {
    status.setAttribute("role", "status");
    status.textContent = message;
    bar.setAttribute("aria-label", message);
    bar.max = 100;
    dialog.append(status, bar);
  }
  document.body.append(dialog);
  const unlock = lockDialog(dialog);
  dialog.showModal();
  function update(percent, text) {
    if (percent === null) bar.removeAttribute("value");
    else bar.value = percent;
    status.textContent = text;
  }
  function finish() {
    if (!dialog.isConnected) return;
    unlock();
    dialog.close();
    if (origin) origin.insertBefore(content, next);
    dialog.remove();
    // Callers may re-enable the invoking control after consuming the response.
    if (trigger && trigger !== document.body) requestAnimationFrame(() => {
      if (document.activeElement === document.body) trigger.focus({ preventScroll: true });
    });
  }
  return { finish, update };
}
