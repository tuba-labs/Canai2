const editor = document.getElementById("override");
const save = editor.form.querySelector('button[name="choice"][value="SAVE"]');
const board = editor.closest(".board-settings-page");
const tabs = board?.querySelector(".settings-tabs");
const actions = document.createElement("div");
actions.className = "settings-actions settings-actions-top";

// Only the span from the resizable editor through the final action matters.
// Comparisons above it and examples below it can be several screens long.
function placeSave() {
  let available = board ? board.clientHeight : document.documentElement.clientHeight;
  if (tabs && getComputedStyle(tabs).position === "sticky") available -= tabs.offsetHeight;
  const height = save.getBoundingClientRect().bottom - editor.getBoundingClientRect().top;
  if (height > available && !actions.isConnected) {
    actions.replaceChildren(save.cloneNode(true));
    editor.closest(".settings-row").before(actions);
  } else if (height <= available && actions.isConnected) {
    actions.remove();
  }
}

const resize = new ResizeObserver(placeSave);
resize.observe(editor.parentElement);
resize.observe(save.parentElement);
if (board) resize.observe(board);
if (tabs) resize.observe(tabs);
window.addEventListener("resize", placeSave);
