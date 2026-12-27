import { beginRequest } from "./request-progress.js";
import { choiceValue, renderAdaptiveChoice } from "./single-choice.js";

export function bindEntryFilter(form, bindEditors) {
  const search = form.elements.text;
  const clear = form.querySelector("a");
  const status = form.querySelector("[role=status]");
  let timer;
  let request;

  // Don't offer creation in the previous category while a new selection loads.
  function syncCreation() {
    const category = form.elements.category.value;
    const link = document.getElementById("new-entry");
    if (link) link.hidden = new URL(link.href).searchParams.get("category") !== category;
    const draft = document.querySelector("#knowledge-editor[data-creating]");
    if (draft) draft.closest("fieldset").inert = draft.elements.category.value !== category;
  }

  function cancel() {
    clearTimeout(timer);
    request?.abort();
  }

  search.addEventListener("input", event => {
    cancel();
    if (!event.isComposing) timer = setTimeout(refresh, 250);
  });
  form.addEventListener("change", event => {
    if (event.target.name === "category") refresh();
  });
  form.addEventListener("submit", event => {
    event.preventDefault();
    refresh();
  });
  clear.addEventListener("click", event => {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    search.value = "";
    const all = form.querySelector('input[name="category"][value=""]');
    if (all) all.checked = true;
    else form.elements.category.value = "";
    search.focus();
    refresh();
  });

  async function refresh() {
    cancel();
    syncCreation();
    request = new AbortController();
    const { signal } = request;
    const url = new URL(form.action);
    for (const [name, value] of new FormData(form)) {
      if (value.trim()) url.searchParams.set(name, value.trim());
    }
    const finish = beginRequest();
    try {
      const response = await fetch(url, { signal, cache: "no-store" });
      if (!response.ok) throw new Error();
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      if (signal.aborted) return;
      if (!page.querySelector(".entry-filter")) throw new Error();
      if (!canReplaceEditor()) {
        form.reset();
        syncCreation();
        return;
      }
      showResults(page);
      history.replaceState(null, "", url);
    } catch {
      if (signal.aborted) return;
      form.reset();
      syncCreation();
      status.textContent = "Could not update entries. Try again.";
    } finally {
      finish();
    }
  }

  function showResults(page) {
    const filter = page.querySelector(".entry-filter");
    const categories = filter.querySelector("#knowledge-filter-category");
    renderAdaptiveChoice(categories, form.querySelector("#knowledge-filter-category"),
      undefined, choiceValue(categories));
    search.defaultValue = search.value;
    clear.hidden = filter.querySelector("a").hidden;
    status.textContent = filter.querySelector("[role=status]").textContent;
    document.querySelector(".settings-saved")?.remove();
    document.getElementById("knowledge-error")?.remove();
    for (const selector of [".knowledge-sections", ".read-only-knowledge"]) {
      document.querySelector(selector).replaceWith(page.querySelector(selector));
    }
    bindEditors();
  }
}

function canReplaceEditor() {
  const editor = document.querySelector("form.knowledge-editor");
  if (!editor) return true;
  // An earlier filter can finish while the editor is waiting for a rewrite.
  if (editor.inert || document.querySelector(".modal-progress:modal, #summary-review:modal")) return false;
  if (editor.querySelector("[data-fact-suggestion]:not([hidden])")) {
    return confirm("Discard the suggestion and any unsaved entry changes to update the results?");
  }
  const forceFact = editor.elements.forceFact;
  const changed = forceFact?.checked !== forceFact?.defaultChecked ||
    [...editor.querySelectorAll("input[type=text], textarea")]
      .some(field => field.value !== field.defaultValue);
  return !changed || confirm("Discard unsaved entry changes and update the results?");
}
