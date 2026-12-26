import { disableFor } from "./button-state.js";
import { clearFieldError, showFieldError } from "./field-errors.js";

const pageSize = 50;

function titles(text) {
  return text.split(/\r\n?|\n/).map(line => line.trim()).filter(Boolean);
}

export function setupSubtasks(group) {
  const source = group.querySelector("#subtasks");
  const editor = group.querySelector("[data-subtask-editor]");
  const add = editor.querySelector("[data-add-subtask]");
  const range = editor.querySelector("[data-range]");
  const error = editor.querySelector("#subtask-error");
  const list = editor.querySelector(".subtask-list");
  const template = editor.querySelector("template");
  const description = document.getElementById("ticket-description");
  let names = titles(source.value);
  let first = 0;
  let invalid;

  function clearError() {
    clearFieldError(add);
    if (invalid) clearFieldError(invalid);
    invalid = null;
  }

  function showError(field, message) {
    clearError();
    invalid = field;
    showFieldError(field, message, error);
    field.focus();
  }

  function show(index, selector = "input") {
    render(index);
    const row = list.children[index - first];
    if (!row) return add.focus();
    row.open = selector !== "summary";
    const control = row.querySelector(selector);
    (control.disabled ? row.querySelector("input") : control).focus();
  }

  function move(index, step) {
    const to = index + step;
    [names[index], names[to]] = [names[to], names[index]];
    show(to, step < 0 ? "[data-up]" : "[data-down]");
  }

  function createRow(name, index) {
    const row = template.content.firstElementChild.cloneNode(true);
    const heading = row.querySelector(".subtask-heading");
    const input = row.querySelector("input");
    const up = row.querySelector("[data-up]");
    const down = row.querySelector("[data-down]");
    function updateHeading() {
      heading.textContent = (index + 1) + ". " + (input.value.trim() || "New subtask");
    }
    input.value = name;
    input.setAttribute("aria-label", "Subtask " + (index + 1) + " title");
    updateHeading();
    input.addEventListener("input", () => {
      names[index] = input.value;
      updateHeading();
      if (input.value.trim()) clearError();
    });
    input.addEventListener("paste", event => {
      const text = event.clipboardData.getData("text/plain");
      if (!/[\r\n]/.test(text)) return;
      event.preventDefault();
      const pasted = titles(text);
      if (!pasted.length) return;
      const replace = !input.value.trim()
        || (input.selectionStart === 0 && input.selectionEnd === input.value.length);
      const start = replace ? index : index + 1;
      names = names.slice(0, start).concat(pasted, names.slice(index + 1));
      clearError();
      show(start);
    });
    disableFor(up, index === 0 && "This is the first subtask.");
    disableFor(down, index === names.length - 1 && "This is the last subtask.");
    up.addEventListener("click", () => move(index, -1));
    down.addEventListener("click", () => move(index, 1));
    row.querySelector("[data-remove]").addEventListener("click", () => {
      names.splice(index, 1);
      clearError();
      show(Math.min(index, names.length - 1), "summary");
    });
    return row;
  }

  function render(index) {
    first = Math.floor(Math.max(0, index) / pageSize) * pageSize;
    const end = Math.min(first + pageSize, names.length);
    range.textContent = names.length
      ? "Items " + (first + 1) + " to " + end + " of " + names.length : "No subtasks yet";
    for (const button of editor.querySelectorAll("[data-page]")) {
      button.hidden = names.length <= pageSize;
      disableFor(button, ["first", "previous"].includes(button.dataset.page)
        ? first === 0 && "Already on the first page."
        : end === names.length && "Already on the last page.");
    }
    list.replaceChildren(...names.slice(first, end).map((name, i) => createRow(name, first + i)));
    list.scrollTop = 0;
  }

  for (const button of editor.querySelectorAll("[data-page]")) {
    button.addEventListener("click", () => {
      const pages = { first: 0, previous: first - pageSize, next: first + pageSize,
        last: names.length - 1 };
      show(pages[button.dataset.page], "summary");
    });
  }
  add.addEventListener("click", () => {
    clearError();
    names.push("");
    show(names.length - 1);
  });

  // Submit a single field even when only one page of a large plan is mounted.
  source.form.addEventListener("reset", event => queueMicrotask(() => {
    if (event.defaultPrevented) return;
    clearError();
    names = titles(source.value);
    render(0);
  }));
  source.form.addEventListener("formdata", ({ formData }) => {
    if (!source.disabled) formData.set(source.name, names.join("\n"));
  });
  source.form.addEventListener("submit", event => {
    if (group.hidden || event.defaultPrevented) return;
    const blank = names.findIndex(name => !name.trim());
    if (description.value.trim() && names.length && blank < 0) return;
    event.preventDefault();
    if (!description.value.trim()) {
      if (description.hidden) description.closest("[data-markdown-editor]")
        .querySelector("[data-markdown-toggle]").click();
      showError(description, "Enter shared instructions in Description.");
    } else if (!names.length) {
      showError(add, "Add at least one subtask.");
    } else {
      show(blank);
      showError(list.children[blank - first].querySelector("input"), "Enter a title or remove this row.");
    }
  });
  description.addEventListener("input", () => {
    if (invalid === description && description.value.trim()) clearError();
  });
  render(0);
  source.hidden = true;
  editor.hidden = false;
}
