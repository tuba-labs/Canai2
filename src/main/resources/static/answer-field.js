import { clearFieldError } from "./field-errors.js";

function addOptions(select, prompt, choices, value) {
  const unanswered = !choices.includes(value);
  const placeholder = new Option(prompt, "", unanswered, unanswered);
  placeholder.dataset.prompt = "";
  placeholder.disabled = true;
  select.add(placeholder);
  for (const choice of choices) {
    select.add(new Option(choice, choice, value === choice, value === choice));
  }
}

// Keep the original textarea for free text, including attachment insertion and shortcuts.
export function answerField(source, { type, options, other }, value, comment, changed) {
  const group = document.createElement("div");
  group.className = "answer-field";
  const select = type === "CHOICE" || type === "BOOLEAN";
  const field = type === "TEXT" ? source : document.createElement(select ? "select" : "input");
  source.replaceWith(group);
  group.append(field);
  for (const name of ["id", "name", "aria-labelledby", "aria-describedby"]) {
    if (source.hasAttribute(name)) field.setAttribute(name, source.getAttribute(name));
  }
  field.required = true;
  field.autocomplete = "off";
  let toggle;
  if (select) {
    const supplied = type === "BOOLEAN" ? ["Yes", "No"] : options;
    const choices = other ? [...supplied, other] : supplied;
    addOptions(field, "Choose an answer", choices, value);
  } else if (type === "INTEGER") {
    field.pattern = "-?[0-9]+";
    field.placeholder = field.title = "Whole number";
  } else if (type === "DATE") {
    field.type = "date";
    field.min = "0001-01-01";
    field.max = "9999-12-31";
  } else if (type === "RGB") {
    field.pattern = "#[0-9a-fA-F]{6}";
    field.placeholder = field.title = "#RRGGBB";
    const picker = document.createElement("input");
    picker.type = "color";
    picker.setAttribute("aria-label", "Pick an RGB color");
    if (value && value !== other) picker.defaultValue = value;
    picker.oninput = () => fill(picker.value);
    field.addEventListener("input", () => {
      if (field.validity.valid) picker.value = field.value;
    });
    group.append(picker);
  }
  if (!select && other) {
    const label = document.createElement("label");
    toggle = document.createElement("input");
    toggle.type = "checkbox";
    toggle.name = field.name;
    toggle.value = other;
    toggle.defaultChecked = value === other;
    label.append(toggle, " " + other);
    group.append(label);
  }
  if (!select) {
    if (field !== source) field.defaultValue = toggle?.checked ? "" : value;
    field.value = toggle?.checked ? "" : value;
  }
  if (!select && options.length) {
    const suggestions = document.createElement("select");
    suggestions.className = "answer-suggestions";
    suggestions.setAttribute("aria-label", "Choose a suggestion");
    const question = field.getAttribute("aria-labelledby") || field.getAttribute("aria-describedby");
    if (question) suggestions.setAttribute("aria-describedby", question);
    addOptions(suggestions, "Choose a suggestion", options);
    suggestions.onchange = () => {
      fill(suggestions.value);
      suggestions.selectedIndex = 0;
      field.focus();
    };
    group.append(suggestions);
  }
  function fill(text) {
    field.value = text;
    field.dispatchEvent(new Event("input", { bubbles: true }));
  }
  const read = () => toggle?.checked ? other : field.value;
  function disable(skipped) {
    group.inert = skipped;
    field.disabled = skipped || Boolean(toggle?.checked);
    if (toggle) toggle.disabled = skipped;
    for (const auxiliary of group.querySelectorAll(".answer-suggestions, input[type=color]")) {
      auxiliary.disabled = field.disabled;
    }
    if (field.disabled) group.querySelectorAll("input, textarea, select").forEach(clearFieldError);
    requireComment(comment, !skipped && (select ? read() === other : Boolean(toggle?.checked)));
  }
  group.oninput = event => {
    if (event.target !== field && event.target !== toggle) return;
    disable(false);
    changed(read());
  };
  disable(false);
  return {
    group, disable, field,
    focus: () => (toggle?.checked ? toggle : field).focus()
  };
}

export function requireComment(comment, required) {
  const details = comment.closest("details");
  details.querySelector("summary").textContent = required
    ? "Comment (required)" : "Comment (optional)";
  if (comment.required && !required) clearFieldError(comment);
  comment.required = required;
  if (required) details.open = true;
  comment.oninvalid = () => { details.open = true; };
  comment.setCustomValidity(required && !comment.value.trim() ? "Explain your answer." : "");
}

for (const source of document.querySelectorAll("textarea[data-answer-type]")) {
  const options = [...source.parentElement.querySelectorAll("[data-option]")];
  const comment = source.form.elements.comment;
  const answer = answerField(source, {
    type: source.dataset.answerType, options: options.map(item => item.textContent),
    other: source.dataset.other
  }, source.value, comment, value => {
    answer.field.setCustomValidity(value.trim() ? "" : "Enter an answer.");
  });
  comment.form.addEventListener("reset", () => queueMicrotask(() => {
    answer.field.setCustomValidity("");
    answer.disable(false);
  }));
  comment.oninput = () => requireComment(comment, comment.required);
  options.forEach(item => item.remove());
}
