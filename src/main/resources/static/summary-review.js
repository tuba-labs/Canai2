import { openDialog } from "./dialogs.js";
import { beginModal } from "./modal-progress.js";
import { rewriteProgress } from "./proposal-rewrite.js";
import { mutate } from "./restart.js";
import { renderReview } from "./summary-comparisons.js";

const opener = document.querySelector("#shorten-summaries");
const editor = () => document.querySelector("#knowledge-editor");
const label = entry => (entry.kind === "LESSON" ? "Lesson" : "Product") + " · "
  + entry.category + " · " + entry.summary;

async function post(path, body) {
  const response = await mutate(opener.dataset.url + path, {
    method: "POST", headers: { "Content-Type": "application/json", "X-Canai-Token": opener.dataset.token },
    body: JSON.stringify(body), localProgress: true
  }, path === "/suggest");
  const data = await response.json().catch(() => null);
  if (!response.ok || !data) {
    const message = response.status === 409 ? "Check that Knowledge is enabled and reopen the review."
      : "Could not complete this request. Try again.";
    throw new Error(data?.error || message);
  }
  return data;
}

opener.hidden = false;
opener.onclick = async () => {
  if (document.querySelector("#summary-review")) return;
  const dialog = document.querySelector("#summary-template").content.firstElementChild.cloneNode(true);
  document.body.append(dialog);
  const find = selector => dialog.querySelector(selector);
  const cancel = find("#cancel-summaries");
  const generate = find("#generate-summaries");
  const retry = find("#retry-summaries");
  const apply = find("#apply-summaries");
  const error = find("#summary-error");
  const results = find("#summary-results");
  const status = find("#summary-status");
  const heading = find("h2");
  let rows = [];
  let busy = false;
  let finished = false;
  let reload = false;
  dialog.onclose = () => {
    dialog.remove();
    if (reload) location.reload();
  };
  cancel.onclick = find(".proposal-close").onclick = () => {
    if (!busy) dialog.close();
  };
  openDialog(dialog, { opener, focus: "heading" });

  const loading = beginModal("Finding saved entries…", heading);
  try {
    const selected = chooseScope(find, await post(""), generate);
    generate.onclick = () => {
      if (busy || rows.length || generate.disabled) return;
      rows = selected().map(entry => ({ entry }));
      generate.hidden = find("#summary-options").hidden = true;
      heading.textContent = "Review summaries";
      suggest(rows, generate);
    };
  } catch (failure) {
    error.hidden = false;
    error.textContent = failure.message;
    find("#summary-options").hidden = generate.hidden = true;
  } finally {
    loading.finish();
    (error.hidden ? find("#summary-scope") : cancel).focus();
  }

  const accepted = () => rows.filter(row => row.decision === "Accept");
  retry.onclick = () => suggest(rows.filter(row => row.failure), retry);

  async function suggest(items, trigger) {
    if (busy || finished || !items.length) return;
    busy = true;
    const progress = rewriteProgress(trigger, items.length, true);
    try {
      for (const [index, row] of items.entries()) {
        if (progress.stopped()) {
          row.failure = "Stopped before generating a suggestion.";
          continue;
        }
        progress.update(index * 100 / items.length,
          "Shortening summary " + (index + 1) + " of " + items.length);
        try {
          const reply = await post("/suggest", row.entry);
          if (!reply.summary?.trim()) throw new Error("No valid suggestion. Try again.");
          row.suggestion = reply.summary;
          row.failure = "";
        } catch (failure) {
          row.failure = failure.message;
        }
      }
    } finally {
      busy = false;
      progress.finish();
    }
    results.hidden = false;
    retry.hidden = !rows.some(row => row.failure);
    renderReview(find, rows, refresh);
    refresh();
    heading.focus();
  }

  function refresh() {
    const count = accepted().length;
    const failed = rows.filter(row => row.failure).length;
    const unchanged = rows.filter(row => row.suggestion === row.entry.summary).length;
    status.textContent = rows.length + (rows.length === 1 ? " entry" : " entries")
      + " · " + count + " accepted" + (failed ? " · " + failed + " failed" : "")
      + (unchanged ? " · " + unchanged + " unchanged" : "");
    apply.hidden = false;
    apply.disabled = count === 0;
    apply.textContent = count ? "Apply accepted (" + count + ")" : "Apply accepted";
  }

  apply.onclick = async () => {
    const changes = accepted();
    if (busy || finished || !changes.length) return;
    busy = true;
    apply.disabled = true;
    const saving = beginModal("Applying summaries…", heading);
    try {
      const decisions = changes.map(row => ({ entry: row.entry, accepted: true, summary: row.suggestion }));
      const saved = await post("/apply", decisions);
      if (!Array.isArray(saved) || saved.length !== changes.length) throw new Error();
      const count = saved.filter(item => item.changed).length;
      const links = new Map();
      for (const link of document.querySelectorAll(".knowledge-list a")) {
        const params = new URL(link.href).searchParams;
        links.set(params.get("entry") || params.get("lesson"), link);
      }
      saved.forEach((item, i) => {
        const row = changes[i];
        row.saveError = item.error;
        row.saved = item.changed;
        if (item.changed) {
          const link = links.get(row.entry.id);
          if (link) link.textContent = row.suggestion;
          updateEditor(row, item.revision);
        }
      });
      reload = count > 0 && !!document.querySelector("#knowledge-reader");
      status.textContent = count + " saved · " + (changes.length - count) + " skipped";
    } catch {
      status.textContent = "Save unconfirmed";
      for (const row of changes) row.saveError = "Unconfirmed";
      error.hidden = false;
      error.textContent = "Check the saved entries before trying again.";
    } finally {
      saving.finish();
      finished = true;
      busy = false;
      apply.hidden = retry.hidden = find("#summary-warning").hidden = true;
      find("footer span").hidden = true;
      cancel.textContent = "Close";
      renderReview(find, rows);
      heading.focus();
    }
  };
};

