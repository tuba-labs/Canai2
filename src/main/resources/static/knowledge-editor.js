import { disableFor } from "./button-state.js";
import { bindKnowledgeText } from "./knowledge-text.js";
import { bindProductDecisions, decisionNotice, productSource } from "./product-decisions.js";
import { bindKnowledgeFiles } from "./knowledge-files.js";
import { bindEntryFilter } from "./entry-filter.js";
import { attachmentId } from "./ticket-attachments.js";
import { mutate } from "./restart.js";
import { confirmRemoval, openDialog } from "./dialogs.js";
import { choiceInput, renderAdaptiveChoice } from "./single-choice.js";
import { clearSubmission, showFailure } from "./form-errors.js";
import { showFieldError } from "./field-errors.js";
import { moveDestination } from "./category-destination.js";

function bindEditors() {
  const picker = document.getElementById("knowledge-files");
  if (picker) bindKnowledgeFiles(picker);
  for (const editor of document.querySelectorAll("[data-knowledge-body]")) {
    bindKnowledgeText(editor, mutate);
    const source = productSource(editor.form);
    if (source) bindProductDecisions(editor.form, source, mutate, split => {
      const notice = decisionNotice(source, split);
      editor.closest(".knowledge-review").replaceWith(notice);
      notice.focus();
    });
  }
}

for (const select of document.querySelectorAll("select[data-knowledge-choice]")) renderAdaptiveChoice(select);
const destination = document.querySelector("#category-move #destination");
if (destination) moveDestination(destination);
bindEditors();
const filter = document.querySelector(".entry-filter");
if (filter) bindEntryFilter(filter, bindEditors);

const merge = document.getElementById("category-merge");
if (merge) {
  const open = document.getElementById("merge-category");
  open.hidden = false;
  const form = merge.querySelector("form");
  const cancel = form.querySelector("button[type=button]");
  open.onclick = () => {
    clearSubmission(form);
    form.reset();
    openDialog(merge, { focus: cancel, opener: open });
  };
  let confirmed = false;
  form.onsubmit = async event => {
    if (confirmed) return;
    event.preventDefault();
    if (!event.submitter || event.submitter.hidden) return;
    const { category, destinationId } = form.elements;
    const control = choiceInput(form.querySelector("#merge-target"));
    const target = control.selectedOptions?.[0] ?? control;
    const source = category.value;
    if (!await confirmRemoval({
      title: "Merge “" + source + "” into “" + target.value + "”?",
      message: "Existing UUID references will resolve to “" + target.value +
        "”, which keeps its settings. “" + source + "” and its name aliases will be permanently deleted.",
      keep: "Keep both categories", action: "Merge and delete", opener: event.submitter
    })) return;
    destinationId.value = target.dataset.id;
    confirmed = true;
    try {
      form.requestSubmit(event.submitter);
    } finally {
      confirmed = false;
    }
  };
  cancel.onclick = () => merge.close();
}

const editor = document.getElementById("category-editor");
const discovery = document.getElementById("discover-products");
if (discovery) {
  const panel = discovery.closest(".product-discovery");
  const message = panel.querySelector("[role=status] span");
  const review = panel.querySelector("a");
  panel.hidden = false;
  discovery.onclick = async () => {
    if (discovery.disabled) return;
    disableFor(discovery, "Discovery is already running.");
    review.hidden = true;
    message.textContent = "";
    const { token, category, categoryId } = editor.elements;
    try {
      const response = await mutate(discovery.dataset.url, {
        method: "POST", progress: "Discovering domain knowledge…", trigger: discovery,
        body: new URLSearchParams({
          token: token.value, category: category.value, categoryId: categoryId.value
        })
      }, true);
      const { count, error } = await response.json();
      if (!response.ok && error) {
        message.textContent = error;
        review.hidden = response.status !== 503;
      } else if (response.ok && Number.isInteger(count)) {
        message.textContent = count === 0 ? "No new findings for this category."
          : count === 1 ? "1 new proposal." : count + " new proposals.";
        review.hidden = count === 0;
      } else {
        throw new Error("Unexpected discovery response");
      }
    } catch {
      message.textContent = "Could not confirm discovery. Check Proposed before trying again.";
      review.hidden = false;
    } finally {
      disableFor(discovery);
      discovery.focus();
    }
  };
}
const create = document.getElementById("category-create");
if (create) bindCategoryCreation(create);
const rename = document.getElementById("category-rename");
if (rename) bindRename(rename);

