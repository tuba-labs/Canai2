import { bindKnowledgeText } from "./knowledge-text.js";
import { bindEntryFilter } from "./entry-filter.js";
import { attachmentId } from "./ticket-attachments.js";
import { mutate } from "./restart.js";

function bindEditors() {
  for (const editor of document.querySelectorAll("[data-knowledge-body]")) {
    bindKnowledgeText(editor, mutate);
  }
}

bindEditors();
const filter = document.querySelector(".entry-filter");
if (filter) bindEntryFilter(filter, bindEditors);

const merge = document.getElementById("category-merge");
if (merge) {
  const open = document.getElementById("merge-category");
  open.hidden = false;
  open.onclick = () => {
    merge.querySelector("[data-submit-error]")?.remove();
    merge.querySelector("form").reset();
    merge.showModal();
  };
  merge.querySelector("button[type=button]").onclick = () => merge.close();
}

const editor = document.getElementById("category-editor");
const create = document.getElementById("category-create");
if (create) bindCategoryCreation(create);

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
  const error = dialog.querySelector("[data-submit-error]");
  open.hidden = false;
  if (document.querySelector(".settings-saved")) {
    document.querySelector(".knowledge-list [aria-current]")
      ?.scrollIntoView({ block: "nearest", container: "nearest" });
  }
  open.onclick = () => {
    input.value = "";
    error.hidden = true;
    dialog.showModal();
  };
  dialog.querySelector("button[type=button]").onclick = () => dialog.close();
  dialog.onclose = () => open.focus();
  input.oninput = () => { error.hidden = true; };
  input.oninvalid = event => {
    event.preventDefault();
    input.focus();
    error.textContent = input.value.includes(",")
      ? "Enter one category name without commas." : "Enter a category name.";
    error.hidden = false;
  };
  // The guarded form also fills this error after a rejected submission.
  new MutationObserver(() => {
    input.setAttribute("aria-invalid", String(!error.hidden));
    if (!error.hidden) input.focus();
  }).observe(error, { childList: true, attributeFilter: ["hidden"] });
  input.form.onsubmit = event => {
    if (categoryChanged() && !confirm("Discard unsaved category changes and open this category?")) {
      event.preventDefault();
      input.focus();
    }
  };
  if (!error.hidden) dialog.showModal();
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