function chooseScope(find, { categories, entries }, generate) {
  const scope = find("#summary-scope");
  const category = find("#summary-category");
  const entry = find("#summary-entry");
  const saved = editor()?.dataset.entryId;
  const active = document.querySelector('#knowledge-reader button[aria-current]:not([value=""]) span')?.textContent;
  const filter = document.querySelector(".knowledge-filter")?.elements.category.value;
  const names = new Set([...categories, ...entries.map(row => row.category)]);
  for (const name of names) category.add(new Option(name, name));
  for (const row of entries) entry.add(new Option(label(row), row.id));
  if (saved) {
    scope.value = "entry";
    if (!entries.some(row => row.id === saved)) entry.add(new Option("Current entry is ineligible or missing", saved));
    entry.value = saved;
  } else if (names.has(filter || active)) {
    scope.value = "category";
  }
  if (names.has(filter || active)) category.value = filter || active;

  function selected() {
    if (scope.value === "entry") return entries.filter(row => row.id === entry.value);
    if (scope.value === "category") return entries.filter(row => row.category === category.value);
    return entries;
  }
  function refresh() {
    category.parentElement.hidden = scope.value !== "category";
    entry.parentElement.hidden = scope.value !== "entry";
    const items = selected();
    find("#summary-count").textContent = items.length + (items.length === 1 ? " eligible entry" : " eligible entries")
      + (scope.value === "entry" && items.length ? " · " + label(items[0]) : "");
    generate.disabled = !items.length;
  }
  scope.onchange = category.onchange = entry.onchange = refresh;
  refresh();
  return selected;
}

// Rebase only the matching editor. Leave typed text, attachments and other fields in place.
function updateEditor({ entry, suggestion }, revision) {
  const form = editor();
  if (form?.dataset.entryId !== entry.id || form.elements.revision.value !== entry.revision) return;
  const field = form.elements.summary;
  const draft = field.value;
  field.defaultValue = suggestion;
  field.value = draft === entry.summary ? suggestion : draft;
  field.dispatchEvent(new Event("input", { bubbles: true }));
  form.elements.revision.value = revision;
  const deletion = document.querySelector("#entry-delete, #lesson-delete");
  if (deletion) {
    deletion.elements.revision.value = revision;
    deletion.elements.confirm.checked = false;
    deletion.querySelector("span span").textContent = suggestion;
  }
}
