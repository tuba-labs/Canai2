import { insertAtDrop } from "./attachment-text-drop.js";

const transferType = "application/x-canai-draft-attachment";
const reference = id => "$" + "{attachment:" + id + "}";
const dropArea = document.querySelector("[data-attachment-drop]");

if (dropArea && window.FormDataEvent) {
  const form = dropArea.closest("form");
  const picker = dropArea.querySelector("input[type=file]");
  const browse = dropArea.querySelector("[data-attachment-browse]");
  const list = form.querySelector("[data-attachment-list]");
  const template = form.querySelector("[data-attachment-row]");
  const retry = form.querySelector("[data-attachment-retry]");
  const status = form.querySelector("[data-attachment-status]");
  const retryNote = form.querySelector("#attachment-reselect");
  const dragHelp = form.querySelector("[data-attachment-drag-help]");
  const entries = new Map();
  let reselect;
  let target;
  picker.removeAttribute("name");
  picker.hidden = true;
  browse.hidden = false;
  browse.addEventListener("click", () => picker.click());

  function rowFor(id, name) {
    const row = template.content.firstElementChild.cloneNode(true);
    const label = row.querySelector("[data-attachment-name]");
    label.textContent = name;
    row.dataset.id = id;
    for (const button of row.querySelectorAll("button")) {
      button.setAttribute("aria-label", button.textContent.trim() + " " + name);
    }
    list.append(row);
    const entry = { id, name, label, row };
    entries.set(id, entry);
    return entry;
  }

  function pending() {
    return Array.from(entries.values()).filter(entry => !entry.file && !entry.saved);
  }

  for (const row of list.children) {
    const id = row.dataset.id;
    const label = row.querySelector("[data-attachment-name]");
    label.draggable = true;
    entries.set(id, { id, name: label.textContent, label, row, saved: true });
  }
  dragHelp.hidden = entries.size === 0;

  for (const { dataset } of retry.content.children) {
    rowFor(dataset.id, dataset.name).row.querySelector("[data-attachment-pick]").hidden = false;
  }

  function addFiles(files) {
    const ids = [];
    for (const file of files) {
      const matches = pending().filter(entry => entry.name === file.name);
      const entry = (reselect && matches.includes(reselect) ? reselect : null)
        ?? (matches.length === 1 ? matches[0] : rowFor(attachmentId(), file.name));
      entry.file = file;
      entry.label.draggable = true;
      entry.row.querySelector("[data-attachment-pick]").hidden = true;
      ids.push(entry.id);
    }
    if (retryNote) retryNote.hidden = pending().length === 0;
    dragHelp.hidden = !list.querySelector("[draggable=true]");
    if (ids.length) status.textContent = ids.length === 1
      ? "Attachment added." : ids.length + " attachments added.";
    return ids;
  }

  picker.addEventListener("change", () => {
    addFiles(picker.files);
    picker.value = "";
    reselect = undefined;
  });
  picker.addEventListener("cancel", () => { reselect = undefined; });

  list.addEventListener("click", event => {
    const button = event.target.closest("button");
    if (!button) return;
    const entry = entries.get(button.closest("li").dataset.id);
    if (button.hasAttribute("data-attachment-pick")) {
      reselect = entry;
      picker.click();
      return;
    }
    entries.delete(entry.id);
    entry.row.remove();
    const token = reference(entry.id);
    for (const field of form.querySelectorAll("textarea")) {
      if (field.value.includes(token)) {
        field.value = field.value.replaceAll(token, "");
        field.dispatchEvent(new Event("input", { bubbles: true }));
      }
    }
    if (retryNote) retryNote.hidden = pending().length === 0;
    dragHelp.hidden = !list.querySelector("[draggable=true]");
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

  function recipient(event) {
    const types = event.dataTransfer.types;
    if (types.includes("Files") && dropArea.contains(event.target)) return dropArea;
    return (types.includes("Files") || types.includes(transferType))
        && event.target.matches("textarea:not([readonly]):not([disabled])")
        && form.contains(event.target) ? event.target : null;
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
    mark(null);
    if (event.dataTransfer.types.includes("Files")) event.preventDefault();
    if (!field) return;
    event.preventDefault();
    const id = event.dataTransfer.getData(transferType);
    const entry = entries.get(id);
    const ids = id ? (entry?.file || entry?.saved ? [id] : []) : addFiles(event.dataTransfer.files);
    if (field !== dropArea && ids.length) {
      insertAtDrop(field, ids.map(reference).join(" "), event.clientX, event.clientY);
    }
  });
  document.addEventListener("dragend", () => mark(null));

  form.addEventListener("submit", event => {
    if (pending().length) {
      event.preventDefault();
      status.textContent = "Reselect or remove the remaining attachments before saving.";
      list.querySelector("[data-attachment-pick]:not([hidden])")?.focus();
    }
  }, { capture: true });
  form.addEventListener("formdata", ({ formData }) => {
    for (const entry of entries.values()) {
      if (!entry.file) continue;
      formData.append("attachments", entry.file);
      formData.append("attachmentIds", entry.id);
    }
  });
}

function attachmentId() {
  if (crypto.randomUUID) return crypto.randomUUID();
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  return Array.from(bytes, (byte, index) =>
    ([4, 6, 8, 10].includes(index) ? "-" : "") + byte.toString(16).padStart(2, "0")).join("");
}
