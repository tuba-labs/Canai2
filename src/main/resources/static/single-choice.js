import { clearFieldError } from "./field-errors.js";

let sequence = 0;

export function choiceInput(control) {
  if (control.matches("select")) return control;
  return control.querySelector("input:checked:enabled") ?? control.querySelector("input:enabled");
}

export function choiceValue(control) {
  if (control.matches("select")) {
    const current = control.selectedOptions[0];
    return current && !current.hasAttribute("data-prompt") ? current.value : null;
  }
  return control.querySelector("input:checked")?.value ?? null;
}

// A choice change is a local edit. Explicit commands own any writes.
export function renderSegments(group, name, options, {
  required, describedBy, form, invalid, initial
} = {}) {
  const focus = group.contains(document.activeElement) ? document.activeElement.value : null;
  const labels = options.map(option => {
    const label = document.createElement("label");
    const radio = document.createElement("input");
    radio.type = "radio";
    radio.name = name;
    radio.value = option.value;
    radio.defaultChecked = initial ? option === initial : option.defaultSelected;
    radio.checked = option.selected;
    radio.required = !!required;
    radio.disabled = option.disabled || option.hidden || !!option.closest("optgroup:disabled");
    label.hidden = option.hidden;
    if (describedBy) radio.setAttribute("aria-describedby", describedBy);
    if (invalid) radio.setAttribute("aria-invalid", "true");
    if (form) radio.setAttribute("form", form);
    Object.assign(radio.dataset, option.dataset);
    const icon = option.querySelector("svg, .ticket-priority-icon");
    const text = icon ? option.label.replace(icon.textContent.trim(), "").trim() : option.label;
    label.append(radio, text);
    if (icon) label.append(icon.cloneNode(true));
    return label;
  });
  group.replaceChildren(...labels);
  if (focus !== null) focusChoice(group, focus);
}

function focusChoice(control, value) {
  const matching = [...control.querySelectorAll("input:enabled")].find(item => item.value === value);
  (matching ?? choiceInput(control))?.focus({ preventScroll: true });
}

function segments(select, options, previous) {
  const group = document.createElement("fieldset");
  group.className = "segments";
  group.setAttribute("role", "radiogroup");
  group.disabled = select.disabled;
  group.hidden = select.hidden;
  if (select.id) group.id = select.id;
  Object.assign(group.dataset, select.dataset);
  for (const attribute of ["aria-label", "aria-labelledby"]) {
    if (select.hasAttribute(attribute)) group.setAttribute(attribute, select.getAttribute(attribute));
  }
  if (!group.hasAttribute("aria-labelledby") && !group.hasAttribute("aria-label")) {
    const label = select.labels[0] ?? previous.labels?.[0];
    if (label) {
      label.id ||= "choice-label-" + ++sequence;
      group.setAttribute("aria-labelledby", label.id);
    } else if (previous.hasAttribute("aria-labelledby")) {
      group.setAttribute("aria-labelledby", previous.getAttribute("aria-labelledby"));
    }
  }
  if (select.required) group.setAttribute("aria-required", "true");
  const name = select.name || "choice-" + ++sequence;
  const all = [...select.options];
  renderSegments(group, name, options, {
    // A disabled select still has a reset default. Ignore only disabled options and groups.
    initial: all.findLast(option => option.defaultSelected)
      ?? all.find(option => !option.disabled && !option.closest("optgroup:disabled")),
    required: select.required,
    invalid: select.getAttribute("aria-invalid") === "true",
    describedBy: select.getAttribute("aria-describedby"),
    // An unnamed display filter inside a form must remain outside the submission.
    form: select.name ? select.getAttribute("form") : "unsubmitted-" + name
  });
  return group;
}

// Keep the existing adaptive fields compatible, including filtered lists with a full count.
export function renderAdaptiveChoice(select, previous = select, count, value) {
  const total = count ?? select.querySelectorAll("option:not([data-prompt])").length;
  return renderChoice(select, { previous, value, segmented: total >= 2 && total <= 6 });
}

// Keep native selects unless the caller explicitly requests segments. Mark prompts with data-prompt.
export function renderChoice(select, {
  previous = select, value = choiceValue(previous), segmented = false
} = {}) {
  if (select.multiple) return select;
  const options = [...select.options].filter(option => !option.hasAttribute("data-prompt"));
  const focus = previous.contains(document.activeElement) ? document.activeElement.value : null;
  if (previous !== select) {
    if (value === null && previous.matches(".segments")) {
      select.selectedIndex = [...select.options].findIndex(option => option.hasAttribute("data-prompt"));
    } else if (value !== null) {
      const selected = options.find(option => option.value === value);
      if (selected) selected.selected = true;
    }
  }
  const control = segmented ? segments(select, options, previous) : select;
  if (control !== previous) {
    for (const field of previous.matches(".segments") ? previous.elements : [previous]) {
      clearFieldError(field);
    }
    previous.replaceWith(control);
    if (focus !== null) focusChoice(control, focus);
  }
  return control;
}
