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
    field.add(new Option("Choose an answer", ""));
    field.options[0].disabled = true;
    const choices = type === "BOOLEAN" ? ["Yes", "No"] : options;
    for (const choice of choices) field.add(new Option(choice, choice));
    if (other) field.add(new Option(other, other));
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
    if (value && value !== other) picker.value = value;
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
    toggle.checked = value === other;
    label.append(toggle, " " + other);
    group.append(label);
  }
  field.value = toggle?.checked ? "" : value;
  if (!select && options.length) {
    const suggestions = document.createElement("div");
    suggestions.className = "answer-suggestions settings-note";
    suggestions.append("Suggestions");
    for (const option of options) {
      const button = document.createElement("button");
      button.type = "button";
      button.className = "secondary-action";
      button.textContent = option;
      button.onclick = () => { fill(option); field.focus(); };
      suggestions.append(button);
    }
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
    for (const control of group.querySelectorAll("button, input[type=color]")) {
      control.disabled = field.disabled;
    }
    requireComment(comment, !skipped && (select ? field.value === other : Boolean(toggle?.checked)));
  }
  group.oninput = () => {
    disable(false);
    changed(read());
  };
  disable(false);
  return { group, field, disable, focus: () => (toggle?.checked ? toggle : field).focus() };
}

export function requireComment(comment, required) {
  const details = comment.closest("details");
  details.querySelector("summary").textContent = required
    ? "Comment (required)" : "Comment (optional)";
  comment.required = required;
  if (required) details.open = true;
  comment.oninvalid = () => { details.open = true; };
  comment.setCustomValidity(required && !comment.value.trim() ? "Explain your answer." : "");
}

for (const source of document.querySelectorAll("textarea[data-answer-type]")) {
  const options = [...source.parentElement.querySelectorAll("[data-option]")];
  const comment = source.form.elements.comment;
  const { field } = answerField(source, {
    type: source.dataset.answerType, options: options.map(item => item.textContent),
    other: source.dataset.other
  }, source.value, comment, value => {
    field.setCustomValidity(value.trim() ? "" : "Enter an answer.");
  });
  comment.oninput = () => requireComment(comment, comment.required);
  options.forEach(item => item.remove());
}
