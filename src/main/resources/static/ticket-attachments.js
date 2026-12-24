import { offsetAtDrop } from "./attachment-text-drop.js";
import { onFilePaste } from "./attachment-paste.js";
import { clearFieldError, revealError, showFieldError } from "./field-errors.js";

const transferType = "application/x-canai-draft-attachment";
const reference = id => "$" + "{attachment:" + id + "}";
const dropArea = document.querySelector("[data-attachment-drop]");

if (dropArea && window.FormDataEvent) {
  const forms = new Set(document.querySelectorAll("form[data-attachment-form]"));
  const editor = dropArea.closest("form");
  const sidebar = dropArea.closest("section");
  const picker = dropArea.querySelector("input[type=file]");
  const browse = dropArea.querySelector("[data-attachment-browse]");
  const list = sidebar.querySelector("[data-attachment-list]");
  const template = sidebar.querySelector("[data-attachment-row]");
  const retry = sidebar.querySelector("[data-attachment-retry]");
  const status = sidebar.querySelector("[data-attachment-status]");
  const retryNote = sidebar.querySelector("#attachment-reselect");
  const dragHelp = sidebar.querySelector("[data-attachment-drag-help]");
  const entries = new Map();
  let activeForm = forms.has(editor) ? editor
    : [...forms].find(form => form.dataset.attachmentForm === "comment");
  let target;
  picker.removeAttribute("name");
  picker.hidden = true;
  browse.hidden = false;
  dropArea.hidden = false;
  browse.addEventListener("click", () => picker.click());

  function rowFor(id, name, form) {
    const row = template.content.firstElementChild.cloneNode(true);
    const label = row.querySelector("[data-attachment-name]");
    label.textContent = name;
    row.dataset.id = id;
    for (const button of row.querySelectorAll("button")) {
      button.setAttribute("aria-label", button.textContent.trim() + " " + name);
    }
    list.append(row);
    const entry = { id, name, label, row, form };
    entries.set(id, entry);
    return entry;
  }

  function fields(form) {
    return form.querySelectorAll("textarea:enabled:not([readonly])");
  }

  function references(form, id) {
    return [...fields(form)].some(field => field.value.includes(reference(id)));
  }

  function owner(entry) {
    const note = entry.row.querySelector("[data-attachment-note]");
    note.textContent = entry.file
      ? "Saves with " + entry.form.dataset.attachmentForm : "Choose the file again";
  }

  function refresh() {
    if (retryNote) retryNote.hidden = ![...entries.values()].some(entry => !entry.file && !entry.saved);
    dragHelp.hidden = !list.querySelector("[draggable=true]");
  }

  for (const row of list.children) {
    const id = row.dataset.id;
    const label = row.querySelector("[data-attachment-name]");
    label.draggable = true;
    entries.set(id, { id, name: label.textContent, label, row, saved: true });
  }
  for (const { dataset } of retry.content.children) {
    owner(rowFor(dataset.id, dataset.name, editor));
  }
  refresh();

  function addFiles(files, form) {
    const ids = [];
    for (const file of files) {
      const entry = [...entries.values()].find(item =>
        !item.file && item.form === form && item.name === file.name)
        ?? rowFor(attachmentId(), file.name, form);
      entry.file = file;
      entry.label.draggable = true;
      owner(entry);
      ids.push(entry.id);
    }
    refresh();
    if (ids.length) {
      clearFieldError(browse);
      status.textContent = ids.length === 1 ? "Attachment added." : ids.length + " attachments added.";
    }
    return ids;
  }

  picker.addEventListener("change", () => {
    if (activeForm) addFiles(picker.files, activeForm);
    picker.value = "";
  });

  list.addEventListener("click", event => {
    const button = event.target.closest("[data-attachment-remove]");
    if (!button) return;
    const entry = entries.get(button.closest("li").dataset.id);
    entries.delete(entry.id);
    clearFieldError(browse);
    entry.row.remove();
    const token = reference(entry.id);
    for (const form of forms) {
      for (const field of fields(form)) {
        if (field.value.includes(token)) {
          field.value = field.value.replaceAll(token, "");
          field.dispatchEvent(new Event("input", { bubbles: true }));
        }
      }
    }
    refresh();
    status.textContent = "Removed " + entry.name + ".";
    browse.focus();
  });

  list.addEventListener("dragstart", event => {
    const label = event.target.closest("[draggable=true]");
    if (!label) return;
    const id = label.closest("li").dataset.id;
    event.dataTransfer.setData(transferType, id);
    event.dataTransfer.effectAllowed = "copy";
  });

  function editable(field) {
    return field instanceof HTMLTextAreaElement && forms.has(field.form)
      && field.matches(":enabled:not([readonly])");
  }

  function insertReferences(field, ids, start, end) {
    field.setRangeText(ids.map(reference).join(" "), start, end, "end");
    field.focus();
    field.dispatchEvent(new Event("input", { bubbles: true }));
  }

  document.addEventListener("focusin", ({ target: field }) => {
    if (editable(field) || (field.closest(".answer-field") && forms.has(field.form))) {
      activeForm = field.form;
    }
  });

  function recipient(event) {
    const types = event.dataTransfer.types;
    if (types.includes("Files") && activeForm && dropArea.contains(event.target)) return dropArea;
    return (types.includes("Files") || types.includes(transferType))
        && editable(event.target) ? event.target : null;
  }

  function mark(next) {
    if (target !== next) {
      target?.classList.remove("is-drop-target");
      target = next;
      target?.classList.add("is-drop-target");
    }
  }

  document.addEventListener("dragover", event => {
    const field = recipient(event);
    mark(field);
    if (field || event.dataTransfer.types.includes("Files")) {
      event.preventDefault();
      event.dataTransfer.dropEffect = field ? "copy" : "none";
    }
  });
  document.addEventListener("dragleave", event => {
    if (target && !target.contains(event.relatedTarget)) mark(null);
  });
  document.addEventListener("drop", event => {
    const field = recipient(event);
    const offset = field && field !== dropArea
      ? offsetAtDrop(field, event.clientX, event.clientY) : null;
    mark(null);
    if (event.dataTransfer.types.includes("Files")) event.preventDefault();
    if (!field) return;
    event.preventDefault();
    const id = event.dataTransfer.getData(transferType);
    const entry = entries.get(id);
    const form = field === dropArea ? activeForm : field.form;
    if (entry?.file && entry.form !== form && !references(entry.form, id)) {
      entry.form = form;
      owner(entry);
    }
    const ids = id ? (entry?.file || entry?.saved ? [id] : [])
      : addFiles(event.dataTransfer.files, form);
    if (offset !== null && ids.length) {
      const include = entry?.row.querySelector('input[type=checkbox][name=retainedAttachments]');
      if (include) include.checked = true;
      insertReferences(field, ids, offset, offset);
    }
  });
  document.addEventListener("dragend", () => mark(null));

  for (const form of forms) {
    onFilePaste(form, (files, field) => {
      insertReferences(field, addFiles(files, form), field.selectionStart, field.selectionEnd);
    });
    const drafts = () => [...entries.values()].filter(entry =>
      !entry.saved && (entry.form === form || references(form, entry.id)));
    form.addEventListener("submit", event => {
      if (drafts().some(entry => !entry.file)) {
        event.preventDefault();
        showFieldError(browse, "Choose or remove the remaining attachments before saving.");
        revealError(browse);
      }
    }, { capture: true });
    form.addEventListener("formdata", ({ formData }) => {
      for (const entry of drafts()) {
        if (!entry.file) continue;
        formData.append("attachments", entry.file);
        formData.append("attachmentIds", entry.id);
      }
    });
  }
}

export function attachmentId() {
  if (crypto.randomUUID) return crypto.randomUUID();
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  return Array.from(bytes, (byte, index) =>
    ([4, 6, 8, 10].includes(index) ? "-" : "") + byte.toString(16).padStart(2, "0")).join("");
}
