import { bindKnowledgeText } from "./knowledge-text.js";
import { mutate } from "./restart.js";

const categories = document.querySelector("#knowledge-categories");
if (categories?.list) {
  const catalog = categories.list;
  const names = Array.from(catalog.options, option => option.value);
  const key = name => name.normalize("NFKC").trim().replace(/\p{Zs}+/gu, " ").toUpperCase();
  function suggestCategories() {
    const prefix = categories.value.slice(0, categories.value.lastIndexOf(",") + 1);
    const used = new Set(prefix.split(",").map(key));
    catalog.replaceChildren(...names.filter(name => !used.has(key(name)))
        .map(name => new Option(name, prefix ? prefix + " " + name : name)));
  }
  categories.addEventListener("input", suggestCategories);
  suggestCategories();
}

for (const editor of document.querySelectorAll("[data-knowledge-body]")) {
  bindKnowledgeText(editor, mutate);
}

const clear = document.querySelector("#clear-instructions");
if (clear) {
  const field = document.querySelector("#category-instructions");
  clear.hidden = false;
  clear.addEventListener("click", () => {
    field.value = "";
    field.focus();
  });
}
