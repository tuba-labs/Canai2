import { disableFor } from "./button-state.js";
export function defaultKnowledgeSummary(body) {
  const first = body.split("\n").find(line => line.trim()) ?? "";
  const readable = first.replace(/\$\{attachment:[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\}/g, "[attachment]");
  const points = Array.from(readable);
  return points.length < 200 ? readable : points.slice(0, 160).join("") + "…";
}

// Keep a reference edit available if the user temporarily switches to a fact.
export function summaryEditor(field, savedBody) {
  const original = defaultKnowledgeSummary(savedBody);
  let draft;
  return (isFact, fallback) => {
    const saved = field.defaultValue;
    if (isFact) {
      if (!field.readOnly) draft = field.value === saved ? undefined : field.value;
      field.value = !saved || saved === original ? fallback : saved;
    } else if (field.readOnly) {
      field.value = draft ?? saved;
    }
    field.readOnly = isFact;
  };
}

export function bindKnowledgeText(editor, mutate) {
  const scope = editor.closest(".knowledge-review") ?? editor.form;
  const metrics = scope.querySelector("[data-fact-limit]");
  const factLimit = Number(metrics?.dataset.factLimit);
  const forceFact = editor.form.elements.forceFact;
  const count = metrics?.querySelector("[data-knowledge-count]");
  const fact = metrics?.querySelector("[data-knowledge-fact]");
  const reference = metrics?.querySelector("[data-knowledge-reference]");
  const preview = scope.querySelector("[data-knowledge-preview]");
  const summaryInput = scope.querySelector("textarea[name=summary]");
  const summary = preview?.querySelector("[data-knowledge-summary]");
  const updateSummary = summaryInput && summaryEditor(summaryInput, editor.defaultValue);

  function showPreview() {
    if (!metrics) return;
    const body = editor.value;
    const characters = Array.from(body).length;
    const forced = forceFact ? forceFact.checked : metrics.dataset.forceFact === "true";
    const isFact = forced || characters <= factLimit;
    count.textContent = characters + (characters === 1 ? " character" : " characters");
    fact.hidden = !isFact;
    reference.hidden = isFact;
    preview.hidden = isFact;
    const fallback = defaultKnowledgeSummary(body);
    updateSummary?.(isFact, fallback);
    summary.textContent = summaryInput ? summaryInput.value.trim() || fallback
        : scope.dataset.summary || fallback;
  }

  const mode = editor.form.elements.mode;
  if (mode) {
    const presets = {
      APPEND: scope.querySelector("[data-knowledge-appended]").textContent,
      REPLACE: scope.querySelector("[data-knowledge-proposed]").textContent
    };
    let draft = mode.value === "MERGE" ? editor.value : presets.APPEND;

    editor.addEventListener("input", () => {
      // A mode switch also refreshes the preview. Only edits promote a preset to a merge.
      if (editor.value === presets[mode.value]) return;
      if (mode.value !== "MERGE") mode.value = "MERGE";
      draft = editor.value;
    });

    function switchMode(reset) {
      if (reset) draft = mode.value === "MERGE" ? editor.value : presets.APPEND;
      editor.value = presets[mode.value] ?? draft;
      editor.dispatchEvent(new Event("input", { bubbles: true }));
    }
    const group = scope.querySelector("[data-knowledge-choice]");
    group.addEventListener("change", () => switchMode(false));
    editor.form.addEventListener("reset", () => queueMicrotask(() => switchMode(true)));
  } else {
    editor.form.addEventListener("reset", () => queueMicrotask(() => {
      if (summaryInput) summaryInput.readOnly = false;
      showPreview();
    }));
  }

  forceFact?.addEventListener("change", showPreview);
  summaryInput?.addEventListener("input", showPreview);
  editor.addEventListener("input", showPreview);
  showPreview();
  const rewrite = scope.querySelector("[data-rewrite-url]");
  if (rewrite) enableFactRewrite(rewrite, editor, factLimit, mutate);
}

function enableFactRewrite(panel, editor, factLimit, mutate) {
  const button = panel.querySelector("[data-rewrite-fact]");
  const status = panel.querySelector("[data-fact-status]");
  const suggestion = panel.querySelector("[data-fact-suggestion]");
  const text = panel.querySelector("[data-fact-text]");
  let revision = 0;
  let busy = false;

  function refresh() {
    disableFor(button, button.closest?.(".read-only-knowledge:disabled")
      ? "Enable Knowledge on this board first." : busy ? "A rewrite is in progress."
      : !editor.value.trim() ? "Enter text to rewrite."
      : Array.from(editor.value).length <= factLimit && "This text already fits the fact limit.");
  }

  function invalidate() {
    revision++;
    suggestion.hidden = true;
    status.textContent = "";
    refresh();
  }

  button.addEventListener("click", async () => {
    const requested = revision;
    busy = true;
    refresh();
    suggestion.hidden = true;
    status.textContent = "Rewriting…";
    try {
      const data = new FormData(editor.form);
      data.delete("attachments");
      data.delete("attachmentIds");
      const response = await mutate(panel.dataset.rewriteUrl, {
        method: "POST", progress: "Rewriting as a fact…", trigger: button,
        body: new URLSearchParams(data)
      }, true);
      const result = await response.json();
      if (revision !== requested) return;
      if (!response.ok || !result.fact?.trim()) {
        status.textContent = result.error || "Could not rewrite the result. Try again.";
        return;
      }
      const length = Array.from(result.fact).length;
      if (length > factLimit) {
        status.textContent = "Check the current fact limit and reopen the editor.";
        return;
      }
      text.textContent = result.fact;
      status.textContent = length + (length === 1 ? " character" : " characters")
          + " · Review before use.";
      suggestion.hidden = false;
    } catch {
      if (revision === requested) status.textContent = "Could not rewrite the result. Try again.";
    } finally {
      busy = false;
      refresh();
    }
  });

  panel.querySelector("[data-use-fact]").addEventListener("click", () => {
    editor.value = text.textContent;
    editor.dispatchEvent(new Event("input", {bubbles: true}));
    editor.focus();
  });
  editor.addEventListener("input", invalidate);
  editor.form.addEventListener("reset", () => queueMicrotask(invalidate));
  refresh();
  panel.hidden = false;
}
