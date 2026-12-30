import { confirmRemoval, openDialog } from "./dialogs.js";
import { clearFieldError, showFieldError } from "./field-errors.js";
import { button, element } from "./investigation-review.js";

export function productSource(node) {
  const data = node.querySelector("[data-product-id]");
  if (!data) return;
  return {
    id: data.dataset.productId, base: data.dataset.url, revision: data.dataset.revision || "",
    token: node.querySelector("[name=token]")?.value,
    limit: Number(node.querySelector("[data-fact-limit]")?.dataset.factLimit),
    original: data.querySelector("[data-original]").textContent,
    saved: data.querySelector("[data-existing]")?.textContent
  };
}

export function decisionNotice(source, split) {
  const notice = element("p", split ? "Split confirmed. " : "Suggestion rejected and knowledge deleted. ",
    "settings-note");
  const link = element("a", split ? "Review new proposals" : "View history");
  link.href = split ? source.base : source.base.replace(/proposals$/, "history");
  notice.append(link);
  notice.tabIndex = -1;
  return notice;
}

async function resolve(source, action, facts, trigger, mutate) {
  const confirmDelete = action === "DELETE" || action === "SPLIT_DELETE";
  if (confirmDelete && !await confirmRemoval({
    title: "Delete knowledge?",
    message: (action === "DELETE" ? "Reject the suggestion and delete the saved entry."
      : "Delete the saved entry and replace the suggestion with pending facts.")
      + " Neither version will remain active. Review history is preserved.",
    items: ["Saved knowledge · " + source.saved, "Original proposal · " + source.original],
    keep: "Cancel", action: action === "DELETE" ? "Delete knowledge" : "Delete and split",
    opener: trigger
  })) return;
  try {
    const response = await mutate(source.base + "/" + source.id + "/resolve", {
      method: "POST", trigger, progress: "Recording decision…",
      headers: { "Content-Type": "application/json", "X-Canai-Token": source.token },
      body: JSON.stringify({ action, revision: source.revision, confirmDelete, facts })
    });
    const result = await response.json();
    if (response.ok && result.id === source.id) return result;
  } catch {
    // A lost response may follow a committed decision. Never resubmit automatically.
  }
  return { error: "Could not confirm this decision. Check History before retrying." };
}

export function bindProductDecisions(form, source, mutate, done) {
  if (!source) return;
  const editor = form.elements.body;
  const rewrite = form.querySelector("[data-rewrite-fact]");
  const status = element("p", "", "board-form-error");
  status.setAttribute("role", "alert");
  const actions = form.querySelector(".knowledge-review-actions");
  if (actions) actions.before(status);
  else form.append(status);
  const split = button("Split into facts", async () => {
    if (split.disabled) return;
    const body = form.elements.mode?.value === "APPEND" ? source.original
      : editor?.value ?? source.original;
    if (!body.trim()) {
      showFieldError(editor, "Enter text to split.");
      editor.focus();
      return;
    }
    split.disabled = true;
    status.textContent = "";
    let drafts;
    try {
      const response = await mutate(source.base + "/" + source.id + "/split-drafts", {
        method: "POST", trigger: split, progress: "Drafting facts…",
        body: new URLSearchParams({ token: source.token, revision: source.revision, body })
      }, true);
      const result = await response.json();
      if (response.ok && Array.isArray(result.facts)) drafts = result.facts;
      else if (response.status === 409) {
        status.textContent = result.error;
        return;
      }
    } catch {
      // A generation failure does not prevent a manual split.
    } finally {
      split.disabled = false;
    }
    if (split.isConnected) reviewSplit(source, drafts, split, mutate, done);
  }, "secondary-action");
  split.dataset.splitFacts = "";
  split.setAttribute("aria-haspopup", "dialog");
  if (rewrite) rewrite.after(document.createTextNode(" "), split);
  else actions.prepend(split);
  if (source.revision) {
    const remove = button("Delete knowledge", async () => {
      if (remove.disabled) return;
      status.textContent = "";
      remove.disabled = true;
      try {
        const result = await resolve(source, "DELETE", [], remove, mutate);
        if (result?.applied) done(false);
        else if (result) status.textContent = result.error;
      } finally {
        remove.disabled = false;
        if (remove.isConnected) remove.focus();
      }
    }, "secondary-action review-reject delete-knowledge");
    remove.setAttribute("aria-haspopup", "dialog");
    (actions ?? form).append(remove);
  }
}

function version(label, text) {
  const section = element("section");
  section.append(element("h3", label), element("pre", text));
  return section;
}

