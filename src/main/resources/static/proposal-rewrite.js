import { disableFor } from "./button-state.js";
import { openDialog } from "./dialogs.js";
import { beginModal } from "./modal-progress.js";
import { mutate } from "./restart.js";

export function rewriteSelection(queue, rows, category, opener, stage, decisions) {
  const dialog = queue.querySelector("#proposal-rewrite");
  const find = selector => dialog.querySelector(selector);
  const instruction = find("#rewrite-instruction");
  const generate = find("#generate-drafts");
  const mark = find("#stage-drafts");
  const table = find("tbody");
  const { base, limit, token } = queue.dataset;
  find("#rewrite-scope").textContent = category + " · " + rows.length
    + (rows.length === 1 ? " proposal" : " proposals") + " · " + limit + " characters per fact";
  table.replaceChildren();
  generate.textContent = "Generate drafts";
  const drafts = rows.map(row => comparison(table.insertRow(), row, refresh));
  function refresh() {
    const included = drafts.filter(draft => draft.box.checked);
    disableFor(mark, !included.length ? "Select at least one draft."
      : included.some(draft => !draft.input.value.trim()) && "Fill in each selected draft.");
    mark.textContent = included.length ? "Mark " + included.length
      + (included.length === 1 ? " draft" : " drafts") + " for acceptance" : "Mark drafts for acceptance";
  }

  async function generateDrafts(items) {
    if (!instruction.value.trim()) {
      instruction.setCustomValidity("Enter a rewrite instruction.");
      instruction.reportValidity();
      return;
    }
    const progress = rewriteProgress(generate, items.length);
    try {
      for (const [index, draft] of items.entries()) {
        if (progress.stopped()) {
          if (draft.box.disabled) draft.fail("Stopped before generating a draft.");
          continue;
        }
        progress.update(index * 100 / items.length, "Rewriting proposal " + (index + 1) + " of " + items.length);
        const { row } = draft;
        if (row.missing || row.finish) {
          draft.fail("Open the detailed review for this proposal.");
          continue;
        }
        try {
          const response = await mutate(base + "/" + row.id + "/rewrite", {
            method: "POST", localProgress: true,
            body: new URLSearchParams({ token, instruction: instruction.value, revision: row.revision,
              mode: row.revision ? "MERGE" : "NEW", body: row.original })
          }, true);
          const result = await response.json();
          if (!response.ok || !result.fact?.trim() || Array.from(result.fact).length > Number(limit)) {
            draft.fail(result.error || "No valid draft within the fact limit.");
          } else {
            draft.show(result.fact);
          }
        } catch {
          draft.fail("Could not generate this draft. Try again.");
        }
      }
      generate.textContent = "Regenerate";
      find("#retry-drafts").hidden = !drafts.some(draft => draft.error.textContent);
      refresh();
    } finally {
      progress.finish();
    }
  }

  instruction.oninput = () => instruction.setCustomValidity("");
  instruction.setCustomValidity("");
  generate.onclick = () => generateDrafts(drafts);
  find("#retry-drafts").hidden = true;
  find("#retry-drafts").onclick = () => generateDrafts(drafts.filter(draft => draft.error.textContent));
  find(".proposal-close").onclick = find("#cancel-drafts").onclick = () => dialog.close();
  mark.onclick = () => {
    stage(drafts.map(({ row, input, box, error }) => {
      if (error.textContent) return [row, { action: "REWRITE", error: error.textContent }];
      if (!box.checked) return [row, null];
      const edit = { mode: row.revision ? "MERGE" : "NEW", body: input.value,
        category: decisions.get(row)?.edit?.category };
      return [row, row.revision ? { action: "REVIEW", edit, rewrite: true,
        error: "Review the draft against the saved entry with the pencil before accepting." }
        : { action: decisions.get(row)?.action === "LESSON" ? "LESSON" : "ACCEPT", edit, rewrite: true }];
    }));
    dialog.close();
  };
  refresh();
  openDialog(dialog, { opener, focus: instruction });
}

