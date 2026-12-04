const editor = document.querySelector("[data-memory-body]");

if (editor) {
  const metrics = document.querySelector("[data-fact-limit]");
  const factLimit = Number(metrics.dataset.factLimit);
  const count = metrics.querySelector("[data-memory-count]");
  const fact = metrics.querySelector("[data-memory-fact]");
  const reference = metrics.querySelector("[data-memory-reference]");
  const preview = document.querySelector("[data-memory-preview]");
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

  const mode = document.querySelector("#memory-mode");
  if (mode) {
    const appended = document.querySelector("[data-memory-appended]").textContent;
    const proposed = document.querySelector("[data-memory-proposed]").textContent;
    const saved = document.querySelector("[data-memory-saved]").textContent;
    let previous = mode.value;
    let draft = previous === "MERGE" ? editor.value : saved;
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

  const filename = document.querySelector("#memory-filename");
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
