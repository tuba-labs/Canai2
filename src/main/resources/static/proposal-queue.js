import { disableFor } from "./button-state.js";
import { mutate } from "./restart.js";
import { openDialog } from "./dialogs.js";
import { showFieldError } from "./field-errors.js";
import { bindKnowledgeText } from "./knowledge-text.js";
import { bindProductDecisions, decisionNotice, productSource } from "./product-decisions.js";
import { rewriteSelection } from "./proposal-rewrite.js";
import { attachmentId } from "./ticket-attachments.js";

const queue = document.getElementById("proposal-queue");
if (queue) bindQueue(queue);

function bindQueue(queue) {
  const { base, token, disabled } = queue.dataset;
  const writable = disabled !== "true";
  const find = selector => queue.querySelector(selector);
  const search = document.getElementById("proposal-search");
  const categories = [...queue.querySelectorAll(".proposal-categories button")];
  const groups = [...queue.querySelectorAll(".proposal-table tbody")];
  // Thymeleaf omits empty data attributes on uncategorized legacy proposals.
  groups.forEach((group, index) => {
    group.dataset.category ??= "";
    categories[index + 1].dataset.category ??= "";
  });
  const toggle = find("#toggle-matching");
  const groupToggles = groups.map(group => ({
    category: group.dataset.category,
    box: group.querySelector(".toggle-group")
  }));
  const notice = find("#proposal-notice");
  const decisions = new Map();
  const undo = [];
  const rows = [...queue.querySelectorAll("tr[data-id]")].map(element => ({
    element, box: element.querySelector("input"), category: element.parentElement.dataset.category,
    original: element.querySelector(".proposal-text").textContent,
    individual: element.dataset.individual === "true",
    canLesson: element.dataset.canLesson === "true",
    id: element.dataset.id, revision: element.dataset.revision || "",
    missing: element.dataset.missing === "true", finish: element.dataset.finish === "true"
  }));
  let current = categories[0];
  let matches;
  let anchor;

  function filter() {
    const query = search.value.trim().toLowerCase();
    const category = current.dataset.category;
    anchor = null;
    matches = rows.filter(row => {
      const visible = (category === undefined || category === row.category)
        && row.original.toLowerCase().includes(query);
      row.element.hidden = !visible;
      if (!visible) row.box.checked = false;
      return visible;
    });
    const visible = new Set(matches.map(row => row.category));
    groups.forEach(group => {
      group.hidden = !visible.has(group.dataset.category);
      group.firstElementChild.hidden = category !== undefined;
    });
    find("#proposal-heading").textContent = category === undefined ? "All proposals"
      : current.firstElementChild.textContent;
    find("#match-count").textContent = matches.length + (matches.length === 1 ? " proposal" : " proposals");
    find("#proposal-empty").hidden = matches.length > 0;
    find(".proposal-table").hidden = !matches.length;
    selection();
  }

  function navigate(button) {
    current.removeAttribute("aria-current");
    current = button;
    current.setAttribute("aria-current", "true");
    current.scrollIntoView({ block: "nearest", container: "nearest" });
    filter();
    find(".proposal-review").scrollIntoView({ block: "nearest" });
  }

  categories.forEach(button => button.onclick = () => navigate(button));
  find("#next-category").onclick = () => {
    const available = categories.filter(button => !button.hidden && button.dataset.category !== undefined);
    navigate(available[(available.indexOf(current) + 1) % available.length]);
  };
  search.oninput = filter;

  const selectable = () => matches.filter(row => !row.individual);
  const selected = () => selectable().filter(row => row.box.checked);
  function updateToggle(box, items) {
    const count = items.filter(row => row.box.checked).length;
    box.disabled = !items.length;
    box.checked = count > 0 && count === items.length;
    box.indeterminate = count > 0 && count < items.length;
    return count;
  }

  function selection() {
    if (!writable) return;
    const available = selectable();
    const count = updateToggle(toggle, available);
    const byCategory = Map.groupBy(available, row => row.category);
    for (const { category, box } of groupToggles) {
      updateToggle(box, byCategory.get(category) ?? []);
    }
    find("#selection-count").textContent = count + " selected";
    for (const action of ["accept", "rewrite", "reject", "clear"]) {
      disableFor(find("#" + action + "-selection"), !count && "Select at least one proposal.");
    }
    const lesson = find("#lesson-selection");
    lesson.textContent = count > 1 ? "Accept as Lessons" : "Accept as Lesson";
    disableFor(lesson, !count ? "Select a new Product knowledge proposal."
      : selected().some(row => !row.canLesson)
        && "Select only new Product knowledge proposals. Review updates individually.");
    disableFor(find("#select-matching"), !available.length && "No matching proposals allow bulk review.");
    disableFor(find("#select-remaining"), !available.some(row => !decisions.has(row) && !row.finish)
      && "No matching proposals remain for bulk review.");
  }

  function select(predicate, category) {
    anchor = null;
    for (const row of selectable()) {
      if (category === undefined || row.category === category) row.box.checked = predicate(row);
    }
    selection();
  }

  for (const row of rows) {
    row.box.onclick = event => {
      if (event.shiftKey && anchor) {
        const start = matches.indexOf(anchor);
        const end = matches.indexOf(row);
        for (const item of matches.slice(Math.min(start, end), Math.max(start, end) + 1)) {
          if (!item.individual) item.box.checked = row.box.checked;
        }
      }
      anchor = row;
      selection();
    };
    row.element.querySelector(".proposal-investigate").onclick = () => {
      const decision = decisions.get(row);
      investigate(queue, row, decision?.edit, decision?.rewrite);
    };
    row.element.querySelector(".proposal-edit").onclick = event => {
      editProposal(find("#proposal-detail"), event.currentTarget, row, decisions.get(row),
        decision => stage([[row, decision]]), (action, trigger) =>
          decideIndividually(row, action, trigger), (source, split) => resolved(row, source, split));
    };
  }

  function resolved(row, source, split) {
    decisions.delete(row);
    if (split && !decisions.size) {
      location.assign(source.base);
      return;
    }
    for (let i = undo.length - 1; i >= 0; i--) {
      undo[i] = undo[i].filter(([item]) => item !== row);
      if (!undo[i].length) undo.splice(i, 1);
    }
    rows.splice(rows.indexOf(row), 1);
    row.element.remove();
    refreshCounts();
    totals();
    const message = decisionNotice(source, split);
    if (decisions.size) {
      const link = message.querySelector("a");
      link.target = "_blank";
      link.rel = "noopener";
      link.textContent += " in a new tab";
    }
    notice.replaceChildren(...message.childNodes);
    notice.tabIndex = -1;
    notice.focus();
  }

  async function decideIndividually(row, action, trigger) {
    const { revision, exchange, body } = trigger.form.elements;
    const data = new URLSearchParams({ action, revision: revision.value });
    if (body && action !== "REJECT") {
      data.set("exchange", exchange.value);
      data.set("body", body.value);
    }
    let result;
    try {
      const response = await mutate(base + "/" + row.id + "/decision", {
        method: "POST", trigger, progress: "Saving decision…",
        headers: { "X-Canai-Token": token },
        body: data
      });
      if (response.ok) result = await response.json();
    } catch {
      // An interrupted write may already have succeeded.
    }
    if (result?.applied && result.id === row.id) {
      trigger.closest("dialog").close();
      rows.splice(rows.indexOf(row), 1);
      row.element.remove();
      refreshCounts();
      notice.textContent = action === "REJECT" ? "Suggestion rejected."
        : action === "LESSON" ? "Accepted as a Lesson."
        : action === "REMOVE" ? "Entry removed." : "Entry saved.";
      notice.tabIndex = -1;
      notice.focus();
    } else {
      const message = result?.error || "Could not confirm this decision. Check History before retrying.";
      row.element.querySelector(".proposal-error").textContent = message;
      if (body && action !== "REJECT") {
        showFieldError(body, message);
        body.focus();
      } else {
        trigger.closest("dialog").close();
      }
    }
  }

  function render(row) {
    const decision = decisions.get(row);
    const state = row.element.querySelector(".proposal-state");
    const draft = row.element.querySelector(".proposal-draft");
    const edit = decision?.edit;
    state.dataset.action = decision?.action || "";
    state.textContent = { ACCEPT: "✓ Accept", LESSON: "✓ As Lesson", REJECT: "× Reject", REVIEW: "Review", REWRITE: "Rewrite" }
      [decision?.action] || (row.individual ? "Review individually" : row.finish ? "Finish saving" : row.missing ? "Missing entry" : "—");
    const changes = [];
    if (edit?.category) changes.push("Category → " + edit.category);
    if (edit && (edit.body !== row.original || row.revision)) {
      changes.push((edit.mode === "NEW" ? "Draft" : edit.mode) + " · " + edit.body);
    }
    draft.hidden = !changes.length;
    draft.textContent = changes.join("\n");
    row.element.querySelector(".proposal-error").textContent = decision?.error || "";
  }

  function totals() {
    const staged = [...decisions.values()];
    const lessons = staged.filter(item => item.action === "LESSON").length;
    const accepts = staged.filter(item => item.action === "ACCEPT").length + lessons;
    const rejects = staged.filter(item => item.action === "REJECT").length;
    const count = accepts + rejects;
    find("#decision-count").textContent = accepts + " to accept"
      + (lessons ? " (" + lessons + (lessons === 1 ? " as Lesson)" : " as Lessons)") : "")
      + " · " + rejects + " to reject"
      + (staged.length > count ? " · " + (staged.length - count) + " need review" : "");
    disableFor(find("#undo-decision"), !undo.length && "There are no decisions to undo.");
    const apply = find("#apply-decisions");
    disableFor(apply, !count && (staged.length
      ? "Review the outstanding decisions first." : "Mark proposals for acceptance or rejection first."));
    apply.textContent = count ? "Apply " + count + (count === 1 ? " decision" : " decisions") : "Apply decisions";
  }

  function update(changes) {
    for (const [row, value] of changes) {
      if (value) decisions.set(row, value);
      else decisions.delete(row);
      render(row);
    }
    notice.textContent = "";
    select(() => false);
    totals();
  }

  function stage(changes) {
    if (!writable || !changes.length) return;
    undo.push(changes.map(([row]) => [row, decisions.get(row)]));
    update(changes);
  }

  rows.forEach(render);
  filter();
  if (!writable) return;
  totals();
  for (const { category, box } of groupToggles) {
    box.onchange = () => select(() => box.checked, category);
  }
  toggle.onchange = () => select(() => toggle.checked);
  find("#select-matching").onclick = () => select(() => true);
  find("#select-remaining").onclick = () => select(row => !decisions.has(row) && !row.finish);
  find("#clear-selection").onclick = () => select(() => false);
  find("#undo-decision").onclick = () => update(undo.pop());
  find("#reject-selection").onclick = () => stage(selected().map(row => [row, row.finish
    ? { action: "REVIEW", error: "Open the editor to finish saving." } : { action: "REJECT" }]));
  find("#accept-selection").onclick = () => acceptSelection("ACCEPT");
  find("#lesson-selection").onclick = () => acceptSelection("LESSON");
  function acceptSelection(action) {
    stage(selected().map(row => [row, acceptance(row, action)]));
  }

  function acceptance(row, action) {
    const previous = decisions.get(row);
    if (previous?.action === action) return previous;
    if (row.revision || row.missing || row.finish) {
      return { ...previous, action: "REVIEW",
        error: "Open the pencil to review this entry individually." };
    }
    return { action, rewrite: previous?.rewrite,
      edit: previous?.edit || { mode: "NEW", body: row.original } };
  }
  find("#rewrite-selection").onclick = event => rewriteSelection(queue, selected(),
    find("#proposal-heading").textContent, event.currentTarget, stage, decisions);

  find("#apply-decisions").onclick = async event => {
    const batch = [...decisions].filter(([, value]) => ["ACCEPT", "LESSON", "REJECT"].includes(value.action));
    const results = await applyBatch(base, token, batch, event.currentTarget);
    undo.length = 0;
    let applied = 0;
    for (const [row, decision] of batch) {
      const result = results.get(row.id);
      if (result?.applied === true) {
        applied++;
        decisions.delete(row);
        rows.splice(rows.indexOf(row), 1);
        row.element.remove();
      } else {
        decisions.set(row, { ...decision, action: "REVIEW",
          error: result?.error || "Could not confirm this decision. Check History before retrying." });
        render(row);
      }
    }
    notice.textContent = applied + " applied." + (applied < batch.length
      ? " Check the highlighted proposals and refresh before retrying conflicts." : "");
    refreshCounts();
    totals();
    if (applied < batch.length) {
      search.value = "";
      navigate(categories[0]);
      find(".proposal-error:not(:empty)")?.scrollIntoView({ block: "center" });
    }
  };

  function refreshCounts() {
    for (const button of categories) {
      const category = button.dataset.category;
      const count = category === undefined ? rows.length : rows.filter(row => row.category === category).length;
      button.lastElementChild.textContent = count;
      button.hidden = category !== undefined && !count;
    }
    document.querySelector(".knowledge-sections [aria-current]").textContent =
      rows.length ? "Proposed (" + rows.length + ")" : "Proposed";
    find("#category-count").textContent = categories.filter(button => !button.hidden).length - 1;
    disableFor(find("#next-category"), !rows.length && "No pending proposals.");
    if (!rows.length) find("#proposal-empty").textContent = "No pending proposals.";
    if (current.hidden) navigate(categories[0]);
    else filter();
  }
}