export function reviewSplit(source, drafts, opener, mutate, done) {
  const dialog = element("dialog", "", "fact-split");
  const layout = element("div", "", "knowledge-sources");
  const context = element("div");
  context.append(version("Original proposal", source.original));
  if (source.revision) context.append(version("Existing knowledge", source.saved));
  const form = element("form");
  const fields = element("div", "", "fact-drafts");
  const status = element("p", "", "board-form-error");
  status.setAttribute("role", "alert");
  const note = "Each fact will need approval in Knowledge → Proposed.";
  dialog.append(element("h2", "Split into facts"), element("p", note, "settings-note"), layout);
  if (!drafts?.length) {
    form.append(element("p", drafts ? "No faithful split suggested. Keep the reference or draft facts manually."
      : "Could not generate drafts. Enter facts manually or cancel and try again.", "knowledge-warning"));
  }
  layout.append(context, form);
  const add = button("Add fact", () => {
    append("");
    renumber();
    inputs().at(-1).focus();
  }, "secondary-action");
  form.append(fields, add);
  let choice;
  if (source.revision) {
    choice = element("select");
    choice.name = "existing";
    choice.add(new Option("Choose an action…", ""));
    choice.add(new Option("Keep existing knowledge", "SPLIT_KEEP"));
    choice.add(new Option("Delete existing knowledge", "SPLIT_DELETE"));
    const label = element("label", "Existing knowledge");
    label.append(choice);
    form.append(label);
  }
  const cancel = button("Cancel", () => dialog.close(), "secondary-action");
  const confirm = button("Confirm split", submit, "primary-action");
  const actions = element("div", "", "settings-actions");
  actions.append(cancel, confirm);
  form.append(status, actions);
  form.onsubmit = event => event.preventDefault();
  for (const text of drafts?.length ? drafts : ["", ""]) append(text);
  renumber();
  document.body.append(dialog);
  dialog.onclose = () => dialog.remove();
  openDialog(dialog, { opener, focus: inputs()[0] });

  function inputs() {
    return [...fields.querySelectorAll("textarea")];
  }

  function renumber() {
    status.textContent = "";
    [...fields.children].forEach((row, index) => {
      row.querySelector("strong").textContent = "Fact " + (index + 1);
      row.querySelector("textarea").name = "fact" + index;
      row.querySelector(".combine-fact").hidden = !index;
    });
  }

  function append(text) {
    const row = element("div", "", "fact-row");
    const label = element("label");
    const count = element("span", "", "settings-note");
    const field = element("textarea");
    field.rows = 3;
    field.value = text;
    const update = () => {
      clearFieldError(field);
      const length = Array.from(field.value).length;
      count.textContent = length + " / " + source.limit + " characters";
      count.classList.toggle("knowledge-warning", length > source.limit);
    };
    field.oninput = update;
    update();
    label.append(element("strong"), count, field);
    const combine = button("Combine with previous", () => {
      const previous = row.previousElementSibling.querySelector("textarea");
      previous.value = [previous.value, field.value].filter(Boolean).join(" ");
      previous.dispatchEvent(new Event("input"));
      row.remove();
      renumber();
      previous.focus();
    }, "chat-text-button combine-fact");
    const discard = button("Discard", () => {
      const next = row.nextElementSibling ?? row.previousElementSibling;
      row.remove();
      renumber();
      (next?.querySelector("textarea") ?? add).focus();
    }, "chat-text-button");
    row.append(label, combine, discard);
    fields.append(row);
  }

  function invalid(field, message) {
    showFieldError(field, message);
    field.focus();
  }

  async function submit() {
    if (confirm.disabled) return;
    status.textContent = "";
    const facts = [];
    for (const field of inputs()) {
      if (!field.value.trim() || Array.from(field.value).length > source.limit) {
        return invalid(field, "Enter a fact of up to " + source.limit + " characters.");
      }
      facts.push(field.value);
    }
    if (facts.length < 2) {
      status.textContent = "Add another fact to split this proposal.";
      add.focus();
      return;
    }
    if (choice && !choice.value) return invalid(choice, "Choose whether to keep or delete the entry.");
    confirm.disabled = true;
    try {
      const result = await resolve(source, choice?.value || "SPLIT", facts, confirm, mutate);
      if (!result) return;
      if (result.applied) {
        dialog.close();
        done(true);
      } else if (result.field && form.elements.namedItem(result.field)) {
        invalid(form.elements.namedItem(result.field), result.error);
      } else {
        status.textContent = result.error;
      }
    } finally {
      confirm.disabled = false;
      if (dialog.open && !dialog.contains(document.activeElement)) confirm.focus();
    }
  }
}
