const form = document.getElementById("selection");
const segments = {
  Category: document.getElementById("category"),
  Effort: document.getElementById("effort"),
  "Work type": document.getElementById("work")
};

export const dimensions = ["Category", "Harness", "Model", "Effort", "Work type"];
export const pretty = value => /^[A-Z_]+$/.test(value)
    ? value.replaceAll("_", " ").toLowerCase().replace(/^./, c => c.toUpperCase()) : value;

function buttons(group, name, values, chosen) {
  const current = [...group.querySelectorAll("input")];
  if (current.length === values.length && current.every((input, i) => input.value === values[i])) {
    return;
  }
  const focused = group.contains(document.activeElement);
  group.replaceChildren();
  for (const value of values) {
    const label = document.createElement("label");
    const radio = document.createElement("input");
    radio.type = "radio";
    radio.name = name;
    radio.value = value;
    radio.checked = chosen === value;
    label.append(radio, value ? (name === "Category" ? value : pretty(value)) : "All");
    group.append(label);
  }
  if (focused) group.querySelector(":checked").focus();
}

export function filters(choices, selection) {
  for (const name of dimensions) {
    const chosen = selection.get(name) || "";
    const values = new Set(choices[name]);
    if (chosen) values.add(chosen);
    if (segments[name]) {
      buttons(segments[name], name, ["", ...values], chosen);
    } else {
      const select = form.elements.namedItem(name);
      select.replaceChildren(new Option("All", ""));
      for (const value of values) select.add(new Option(value, value));
      select.value = chosen;
    }
  }
}
