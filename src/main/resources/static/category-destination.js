import { clearFieldError } from "./field-errors.js";
import { renderAdaptiveChoice } from "./single-choice.js";

// The free-text destination is a real alternative to the existing categories.
// Only the selected radio contributes a value, including a newly typed name.
export function moveDestination(input) {
  const options = [...input.list.options];
  if (!options.length || options.length >= 6) return input;
  const label = input.labels[0];
  label.id ||= input.id + "-label";
  const select = document.createElement("select");
  select.name = input.name;
  select.required = input.required;
  select.setAttribute("aria-labelledby", label.id);
  if (input.hasAttribute("aria-describedby")) {
    select.setAttribute("aria-describedby", input.getAttribute("aria-describedby"));
  }
  const prompt = new Option("", "", !input.value, !input.value);
  prompt.dataset.prompt = "";
  select.add(prompt);
  let custom = Boolean(input.value);
  for (const option of options) {
    const selected = option.value === input.value;
    if (selected) custom = false;
    select.add(new Option(option.value, option.value, selected, selected));
  }
  select.add(new Option("New category", "", custom, custom));
  input.before(select);
  const group = renderAdaptiveChoice(select);
  const other = group.elements[group.elements.length - 1];
  input.removeAttribute("list");
  input.removeAttribute("name");
  input.setAttribute("aria-label", "New category name");
  input.placeholder = "New category name";
  if (!custom) input.defaultValue = input.value = "";
  function update() {
    input.hidden = input.disabled = !other.checked;
    other.value = input.value;
    clearFieldError(input);
  }
  group.addEventListener("change", update);
  input.addEventListener("input", update);
  input.form?.addEventListener("reset", () => queueMicrotask(update));
  update();
  return group;
}
