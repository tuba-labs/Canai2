// Keep the control's other descriptions, including help added while editing.
const errors = new WeakMap();
let sequence = 0;

function controls(field) {
  if (field.type === "checkbox" && field.closest("[data-checkbox-group]")) {
    return [...field.closest("[data-checkbox-group]").querySelectorAll("input:enabled")]
      .filter(item => item.name === field.name);
  }
  if (field.type !== "radio" || !field.name || !field.form) return [field];
  return [...field.form.elements].filter(item =>
    item.type === "radio" && item.name === field.name && !item.matches(":disabled"));
}

function describe(field, id, add) {
  const ids = new Set(field.getAttribute("aria-describedby")?.match(/\S+/g));
  if (add) ids.add(id);
  else ids.delete(id);
  if (ids.size) field.setAttribute("aria-describedby", [...ids].join(" "));
  else field.removeAttribute("aria-describedby");
}

export function clearFieldError(field) {
  const error = errors.get(field);
  if (!error) return;
  for (const control of error.fields) {
    describe(control, error.node.id, false);
    control.removeAttribute("aria-invalid");
    errors.delete(control);
  }
  if (error.node.hasAttribute("data-generated-error")) error.node.remove();
  else error.node.hidden = true;
}

function messageBeside(field) {
  const node = document.createElement("p");
  node.className = "settings-note field-error";
  node.dataset.generatedError = "";
  node.setAttribute("role", "alert");
  const group = field.closest(".segments, [data-field-group]");
  const label = field.closest("label");
  if (group?.hasAttribute("data-checkbox-group")) (label ?? field).before(node);
  else (group ?? label ?? field).after(node);
  return node;
}

export function showFieldError(field, text, existing) {
  const node = existing ?? errors.get(field)?.node ?? messageBeside(field);
  if (!node.id) {
    let id;
    do {
      id = "field-error-" + ++sequence;
    } while (document.getElementById(id));
    node.id = id;
  }
  node.hidden = false;
  if (node.textContent !== text) node.textContent = text;
  const fields = controls(field);
  for (const control of fields) {
    errors.set(control, { node, fields });
    control.setAttribute("aria-invalid", "true");
    describe(control, node.id, true);
  }
}

export function revealError(field) {
  if (field.hidden) {
    field.closest("[data-markdown-editor]")
      ?.querySelector("[data-markdown-toggle][aria-pressed=true]")?.click();
  }
  for (let parent = field.parentElement; parent; parent = parent.parentElement) {
    if (parent.matches("details")) parent.open = true;
    if (parent.hidden && parent.matches('[role="tabpanel"], [data-settings-panel]')) {
      const tab = [...document.querySelectorAll('[role="tab"], [data-tab]')].find(item =>
        (parent.id && item.getAttribute("aria-controls") === parent.id)
        || (item.dataset.tab && item.dataset.tab === parent.dataset.settingsPanel));
      tab?.click();
    }
    if (parent.hidden) parent.hidden = false;
    if (parent.matches("dialog:not([open])")) parent.showModal();
  }
  field.focus({ preventScroll: true });
  field.scrollIntoView({ block: "center", inline: "nearest" });
}

export function watchFields() {
  // Native validation emits one invalid event per control before submit can fire.
  let first;
  function validate(event) {
    const field = event.target;
    if (event.defaultPrevented || field.hasAttribute("data-board-field")) return;
    event.preventDefault();
    showFieldError(field, field.validity.patternMismatch && field.title
      ? field.title : field.validationMessage);
    if (first) return;
    first = field;
    setTimeout(() => {
      if (first.isConnected && errors.has(first)) revealError(first);
      first = null;
    });
  }
  // Invalid does not bubble. Let the editor's own invalid handler run first.
  document.addEventListener("invalid", event => {
    event.target.addEventListener("invalid", validate, { once: true });
  }, true);
  for (const type of ["input", "change"]) {
    document.addEventListener(type, event => clearFieldError(event.target), true);
  }
  document.addEventListener("reset", event => {
    if (!event.defaultPrevented) [...event.target.elements].forEach(clearFieldError);
  });
}
