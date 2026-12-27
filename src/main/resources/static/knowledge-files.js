import { attachmentId } from "./ticket-attachments.js";
import { onFilePaste } from "./attachment-paste.js";
import { clearFieldError, showFieldError } from "./field-errors.js";

const reference = id => "$" + "{attachment:" + id + "}";

export function bindKnowledgeFiles(picker) {
  const form = picker.form;
  const body = form.elements.body;
  const add = form.querySelector("[data-add-files]");
  const list = form.querySelector(".knowledge-files ul");
  const status = form.querySelector(".knowledge-files [role=status]");
  const uploads = new Map();

  function edit(text, start, end) {
    body.setRangeText(text, start, end, "end");
    body.dispatchEvent(new Event("input", { bubbles: true }));
    body.focus();
  }

  function insert(ids) {
    const at = body.selectionEnd;
    const space = /\S/.test(body.value.charAt(at - 1)) ? " " : "";
    const after = /\S/.test(body.value.charAt(at)) ? " " : "";
    edit(space + ids.map(reference).join(" ") + after, at, at);
  }

  function action(row, label, apply) {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "secondary-action";
    button.textContent = label;
    button.setAttribute("aria-label", label + " · " + row.firstElementChild.textContent);
    button.onclick = apply;
    row.append(button);
    return button;
  }

  function bind(row) {
    const id = row.dataset.file;
    const note = document.createElement("span");
    note.className = "settings-note";
    row.append(note);
    action(row, "Insert reference", () => insert([id]));
    const remove = action(row, "Remove", () => {
      const text = body.value.replaceAll(reference(id), "");
      edit(text, 0, body.value.length);
      if (uploads.delete(id)) {
        body.removeEventListener("input", refresh);
        row.remove();
      }
      status.textContent = "References removed from the draft.";
    });
    const size = Number(row.dataset.size).toLocaleString() + (row.dataset.size === "1" ? " byte" : " bytes");
    function refresh() {
      const linked = body.value.includes(reference(id));
      note.textContent = linked ? size : uploads.has(id) ? "Not linked" : "Removed on save";
      remove.hidden = !linked && !uploads.has(id);
    }
    body.addEventListener("input", refresh);
    refresh();
  }

  function attach(files) {
    clearFieldError(add);
    if (Array.from(files).some(file => file.size > 50 * 1024 * 1024)) {
      showFieldError(add, "Choose files of 50 MiB or less each.");
      add.focus();
      return;
    }
    const ids = [];
    for (const file of files) {
      const id = attachmentId();
      const row = document.createElement("li");
      row.dataset.file = id;
      row.dataset.size = file.size;
      const name = document.createElement("span");
      name.textContent = file.name;
      row.append(name);
      list.append(row);
      uploads.set(id, file);
      bind(row);
      ids.push(id);
    }
    if (ids.length) {
      insert(ids);
      status.textContent = "Save to attach the referenced files.";
    }
  }

  for (const row of list.children) bind(row);
  picker.hidden = true;
  picker.removeAttribute("name");
  add.hidden = false;
  add.onclick = () => picker.click();
  picker.onchange = () => {
    attach(picker.files);
    picker.value = "";
  };
  onFilePaste(form, attach);
  form.addEventListener("formdata", ({ formData }) => {
    for (const [id, file] of uploads) {
      if (body.value.includes(reference(id))) {
        formData.append("attachments", file);
        formData.append("attachmentIds", id);
      }
    }
  });
}
