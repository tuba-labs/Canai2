import { beginRequest } from "./request-progress.js";

export function bindEntryFilter(form, bindEditors) {
  const search = form.elements.text;
  const clear = form.querySelector("a");
  const status = form.querySelector("[role=status]");
  let timer;
  let request;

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
    form.querySelector('[value=""][type=radio]').checked = true;
    search.focus();
    refresh();
  });

  async function refresh() {
    cancel();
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
        return;
      }
      showResults(page);
      history.replaceState(null, "", url);
    } catch {
      if (signal.aborted) return;
      form.reset();
      status.textContent = "Could not update entries. Try again.";
    } finally {
      finish();
    }
  }

  function showResults(page) {
    const filter = page.querySelector(".entry-filter");
    const categories = form.querySelector(".entry-categories");
    const focused = categories.contains(document.activeElement);
    categories.replaceWith(filter.querySelector(".entry-categories"));
    if (focused) form.querySelector(":checked").focus({ preventScroll: true });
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
  if (editor.inert || document.querySelector(".modal-progress:modal")) return false;
  if (editor.querySelector("[data-fact-suggestion]:not([hidden])")) {
    return confirm("Discard the suggestion and any unsaved entry changes to update the results?");
  }
  const changed = [...editor.querySelectorAll("input[type=text], textarea")]
      .some(field => field.value !== field.defaultValue);
  return !changed || confirm("Discard unsaved entry changes and update the results?");
}