async function applyBatch(base, token, batch, trigger) {
  try {
    const response = await mutate(base + "/apply", {
      method: "POST", trigger, progress: "Applying decisions…",
      headers: { "Content-Type": "application/json", "X-Canai-Token": token },
      body: JSON.stringify(batch.map(([{ id, revision }, { action, edit }]) => ({ id, revision, action, edit })))
    });
    if (response.ok) return new Map((await response.json()).map(result => [result.id, result]));
  } catch {
    // An interrupted response may include committed reviews. Never retry automatically.
  }
  return new Map();
}

// Native navigation keeps the draft out of URLs and bypasses the decision form entirely.
function investigate(queue, row, edit, rewrite) {
  const form = queue.querySelector("#proposal-investigation");
  form.action = queue.dataset.investigations + "/" + attachmentId() + "?proposalDraft=true";
  const fields = form.elements;
  fields.proposal.value = row.id;
  fields.draftText.value = edit?.body ?? "";
  fields.draftMode.value = edit?.mode ?? "";
  fields.rewrite.value = !!rewrite;
  fields.draftCategory.value = edit?.category ?? "";
  form.submit();
}

function editProposal(dialog, opener, row, decision, stage, decide, resolved) {
  const fields = dialog.querySelector("fieldset");
  fields.replaceChildren(row.element.querySelector("template").content.cloneNode(true));
  const form = fields.querySelector("form");
  const staging = dialog.querySelector("[data-staging]");
  if (staging) staging.textContent = row.individual
    ? "This decision takes effect immediately. Other staged decisions stay unchanged."
    : decision?.action === "LESSON" ? "Staged as a Lesson. Apply decisions to save it."
    : "Decisions are staged until you apply them.";
  const { mode, body, category } = form.elements;
  const currentEdit = () => ({ mode: mode?.value || (row.individual ? "REPLACE" : "NEW"), body: body?.value || "",
    category: category?.value || undefined });
  const isRewrite = () => !!body && ((decision?.rewrite && decision.edit.body === body.value)
    || (body.value && fields.querySelector("[data-fact-text]")?.textContent === body.value));
  const investigateButton = row.element.querySelector(".proposal-investigate").cloneNode(true);
  investigateButton.classList.add("secondary-action");
  investigateButton.onclick = () => investigate(dialog.closest("#proposal-queue"), row,
    body ? currentEdit() : undefined, isRewrite());
  (form.querySelector(".knowledge-review-actions") ?? form).prepend(investigateButton);
  if (body) {
    if (category) {
      const options = document.getElementById("proposal-categories").content.cloneNode(true);
      const included = new Set([row.category, ...Array.from(category.options, option => option.value)]);
      for (const option of options.querySelectorAll("option")) {
        if (!included.has(option.value)) category.append(option);
      }
      if (decision?.edit?.category) category.value = decision.edit.category;
    }
    if (decision?.edit) {
      if (mode) mode.value = decision.edit.mode;
      body.value = decision.edit.body;
    }
    bindKnowledgeText(body, mutate);
  }
  const source = productSource(form);
  if (source && !fields.disabled) {
    source.limit = Number(dialog.closest("#proposal-queue").dataset.limit);
    bindProductDecisions(form, source, mutate, split => {
      dialog.close();
      resolved(source, split);
    });
    if (staging && !row.individual) {
      staging.textContent += " Confirmed splits and deletions take effect immediately.";
    }
  }
  dialog.querySelector(".proposal-close").onclick = () => dialog.close();
  form.onsubmit = event => {
    event.preventDefault();
    if (fields.disabled || !event.submitter || event.submitter.hidden) return;
    const reject = event.submitter.classList.contains("review-reject");
    const lesson = event.submitter.value === "LESSON";
    if (!reject && body && !body.value.trim()) {
      body.setCustomValidity("Enter the resulting entry text.");
      body.oninput = () => body.setCustomValidity("");
      body.reportValidity();
      return;
    }
    if (row.individual) {
      const action = reject ? "REJECT" : lesson ? "LESSON" : form.dataset.operation.toUpperCase();
      decide(action, event.submitter);
      return;
    }
    if (reject) {
      stage({ action: "REJECT" });
    } else {
      stage({ action: lesson ? "LESSON" : "ACCEPT", edit: currentEdit(), rewrite: isRewrite() });
    }
    dialog.close();
  };
  openDialog(dialog, { opener, focus: "heading" });
}
