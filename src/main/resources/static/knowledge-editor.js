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
