import { disableFor } from "./button-state.js";
import { openDialog } from "./dialogs.js";
import { engineChoices } from "./engine-choices.js";
import { lockDialog } from "./modal-progress.js";
import { mutate } from "./restart.js";
import { readOperation } from "./operation-stream.js";
import { ticketCategories } from "./ticket-categories.js";
import { addSuggestedGoal } from "./ticket-goals.js";

const form = document.getElementById("ticket-editor");
const button = document.getElementById("ticket-rewrite");
const dialog = document.getElementById("ticket-rewrite-review");

function rewriteFields(form) {
  const fields = new URLSearchParams();
  for (const [key, value] of new FormData(form)) {
    if (typeof value === "string") fields.append(key, value);
    else if (key === "attachments" && value.name) fields.append("attachmentNames", value.name);
  }
  if (form.elements.namedItem("investigation")) {
    fields.delete("retainedAttachments");
    for (const file of form.querySelectorAll("[name=retainedAttachments]:checked")) {
      fields.append("attachmentIds", file.value);
      const label = file.closest("li").querySelector("[data-attachment-name]");
      fields.append("attachmentNames", label.textContent);
    }
  }
  return fields;
}

function engineChange(group, suggested, label) {
  const engine = engineChoices(form, group);
  const describe = ({ harness, model, effort }) => [
    engine.harnessName(harness), model || "Tool default", engine.effortName(effort)
  ].join(" · ");
  return {
    label, current: describe(engine.read()), suggested: describe(suggested),
    apply: () => engine.apply(suggested)
  };
}

function textChange(name, label, value) {
  const field = form.elements.namedItem(name);
  const suggested = value.replace(/\r\n?/g, "\n");
  return {
    label, current: field.value, suggested,
    apply() {
      field.value = suggested;
      field.dispatchEvent(new Event("input", { bubbles: true }));
    }
  };
}

function changesFor(reply) {
  const changes = [textChange("title", "Title", reply.title),
    textChange("description", "Description", reply.text)];
  const categories = Array.from(form.querySelectorAll("[name=categoryIds]"), field => field.value);
  if (ticketCategories.editable) {
    changes.push({ label: "Categories", current: categories.sort().join("\n"),
      suggested: [...reply.categories].sort().join("\n"),
      apply: () => ticketCategories.replace(reply.categories) });
  }
  const goals = new Set(Array.from(form.querySelectorAll("textarea[name=goals]"),
    field => field.value.trim()));
  for (const goal of reply.proposedTestableGoals ?? []) {
    if (!goals.has(goal.trim())) {
      changes.push({ label: "Add testable goal", current: "", suggested: goal,
        apply: () => addSuggestedGoal(goal) });
      goals.add(goal.trim());
    }
  }
  changes.push(engineChange("designEngine", reply.designEngine, "Design engine"),
    engineChange("implementationEngine", reply.implementationEngine, "Implementation engine"));
  return changes.filter(change => change.current !== change.suggested);
}

if (button && dialog?.showModal) {
  const list = dialog.querySelector("[data-rewrite-changes]");
  const template = dialog.querySelector("[data-rewrite-change]");
  const status = dialog.querySelector("[data-rewrite-status]");
  const apply = dialog.querySelector("[data-rewrite-apply]");
  const bar = dialog.querySelector("[data-rewrite-progress]");
  const label = button.textContent;
  const dismiss = dialog.querySelector("[data-rewrite-dismiss]");
  const keepEditing = dismiss.textContent;
  let unlock;
  let active;
  let choices = [];

  function reset() {
    unlock?.();
    unlock = undefined;
    dismiss.textContent = keepEditing;
    active?.abort();
    active = undefined;
    bar.hidden = true;
    bar.removeAttribute("value");
    disableFor(button);
    button.textContent = label;
  }

  dialog.addEventListener("close", () => {
    if (!dialog.open) reset();
  });

  function review(changes) {
    choices = changes.map((change, index) => {
      const row = template.content.firstElementChild.cloneNode(true);
      row.querySelector("strong").textContent = change.label;
      const comparison = row.querySelector("dl");
      comparison.id = "rewrite-comparison-" + index;
      const checkbox = row.querySelector("input");
      checkbox.setAttribute("aria-describedby", comparison.id);
      const [current, suggested] = row.querySelectorAll("dd");
      current.textContent = change.current || "None";
      suggested.textContent = change.suggested || "None";
      list.append(row);
      return { checkbox, apply: change.apply };
    });
    status.textContent = changes.length ? "Select the changes to apply to your draft."
      : "The rewrite has no changes to suggest.";
    apply.hidden = !changes.length;
    disableFor(apply, !changes.length && "The rewrite has no changes.");
  }

  button.hidden = false;
  button.addEventListener("click", async () => {
    reset();
    list.replaceChildren();
    choices = [];
    apply.hidden = true;
    openDialog(dialog, { focus: "heading", opener: button });
    if (ticketCategories.busy()) {
      status.textContent = "Finish adding the category, then try rewriting again.";
      return;
    }
    status.textContent = "Requesting a rewrite from the design engine…";
    const attempt = new AbortController();
    active = attempt;
    unlock = lockDialog(dialog);
    dismiss.textContent = "Cancel rewrite";
    bar.hidden = false;
    disableFor(button, "A rewrite is in progress.");
    button.textContent = "Rewriting…";
    try {
      const response = await mutate(form.dataset.rewriteUrl, {
        method: "POST", headers: { Accept: "application/x-ndjson, text/plain" },
        body: rewriteFields(form), signal: attempt.signal, localProgress: true
      }, true);
      const reply = await readOperation(response, (progress, message) => {
        if (attempt !== active || !dialog.open) return;
        if (progress === null) bar.removeAttribute("value");
        else bar.value = progress;
        status.textContent = message;
      });
      if (attempt === active && dialog.open) {
        review(changesFor(reply));
        if (reply.warning) status.textContent = reply.warning + " " + status.textContent;
      }
    } catch (failure) {
      if (attempt !== active || !dialog.open) return;
      status.textContent = failure instanceof TypeError
        ? "Could not reach the rewrite service. Try again." : failure.message;
    } finally {
      if (attempt === active) reset();
    }
  });
  list.addEventListener("change", () => {
    disableFor(apply, !choices.some(choice => choice.checkbox.checked)
      && "Select at least one change to apply.");
  });
  dismiss.addEventListener("click", () => {
    reset();
    dialog.close();
    button.focus();
  });
  apply.addEventListener("click", () => {
    for (const choice of choices) {
      if (choice.checkbox.checked) choice.apply();
    }
    dialog.close();
  });
}