function bindRename(dialog) {
  const open = document.getElementById("rename-category");
  const input = dialog.querySelector("#rename-name");
  const form = input.form;
  open.hidden = false;
  open.onclick = () => {
    input.value = form.elements.category.value;
    clearSubmission(form);
    openDialog(dialog, { focus: input, opener: open });
    input.select();
  };
  dialog.querySelector("button[type=button]").onclick = () => dialog.close();
  form.onsubmit = async event => {
    event.preventDefault();
    if (form.inert) return;
    clearSubmission(form);
    form.inert = true;
    const uncertain = "Could not confirm the rename. Check the category list before trying again.";
    try {
      const response = await mutate(form.getAttribute("action"), {
        method: "POST", body: new URLSearchParams(new FormData(form)),
        progress: "Renaming category...", trigger: input
      });
      const name = await response.text();
      const plain = response.headers.get("content-type")?.startsWith("text/plain");
      if (!response.ok || !plain) {
        if (plain && response.status === 400 && name) showFieldError(input, name);
        else showFailure(form, { message: plain && response.status === 409 && name ? name : uncertain });
        return;
      }
      updateCategory(name);
      dialog.close();
    } catch {
      showFailure(form, { message: uncertain });
    } finally {
      form.inert = false;
      if (dialog.open) input.focus();
    }
  };
}

function updateCategory(name) {
  const selected = document.querySelector(".knowledge-list [aria-current]");
  selected.querySelector("span").textContent = name;
  document.querySelector(".category-heading h2").textContent = name;
  for (const form of [editor, rename.querySelector("form"), merge?.querySelector("form")]) {
    if (form) form.elements.category.value = name;
  }
  if (merge) merge.querySelector("h2").textContent = "Merge and delete “" + name + "”?";
  for (const link of [selected, ...document.querySelectorAll(".category-current, .category-delete")]) {
    const url = new URL(link.href);
    url.searchParams.set("category", name);
    link.href = url;
  }
  const list = selected.parentElement;
  const items = Array.from(list.children);
  items.sort((a, b) => a.firstElementChild.textContent.localeCompare(b.firstElementChild.textContent));
  list.append(...items);
  selected.scrollIntoView({ block: "nearest", container: "nearest" });
  history.replaceState(history.state, "", selected.href);
}

function categoryChanged() {
  if (!editor) return !!document.getElementById("unsaved-category");
  if (document.getElementById("knowledge-error")) return true;
  const { instructions, color, noColor } = editor.elements;
  return instructions.value !== instructions.defaultValue
    || noColor.checked !== noColor.defaultChecked
    || color.value !== color.defaultValue.toLowerCase();
}

function bindCategoryCreation(dialog) {
  const open = document.getElementById("create-category");
  const input = dialog.querySelector("#category-name");
  open.hidden = false;
  if (document.querySelector(".settings-saved")) {
    document.querySelector(".knowledge-list [aria-current]")
      ?.scrollIntoView({ block: "nearest", container: "nearest" });
  }
  open.onclick = () => {
    input.value = "";
    clearSubmission(input.form);
    openDialog(dialog, { focus: input, opener: open });
  };
  dialog.querySelector("button[type=button]").onclick = () => dialog.close();
  input.form.onsubmit = event => {
    if (categoryChanged() && !confirm("Discard unsaved category changes and open this category?")) {
      event.preventDefault();
      input.focus();
    }
  };
  if (input.getAttribute("aria-invalid") === "true") {
    openDialog(dialog, { focus: input, opener: open });
  }
}

if (editor) {
  const { color, noColor } = editor.elements;
  const update = () => {
    editor.querySelector("output").value = noColor.checked ? "" : color.value;
  };
  color.oninput = () => {
    noColor.checked = false;
    update();
  };
  noColor.onchange = update;
  editor.addEventListener("reset", () => queueMicrotask(update));
  update();
  const write = document.getElementById("category-write");
  write.hidden = false;
  editor.addEventListener("submit", event => {
    if (event.submitter === write) {
      // Native POST keeps the draft out of URLs and leaves this editor untouched.
      write.formAction = editor.dataset.investigations + "/" + attachmentId() + "?draft=true";
      event.stopPropagation();
    }
  });
}
