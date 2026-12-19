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
  const scope = editor.closest(".knowledge-review") ?? editor.form;
  const metrics = scope.querySelector("[data-fact-limit]");
  const factLimit = Number(metrics.dataset.factLimit);
  const count = metrics.querySelector("[data-knowledge-count]");
  const fact = metrics.querySelector("[data-knowledge-fact]");
  const reference = metrics.querySelector("[data-knowledge-reference]");
  const preview = scope.querySelector("[data-knowledge-preview]");
  const summaryInput = scope.querySelector("textarea[name=summary]");
  const summary = preview.querySelector("[data-knowledge-summary]");

  function showPreview() {
    const body = editor.value;
    const characters = Array.from(body).length;
    const isFact = characters < factLimit;
    count.textContent = characters + (characters === 1 ? " character" : " characters");
    fact.hidden = !isFact;
    reference.hidden = isFact;
    preview.hidden = isFact;
    const first = body.split("\n").find(line => line.trim()) ?? "";
    const points = Array.from(first);
    const fallback = points.length < factLimit ? first : points.slice(0, 160).join("") + "…";
    summary.textContent = summaryInput ? summaryInput.value.trim() || fallback
        : scope.dataset.summary || fallback;
  }

  const mode = scope.querySelector("select[name=mode]");
  if (mode) {
    const appended = scope.querySelector("[data-knowledge-appended]").textContent;
    const proposed = scope.querySelector("[data-knowledge-proposed]").textContent;
    let previous = mode.value;
    let draft = editor.value;
    editor.readOnly = previous !== "MERGE";

    mode.addEventListener("change", () => {
      if (previous === "MERGE") {
        draft = editor.value;
      }
      editor.value = {APPEND: appended, REPLACE: proposed, MERGE: draft}[mode.value];
      editor.readOnly = mode.value !== "MERGE";
      previous = mode.value;
      showPreview();
    });
  }

  summaryInput?.addEventListener("input", showPreview);
  editor.addEventListener("input", showPreview);
  showPreview();
}
