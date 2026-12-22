import { beginRequest } from "./request-progress.js";

export function lessonPicker(panel) {
  const picker = panel.querySelector("#instruction-lessons");
  const search = picker.querySelector("input");
  const options = picker.querySelector(".instruction-options");
  const count = picker.querySelector("[data-count]");
  const status = picker.querySelector("[role=status]");
  let loaded = false;

  function selection() {
    const checked = options.querySelectorAll("input:checked");
    return Object.fromEntries(Array.from(checked, box => [box.value, box.dataset.revision]));
  }

  function filter() {
    const query = search.value.trim().toLocaleLowerCase();
    for (const row of options.children) {
      row.hidden = !row.textContent.toLocaleLowerCase().includes(query);
    }
    status.textContent = options.querySelector("label:not([hidden])") ? "" : "No matching Lessons.";
  }

  function option(lesson) {
    const label = document.createElement("label");
    const box = document.createElement("input");
    box.type = "checkbox";
    box.value = lesson.id;
    box.dataset.revision = lesson.revision;
    const text = document.createElement("span");
    const category = document.createElement("small");
    category.textContent = lesson.categories.join(", ");
    text.append(lesson.summary, category);
    label.append(box, text);
    return label;
  }

  async function load() {
    if (loaded || !picker.open) return;
    loaded = true;
    status.textContent = "Loading Lessons…";
    const finish = beginRequest();
    try {
      const response = await fetch(panel.dataset.url + "/lessons",
        { cache: "no-store", redirect: "error", signal: AbortSignal.timeout(10000) });
      if (!response.ok) throw new Error();
      const lessons = await response.json();
      options.replaceChildren(...lessons.map(option));
      search.hidden = !lessons.length;
      status.textContent = lessons.length ? "" : "No Lessons available.";
    } catch {
      loaded = false;
      status.textContent = "Lessons unavailable. Reopen this list to retry or continue without them.";
    } finally {
      finish();
    }
  }

  function reset() {
    picker.open = false;
    loaded = false;
    search.value = "";
    search.hidden = true;
    options.replaceChildren();
    count.textContent = "(optional)";
  }

  search.addEventListener("keydown", event => {
    if (event.key === "Enter") event.preventDefault();
  });
  search.addEventListener("input", filter);
  picker.addEventListener("toggle", load);
  options.addEventListener("change", () => {
    const size = Object.keys(selection()).length;
    count.textContent = size ? "(" + size + " selected)" : "(optional)";
  });
  return { selection, reset };
}
