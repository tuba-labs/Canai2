import { choiceValue, renderSegments } from "./single-choice.js";

const controls = {
  Category: document.getElementById("category"),
  Harness: document.getElementById("harness"),
  Model: document.getElementById("model"),
  Effort: document.getElementById("effort"),
  "Work type": document.getElementById("work")
};

export const dimensions = Object.keys(controls);
export const pretty = value => /^[A-Z_]+$/.test(value)
    ? value.replaceAll("_", " ").toLowerCase().replace(/^./, c => c.toUpperCase()) : value;

function update(control, name, values, chosen) {
  const dropdown = control.matches("select");
  const current = [...control.querySelectorAll(dropdown ? "option" : "input")];
  if (choiceValue(control) === chosen && current.length === values.length
      && current.every((item, i) => item.value === values[i])) {
    return;
  }
  const options = values.map(value => {
    const text = ["Effort", "Work type"].includes(name) ? pretty(value) : value;
    return new Option(text || "All", value, value === "", chosen === value);
  });
  if (dropdown) control.replaceChildren(...options);
  else renderSegments(control, name, options);
}

export function filters(choices, selection) {
  for (const name of dimensions) {
    const chosen = selection.get(name) || "";
    const values = new Set(["", ...(choices[name] ?? [])]);
    if (chosen) values.add(chosen);
    update(controls[name], name, [...values], chosen);
  }
}
