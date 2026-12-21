import { button, element } from "./investigation-review.js";

export function investigationExpertise(row) {
  const select = row.querySelector("select");
  const list = row.querySelector("ul");
  const hint = row.querySelector("#expertise-hint");
  const key = "investigation-expertise:" + location.pathname;
  let saved;
  let selected = new Set();

  function matches(names) {
    return selected.size === names.length && names.every(name => selected.has(name));
  }

  function render() {
    const dirty = !matches(saved);
    try {
      if (dirty) sessionStorage.setItem(key, JSON.stringify({ saved, names: [...selected] }));
      else sessionStorage.removeItem(key);
    } catch { /* The accepted selection still lives with the investigation. */ }
    select.value = "";
    for (const option of select.options) option.disabled = selected.has(option.value);
    select.disabled = !Array.from(select.options).some(option => option.value && !option.disabled);
    list.replaceChildren();
    list.hidden = !selected.size;
    for (const name of selected) {
      const chip = element("li", "", "ticket-category-chip");
      const remove = button("×", () => {
        selected.delete(name);
        render();
        select.focus();
      });
      remove.setAttribute("aria-label", "Remove " + name);
      const field = document.createElement("input");
      field.type = "hidden";
      field.name = "categories";
      field.value = name;
      chip.append(element("span", name), field, remove);
      list.append(chip);
    }
    hint.textContent = dirty ? (selected.size ? "Applies on send" : "General on next send")
      : selected.size ? "" : "General investigation";
    hint.hidden = !hint.textContent;
    row.hidden = select.options.length === 1 && !selected.size && !dirty;
  }

  select.onchange = () => {
    if (select.value) selected.add(select.value);
    render();
    if (select.disabled) list.lastChild?.querySelector("button").focus();
  };

  // Keep an unsent choice across reconnects and reloads, including an explicit clear.
  return function update(names = []) {
    if (!saved) {
      selected = new Set(names);
      try {
        const draft = JSON.parse(sessionStorage.getItem(key));
        if (draft && matches(draft.saved) && draft.names.every(name => typeof name === "string")) {
          selected = new Set(draft.names);
        }
      } catch { /* Ignore unavailable or obsolete draft data. */ }
    } else {
      if (saved.length === names.length && saved.every((name, i) => name === names[i])) return;
      if (matches(saved)) selected = new Set(names);
    }
    saved = names;
    render();
  };
}
