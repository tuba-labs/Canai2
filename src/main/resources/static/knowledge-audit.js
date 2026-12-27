import { clearSubmission } from "./form-errors.js";
import { defaultKnowledgeSummary, summaryEditor } from "./knowledge-text.js";
import { choiceValue, renderAdaptiveChoice } from "./single-choice.js";

const audit = document.querySelector(".knowledge-audit");
const progress = audit?.querySelector("[data-progress]");
const filters = audit?.querySelector(".audit-filters");
const dialog = document.getElementById("audit-decision");

async function poll() {
  try {
    const response = await fetch(progress.dataset.progress, { cache: "no-store" });
    if (response.ok) {
      const state = await response.json();
      if (!state.running) {
        location.reload();
        return;
      }
      progress.querySelector("progress").value = state.completed;
      progress.querySelector("span").textContent =
        "Reviewed " + state.completed + " of " + state.total + " entries";
    }
  } catch {
    progress.querySelector("span").textContent = "Reconnecting to the audit…";
  }
  setTimeout(poll, 3000);
}

function bindFilters() {
  const rows = [...audit.querySelectorAll(".audit-row")];
  const search = filters.querySelector('input[type="search"]');
  const choices = [...filters.querySelectorAll('input[type="radio"]')];
  const key = "knowledge-audit-" + filters.dataset.report;
  const saved = new URLSearchParams(sessionStorage.getItem(key) || "");
  search.value = saved.get("q") || "";
  for (const choice of choices) {
    if (saved.get(choice.name) === choice.value) choice.checked = true;
  }

  function apply() {
    const query = search.value.trim().toLowerCase();
    const selected = choices.filter(choice => choice.checked && choice.value);
    let count = 0;
    for (const row of rows) {
      row.hidden = selected.some(choice => choice.value !== row.dataset[choice.name])
        || (query !== "" && !row.textContent.toLowerCase().includes(query));
      if (!row.hidden) count++;
    }
    audit.querySelector("[data-count]").textContent = count ? count + " of " + rows.length
      + " entries" : "No matching entries";
    const state = new URLSearchParams({ q: search.value });
    for (const choice of selected) state.set(choice.name, choice.value);
    sessionStorage.setItem(key, state);
  }
  filters.addEventListener("input", apply);
  filters.querySelector("[data-reset]").addEventListener("click", () => {
    search.value = "";
    for (const choice of choices) choice.checked = choice.defaultChecked;
    apply();
    search.focus();
  });
  apply();

  const closed = new Set();
  window.addEventListener("beforeprint", () => {
    for (const row of rows) {
      if (!row.hidden && !row.open) {
        closed.add(row);
        row.open = true;
      }
    }
  });
  window.addEventListener("afterprint", () => {
    for (const row of closed) row.open = false;
    closed.clear();
  });
  audit.querySelector("[data-print]").addEventListener("click", () => window.print());
}

