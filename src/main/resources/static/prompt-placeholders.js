const editors = document.querySelectorAll("[data-placeholder-editor]");
let editor = editors[0];
const help = document.getElementById("placeholder-help");
const reference = document.getElementById("placeholder-reference");
const tokens = document.getElementById("reference-token");
const menu = document.getElementById("placeholder-menu");
const filter = document.getElementById("placeholder-filter");
const options = document.getElementById("placeholder-options");
const empty = document.getElementById("placeholder-empty");
const error = document.getElementById("prompt-error");

if (error) {
  const field = document.getElementById("override");
  // Guarded forms update the error in place, keeping the user's draft.
  new MutationObserver(() => {
    if (!error.hidden) {
      field.setAttribute("aria-invalid", "true");
      field.focus();
    }
  }).observe(error, { childList: true });
  field.addEventListener("input", () => {
    field.removeAttribute("aria-invalid");
    error.hidden = true;
  });
}

function insert(token) {
  const start = editor.selectionStart;
  const end = editor.selectionEnd;
  editor.focus();
  editor.setSelectionRange(start, end);
  // Native text insertion keeps the change in the browser's undo history.
  if (!document.execCommand?.("insertText", false, token)) {
    editor.setRangeText(token, start, end, "end");
    editor.dispatchEvent(new Event("input", { bubbles: true }));
  }
}

function showExample() {
  const { description, example } = tokens.selectedOptions[0].dataset;
  document.getElementById("reference-description").textContent = description;
  document.getElementById("reference-example").textContent = example;
}

help?.addEventListener("click", () => {
  showExample();
  reference.showModal();
  tokens.focus();
});
if (reference) tokens.addEventListener("change", showExample);
document.getElementById("reference-insert")?.addEventListener("click", () => {
  reference.close();
  insert(tokens.value);
});
if (help) help.hidden = false;

const items = Array.from(tokens.options, option => {
  const item = document.createElement("button");
  item.type = "button";
  item.setAttribute("role", "menuitem");
  item.tabIndex = -1;
  item.textContent = option.value;
  item.title = option.dataset.description;
  item.addEventListener("click", () => {
    menu.hidePopover();
    insert(option.value);
  });
  options.append(item);
  return item;
});

function filterItems() {
  const query = filter.value.trim().toLowerCase();
  for (const item of items) {
    item.hidden = !item.textContent.toLowerCase().includes(query);
  }
  empty.hidden = items.some(item => !item.hidden);
}

function openMenu(x, y) {
  filter.value = "";
  filterItems();
  menu.showPopover();
  const bounds = menu.getBoundingClientRect();
  const viewport = document.documentElement;
  menu.style.left = Math.max(4, Math.min(x, viewport.clientWidth - bounds.width - 4)) + "px";
  menu.style.top = Math.max(4, Math.min(y, viewport.clientHeight - bounds.height - 4)) + "px";
  options.scrollTop = 0;
  filter.focus();
}

filter.addEventListener("input", filterItems);
menu.addEventListener("keydown", event => {
  const visible = items.filter(item => !item.hidden);
  const index = visible.indexOf(document.activeElement);
  if (event.key === "Escape" || event.key === "Tab") {
    if (event.key === "Escape") event.preventDefault();
    menu.hidePopover();
    editor.focus();
  } else if (event.key === "Enter" && event.target === filter) {
    event.preventDefault();
    visible[0]?.click();
  } else if (visible.length && (event.key === "ArrowDown" || event.key === "ArrowUp")) {
    event.preventDefault();
    const next = event.key === "ArrowDown" ? (index + 1) % visible.length
      : (index <= 0 ? visible.length - 1 : index - 1);
    visible[next].focus();
  } else if (index >= 0 && (event.key === "Home" || event.key === "End")) {
    event.preventDefault();
    visible[event.key === "Home" ? 0 : visible.length - 1].focus();
  }
});

if (typeof menu.showPopover === "function") {
  menu.hidden = false;
  for (const field of editors) {
    field.setAttribute("aria-haspopup", "menu");
    field.setAttribute("aria-controls", options.id);
    field.setAttribute("aria-keyshortcuts", "Shift+F10");
    field.addEventListener("contextmenu", event => {
      event.preventDefault();
      editor = field;
      const bounds = field.getBoundingClientRect();
      openMenu(event.clientX || bounds.left, event.clientY || bounds.top);
    });
    field.addEventListener("keydown", event => {
      if (event.key === "ContextMenu" || (event.shiftKey && event.key === "F10")) {
        event.preventDefault();
        editor = field;
        const bounds = field.getBoundingClientRect();
        openMenu(bounds.left, bounds.top);
      }
    });
  }
  const hint = document.getElementById("placeholder-hint");
  if (hint) hint.hidden = false;
}
