import { renderSegments } from "./single-choice.js";

const segments = {
  Category: document.getElementById("category"),
  Harness: document.getElementById("harness"),
  Model: document.getElementById("model"),
  Effort: document.getElementById("effort"),
  "Work type": document.getElementById("work")
};

export const dimensions = Object.keys(segments);
export const pretty = value => /^[A-Z_]+$/.test(value)
    ? value.replaceAll("_", " ").toLowerCase().replace(/^./, c => c.toUpperCase()) : value;

function buttons(group, name, values, chosen) {
  const current = [...group.querySelectorAll("input")];
  if (current.length === values.length && current.every((input, i) =>
      input.value === values[i] && input.checked === (chosen === input.value))) {
    return;
  }
  const options = values.map(value => {
    const text = ["Effort", "Work type"].includes(name) ? pretty(value) : value;
    return new Option(text || "All", value, value === "", chosen === value);
  });
  renderSegments(group, name, options);
}

export function filters(choices, selection) {
  for (const name of dimensions) {
    const chosen = selection.get(name) || "";
    const values = new Set(choices[name]);
    if (chosen) values.add(chosen);
    buttons(segments[name], name, ["", ...values], chosen);
  }
}