export function rewriteProgress(trigger, count, summaries = false) {
  const content = document.createElement("div");
  const status = document.createElement("strong");
  status.setAttribute("role", "status");
  const bar = document.createElement("progress");
  bar.max = 100;
  bar.setAttribute("aria-label", summaries ? "Summaries reviewed" : "Proposals rewritten");
  const stop = document.createElement("button");
  stop.className = "secondary-action";
  const item = summaries ? "entry" : "proposal";
  stop.textContent = "Stop after this " + item;
  stop.hidden = count === 1;
  stop.onclick = () => {
    disableFor(stop, "A stop has already been requested.");
    stop.textContent = "Stopping after this " + item + "…";
  };
  content.append(status, bar, stop);
  const title = summaries ? "Shortening summaries…" : "Rewriting proposals…";
  return { ...beginModal(title, trigger, content), stopped: () => stop.disabled };
}

function comparison(tr, row, refresh) {
  const box = document.createElement("input");
  box.type = "checkbox";
  box.disabled = true;
  box.setAttribute("aria-label", "Include draft " + tr.rowIndex);
  tr.insertCell().append(box);
  const original = tr.insertCell();
  original.textContent = row.original;
  const cell = tr.insertCell();
  const preview = document.createElement("span");
  const error = document.createElement("div");
  error.className = "proposal-error";
  error.setAttribute("role", "alert");
  const input = document.createElement("textarea");
  input.setAttribute("aria-label", "Edit draft " + tr.rowIndex);
  input.rows = 3;
  const edit = document.createElement("button");
  edit.className = "proposal-edit";
  edit.setAttribute("aria-label", "Edit draft " + tr.rowIndex);
  edit.append(row.element.querySelector("svg").cloneNode(true));
  cell.append(edit, preview, input, error);
  input.hidden = edit.hidden = true;
  box.onchange = refresh;
  input.oninput = refresh;

  function compare() {
    input.hidden = true;
    preview.hidden = false;
    edit.replaceChildren(row.element.querySelector("svg").cloneNode(true));
    edit.setAttribute("aria-label", "Edit draft " + tr.rowIndex);
    highlight(original, preview, row.original, input.value);
  }
  edit.onclick = () => {
    if (input.hidden) {
      input.hidden = false;
      preview.hidden = true;
      edit.textContent = "Done";
      edit.setAttribute("aria-label", "Done editing draft " + tr.rowIndex);
      input.focus();
    } else if (input.value.trim()) {
      compare();
    } else {
      input.focus();
    }
  };
  return {
    row, box, input, error,
    fail(message) {
      error.textContent = message;
      box.checked = false;
      box.disabled = true;
    },
    show(text) {
      if (box.disabled) box.checked = true;
      box.disabled = edit.hidden = false;
      input.value = text;
      error.textContent = "";
      compare();
    }
  };
}

// Match the longest sequence of unchanged words. Bound the matrix for long references.
export function highlight(original, preview, before, after) {
  const tokens = text => text.match(/[\p{L}\p{M}\p{N}]+|[^\s]/gu) ?? [];
  const a = tokens(before);
  const b = tokens(after);
  const sameA = new Set();
  const sameB = new Set();
  if ((a.length + 1) * (b.length + 1) <= 500000) {
    const width = b.length + 1;
    const lengths = new Uint32Array((a.length + 1) * width);
    for (let i = a.length - 1; i >= 0; --i) {
      for (let j = b.length - 1; j >= 0; --j) {
        const k = i * width + j;
        lengths[k] = a[i] === b[j] ? lengths[k + width + 1] + 1
          : Math.max(lengths[k + 1], lengths[k + width]);
      }
    }
    let i = 0, j = 0;
    while (i < a.length && j < b.length) {
      const k = i * width + j;
      if (a[i] === b[j]) {
        sameA.add(i++);
        sameB.add(j++);
      } else if (lengths[k + width] >= lengths[k + 1]) i++;
      else j++;
    }
  }
  paint(original, before, sameA);
  paint(preview, after, sameB);
}

function paint(element, text, same) {
  element.replaceChildren();
  if (!same.size) {
    const mark = document.createElement("mark");
    mark.textContent = text;
    element.append(mark);
    return;
  }
  let index = 0;
  for (const token of text.match(/\s+|[\p{L}\p{M}\p{N}]+|[^\s]/gu) ?? []) {
    if (!token.trim() || same.has(index++)) element.append(token);
    else {
      const mark = document.createElement("mark");
      mark.textContent = token;
      element.append(mark);
    }
  }
}
