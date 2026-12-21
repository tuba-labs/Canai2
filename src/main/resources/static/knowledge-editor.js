import { bindKnowledgeText } from "./knowledge-text.js";
import { mutate } from "./restart.js";

for (const editor of document.querySelectorAll("[data-knowledge-body]")) {
  bindKnowledgeText(editor, mutate);
}

const clear = document.querySelector("#clear-instructions");
if (clear) {
  const field = document.querySelector("#category-instructions");
  clear.hidden = false;
  clear.addEventListener("click", () => {
    field.value = "";
    field.dispatchEvent(new Event("input", { bubbles: true }));
    field.focus();
  });
}
