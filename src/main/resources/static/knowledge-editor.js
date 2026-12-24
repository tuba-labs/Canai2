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
  merge.querySelector("form").onsubmit = event => {
    const { destination, destinationId } = event.target.elements;
    destinationId.value = destination.selectedOptions[0].dataset.id;
  };
  merge.querySelector("button[type=button]").onclick = () => merge.close();
}

const editor = document.getElementById("category-editor");
const create = document.getElementById("category-create");
if (create) bindCategoryCreation(create);
const rename = document.getElementById("category-rename");
if (rename) bindRename(rename);

function bindRename(dialog) {
  const open = document.getElementById("rename-category");
  const input = dialog.querySelector("#rename-name");
  const error = dialog.querySelector("#rename-error");
  const form = input.form;
  function message(text) {
    error.textContent = text;
    error.hidden = !text;
    input.setAttribute("aria-invalid", String(!!text));
    if (text) input.focus();
  }
  open.hidden = false;
  open.onclick = () => {
    input.value = form.elements.category.value;
    message("");
    dialog.showModal();
    input.select();
  };
  dialog.querySelector("button[type=button]").onclick = () => dialog.close();
  dialog.onclose = () => open.focus();
  input.oninput = () => message("");
  input.oninvalid = event => {
    event.preventDefault();
    message(input.value.includes(",") ? "Enter one name without commas." : "Enter a category name.");
  };
  form.onsubmit = async event => {
    event.preventDefault();
    if (form.inert) return;
    form.inert = true;
    const uncertain = "Could not confirm the rename. Check the category list before trying again.";
    try {
      const response = await mutate(form.getAttribute("action"), {
        method: "POST", body: new URLSearchParams(new FormData(form)),
        progress: "Renaming category...", trigger: input
      });
      const name = await response.text();
      if (!response.ok || !response.headers.get("content-type")?.startsWith("text/plain")) {
        message([400, 409].includes(response.status) && name ? name : uncertain);
        return;
      }
      updateCategory(name);
      dialog.close();
    } catch {
      message(uncertain);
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
