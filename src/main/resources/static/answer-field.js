// Keep the original textarea for free text, including attachment insertion and shortcuts.
export function answerField(source, { type, options }, value) {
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
  if (select) {
    field.add(new Option("Choose an answer", ""));
    field.options[0].disabled = true;
    const choices = type === "BOOLEAN" ? ["Yes", "No"] : options;
    for (const choice of choices) field.add(new Option(choice, choice));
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
    if (value) picker.value = value;
    picker.oninput = () => fill(picker.value);
    field.addEventListener("input", () => {
      if (field.validity.valid) picker.value = field.value;
    });
    group.append(picker);
  }
  field.value = value;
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
  return field;
}

for (const source of document.querySelectorAll("textarea[data-answer-type]")) {
  const options = [...source.parentElement.querySelectorAll("[data-option]")];
  const field = answerField(source, {
    type: source.dataset.answerType, options: options.map(item => item.textContent)
  }, source.value);
  options.forEach(item => item.remove());
  field.addEventListener("input", () => {
    field.setCustomValidity(field.value.trim() ? "" : "Enter an answer.");
  });
}
