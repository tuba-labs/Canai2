for (const editor of document.querySelectorAll("[data-memory-body]")) {
  const scope = editor.closest(".memory-review") ?? editor.form;
  const metrics = scope.querySelector("[data-fact-limit]");
  const factLimit = Number(metrics.dataset.factLimit);
  const count = metrics.querySelector("[data-memory-count]");
  const fact = metrics.querySelector("[data-memory-fact]");
  const reference = metrics.querySelector("[data-memory-reference]");
  const preview = scope.querySelector("[data-memory-preview]");
  const summary = preview.querySelector("[data-memory-summary]");

  function showPreview() {
    const body = editor.value;
    const characters = Array.from(body).length;
    const isFact = characters < factLimit;
    count.textContent = characters + (characters === 1 ? " character" : " characters");
    fact.hidden = !isFact;
    reference.hidden = isFact;
    preview.hidden = isFact;
    summary.textContent = body.split("\n", 1)[0];
  }

  const mode = scope.querySelector("select[name=mode]");
  if (mode) {
    const appended = scope.querySelector("[data-memory-appended]").textContent;
    const proposed = scope.querySelector("[data-memory-proposed]").textContent;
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

  const filename = scope.querySelector("#memory-filename");
  if (filename) {
    const path = preview.querySelector("[data-memory-path]");
    filename.addEventListener("input", () => {
      path.hidden = filename.value === "";
      path.textContent = path.dataset.memoryDirectory + filename.value;
    });
  }

  editor.addEventListener("input", showPreview);
  showPreview();
}
