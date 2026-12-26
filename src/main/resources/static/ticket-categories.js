import { disableFor } from "./button-state.js";
import { clearFieldError, revealError, showFieldError } from "./field-errors.js";
import { mutate } from "./restart.js";
const picker = document.querySelector("[data-ticket-category-picker]");
export const ticketCategories = picker ? setupPicker(picker) : null;

function setupPicker(picker) {
  const input = picker.querySelector("#ticket-category");
  const add = picker.querySelector("[data-add-category]");
  const list = picker.querySelector("[data-ticket-category-list]");
  const chip = picker.querySelector("[data-ticket-category-option]");
  const suggestions = picker.querySelector("[role=listbox]");
  const catalog = picker.querySelector("[data-category-catalog]");
  const error = picker.querySelector("#ticket-category-error");
  const status = picker.querySelector("[data-ticket-category-status]");
  const form = picker.closest("form");
  const selected = new Set(Array.from(list.querySelectorAll("input"), field => field.value));
  const available = new Set(catalog
    ? Array.from(catalog.content.querySelectorAll("option"), option => option.value) : []);
  const pending = new Set();
  let active = -1;
  let saving = false;

  function showError(message) {
    clearFieldError(input);
    if (message) {
      showFieldError(input, message, error);
    } else {
      error.textContent = "";
    }
  }

  function highlight(index) {
    suggestions.children[active]?.setAttribute("aria-selected", "false");
    active = index;
    const option = suggestions.children[active];
    if (option) {
      option.setAttribute("aria-selected", "true");
      input.setAttribute("aria-activedescendant", option.id);
      option.scrollIntoView({ block: "nearest" });
    } else {
      input.removeAttribute("aria-activedescendant");
    }
  }

  function suggest(query) {
    const matching = query ? Array.from(available)
      .filter(name => !selected.has(name) && name.toLowerCase().includes(query)).slice(0, 8) : [];
    highlight(-1);
    suggestions.replaceChildren(...matching.map((name, index) => {
      const item = document.createElement("li");
      item.id = "ticket-category-suggestion-" + index;
      item.setAttribute("role", "option");
      item.setAttribute("aria-selected", "false");
      item.textContent = name;
      return item;
    }));
    suggestions.hidden = matching.length === 0;
    input.setAttribute("aria-expanded", String(!suggestions.hidden));
  }

  function select(name) {
    if (selected.has(name)) {
      status.textContent = name + " is already selected.";
      return;
    }
    const row = chip.content.cloneNode(true);
    row.querySelector("input").value = name;
    row.querySelector("[data-category-name]").textContent = name;
    row.querySelector("button").setAttribute("aria-label", "Remove " + name);
    list.append(row);
    list.hidden = false;
    selected.add(name);
    status.textContent = "Added " + name + ".";
  }

  function removeChip(row) {
    if (input) showError("");
    const name = row.querySelector("input").value;
    selected.delete(name);
    pending.delete(name);
    row.remove();
    list.hidden = selected.size === 0;
  }

  async function createCategory(name) {
    const response = await mutate(picker.dataset.categoryUrl, {
      method: "POST", progress: "Adding category…", trigger: input,
      headers: { Accept: "text/plain" },
      body: new URLSearchParams({ name, ticketToken: form.elements.ticketToken.value })
    });
    if (!response.headers.get("Content-Type")?.startsWith("text/plain")) {
      throw new Error("Could not add the category. Try again.");
    }
    const canonical = await response.text();
    if (!response.ok) throw new Error(canonical);
    available.add(canonical);
    return canonical;
  }

  async function addCategory(name) {
    if (saving || !name.trim()) return;
    suggest("");
    showError("");
    status.textContent = "Adding category…";
    saving = true;
    input.readOnly = true;
    disableFor(add, "Adding the category…");
    try {
      const canonical = await createCategory(name);
      status.textContent = "";
      pending.delete(canonical);
      select(canonical);
      input.value = "";
    } catch (failure) {
      status.textContent = "";
      showError(failure.message);
    } finally {
      saving = false;
      input.readOnly = false;
      updateAdd();
      if (input.hasAttribute("aria-invalid")) revealError(input);
    }
  }

  list.addEventListener("click", event => {
    const remove = event.target.closest("[data-remove-category]");
    if (!remove) return;
    const row = remove.closest("li");
    const name = row.querySelector("input").value;
    const next = (row.nextElementSibling || row.previousElementSibling)?.querySelector("button");
    removeChip(row);
    status.textContent = "Removed " + name + ".";
    (next || input)?.focus();
  });

  function updateAdd() {
    disableFor(add, !input.value.trim() && "Enter a category name first.");
  }

  if (input) {
    input.disabled = false;
    updateAdd();
    input.addEventListener("input", () => {
      showError("");
      status.textContent = "";
      updateAdd();
      suggest(input.value.trim().toLowerCase());
    });
    input.addEventListener("blur", () => suggest(""));
    input.addEventListener("keydown", event => {
      if (event.isComposing) return;
      if (event.key === "Enter") {
        event.preventDefault();
        addCategory(suggestions.children[active]?.textContent ?? input.value);
      } else if (!suggestions.hidden && event.key === "Escape") {
        event.preventDefault();
        suggest("");
      } else if (!suggestions.hidden && ["ArrowDown", "ArrowUp"].includes(event.key)) {
        event.preventDefault();
        const count = suggestions.children.length;
        const next = event.key === "ArrowDown" ? (active + 1) % count
          : (active <= 0 ? count - 1 : active - 1);
        highlight(next);
      }
    });
    suggestions.addEventListener("pointerdown", event => event.preventDefault());
    suggestions.addEventListener("click", event => {
      const option = event.target.closest("[role=option]");
      if (option) addCategory(option.textContent);
    });
    add.addEventListener("click", () => {
      input.focus();
      addCategory(input.value);
    });
    form.addEventListener("submit", async event => {
      if (saving) {
        event.preventDefault();
        return;
      }
      if (!pending.size || event.defaultPrevented) return;
      event.preventDefault();
      saving = true;
      form.inert = true;
      try {
        for (const name of pending) {
          const canonical = await createCategory(name);
          pending.delete(name);
          if (canonical !== name) {
            const chip = Array.from(list.children).find(row => row.querySelector("input").value === name);
            removeChip(chip);
            select(canonical);
          }
        }
      } catch (failure) {
        showError(failure.message);
        return;
      } finally {
        saving = false;
        form.inert = false;
        if (input.hasAttribute("aria-invalid")) revealError(input);
      }
      form.requestSubmit(event.submitter ?? undefined);
    });
  }
  return {
    editable: !!input,
    busy: () => saving,
    replace(names) {
      for (const row of Array.from(list.children)) removeChip(row);
      for (const name of names) {
        const canonical = Array.from(available)
          .find(item => item.toLowerCase() === name.toLowerCase());
        select(canonical ?? name);
        if (!canonical) pending.add(name);
      }
      status.textContent = "";
    }
  };
}