function bindDecisions() {
  const form = dialog.querySelector("form");
  const fields = form.elements;
  const targets = new Map();
  for (const item of document.getElementById("audit-targets").content.children) {
    const summary = item.querySelector("span").textContent;
    const product = item.dataset.product === "true";
    const label = (product ? "Product" : "Lesson") + " · " + item.dataset.category + " · " + summary;
    targets.set(item.dataset.id, { ...item.dataset, summary, label, product,
      body: item.querySelector("pre").textContent });
  }
  const names = { KEEP: "Keep entry", DELETE: "Delete entry",
    MERGE: "Merge entries", REWRITE: "Save rewrite" };
  const rewriteActions = form.querySelector("[data-rewrite-actions]");
  const saveRewrite = rewriteActions.querySelector("button");
  saveRewrite.textContent = names.REWRITE;
  const mergeFields = form.querySelector("[data-merge-fields]");
  const select = fields.target;
  let destination = select;
  const editFields = form.querySelector("[data-edit-fields]");
  const confirm = form.querySelector("[data-confirm]");
  let row;
  let automaticSummary;
  let updateSummary;

  function updatePreview() {
    const length = [...fields.body.value].length;
    const item = targets.get(mergeFields.disabled ? fields.entry.value : choiceValue(destination));
    const limit = Number(dialog.dataset.limit);
    const fact = item?.product && (item.forceFact === "true" || length <= limit);
    const fallback = defaultKnowledgeSummary(fields.body.value);
    updateSummary(!!fact, fallback);
    if (!fact && automaticSummary) fields.summary.value = fallback;
    const format = item?.product ? (fact ? "Product fact" : "Product reference") : "Advisory Lesson";
    form.querySelector("output").textContent = length + " characters · " + format
      + (item?.product ? " · Fact limit " + limit : "");
  }

  function edit() {
    const merging = !mergeFields.disabled;
    const item = targets.get(merging ? choiceValue(destination) : fields.entry.value);
    fields.targetRevision.value = merging && item ? item.revision : "";
    form.querySelector("[data-target-body]").textContent = merging && item ? item.body : "";
    fields.confirmed.checked = false;
    automaticSummary = item?.product && item.summary === defaultKnowledgeSummary(item.body);
    fields.summary.readOnly = false;
    fields.summary.defaultValue = fields.summary.value = item?.summary || "";
    updateSummary = summaryEditor(fields.summary, item?.body || "");
    const suggested = row.querySelector("[data-replacement]")?.textContent;
    const useSuggestion = merging
      ? item?.id === row.dataset.merge && item?.changed === "false"
      : row.dataset.action === "REWRITE";
    fields.body.value = (useSuggestion && suggested) || item?.body || "";
    updatePreview();
  }

  audit.addEventListener("click", event => {
    const button = event.target.closest("[data-choice]");
    if (!button) return;
    row = button.closest(".audit-row");
    const action = button.dataset.choice;
    const merging = action === "MERGE";
    const removing = merging || action === "DELETE";
    clearSubmission(form);
    fields.entry.value = row.dataset.entry;
    fields.namedItem("action").value = action;
    const original = targets.get(row.dataset.entry);
    dialog.querySelector("h2").textContent = names[action];
    rewriteActions.hidden = saveRewrite.disabled = action !== "REWRITE";
    form.querySelector("[data-decision]").textContent = names[action];
    form.querySelector("[data-title]").textContent = original.summary;
    form.querySelector("[data-source]").textContent = original.body;
    mergeFields.hidden = mergeFields.disabled = !merging;
    editFields.hidden = editFields.disabled = !(merging || action === "REWRITE");
    confirm.hidden = fields.confirmed.disabled = !removing;
    confirm.querySelector("span").textContent = merging
      ? "Save this text on the destination and remove the original entry."
      : "Remove this entry from the catalog.";
    dialog.dataset.action = action;
    const prompt = new Option("Choose a destination", "", true, true);
    prompt.dataset.prompt = "";
    select.replaceChildren(prompt);
    if (merging) {
      const candidates = [...targets.values()].filter(t => t.id !== row.dataset.entry);
      candidates.sort((a, b) => a.label.localeCompare(b.label));
      for (const item of candidates) select.add(new Option(item.label, item.id));
      if (targets.has(row.dataset.merge)) select.value = row.dataset.merge;
      destination = renderAdaptiveChoice(select, destination, candidates.length, select.value);
    }
    edit();
    const focus = dialog.querySelector(removing ? "[data-cancel]" : "h2");
    dialog.showModal();
    focus.focus();
  });
  mergeFields.addEventListener("change", edit);
  fields.summary.addEventListener("input", () => { automaticSummary = false; });
  fields.body.addEventListener("input", updatePreview);
  dialog.querySelector("[data-cancel]").addEventListener("click", () => dialog.close());
}

if (progress) setTimeout(poll, 1500);
if (filters) bindFilters();
if (dialog) bindDecisions();
