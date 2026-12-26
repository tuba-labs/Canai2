import { disableFor } from "./button-state.js";
import { mutate } from "./restart.js";
for (const editor of document.querySelectorAll("[data-markdown-editor]")) {
  const source = editor.querySelector("textarea");
  const previewPane = editor.querySelector(".markdown-preview");
  const preview = editor.querySelector(".markdown-content");
  const failure = editor.querySelector("[data-markdown-error]");
  const toolbar = editor.querySelector("[data-markdown-toolbar]");
  const formatButtons = toolbar.querySelectorAll("button[data-marker]");
  const toggle = editor.querySelector("[data-markdown-toggle]");
  let renderedSource = source.defaultValue;
  let request;

  async function renderPreview() {
    const markdown = source.value;
    failure.hidden = true;
    preview.hidden = markdown !== renderedSource;
    if (!preview.hidden) {
      return;
    }
    const pending = new AbortController();
    request = pending;
    previewPane.setAttribute("aria-busy", "true");
    try {
      const response = await mutate(editor.dataset.previewUrl, {
        method: "POST", disposable: true,
        headers: { "Content-Type": "text/plain;charset=UTF-8" },
        body: markdown,
        signal: pending.signal
      });
      if (!response.ok) {
        throw new Error("Preview request failed");
      }
      const html = await response.text();
      if (!pending.signal.aborted) {
        preview.innerHTML = html;
        renderedSource = markdown;
        preview.hidden = false;
      }
    } catch {
      if (!pending.signal.aborted) {
        failure.hidden = false;
      }
    } finally {
      if (!pending.signal.aborted) {
        previewPane.removeAttribute("aria-busy");
      }
    }
  }

  toolbar.addEventListener("click", event => {
    const button = event.target.closest("button[data-marker]");
    if (!button || button.disabled || source.readOnly) {
      return;
    }
    const marker = button.dataset.marker;
    if (source.maxLength >= 0 && source.value.length + 2 * marker.length > source.maxLength) {
      return;
    }
    const start = source.selectionStart;
    const end = source.selectionEnd;
    const selection = source.value.slice(start, end);
    source.setRangeText(marker + selection + marker, start, end);
    source.setSelectionRange(start + marker.length, end + marker.length);
    source.focus();
    source.dispatchEvent(new Event("input", { bubbles: true }));
  });

  function setPreview(showingPreview) {
    previewPane.hidden = !showingPreview;
    source.hidden = showingPreview;
    toggle.setAttribute("aria-pressed", String(showingPreview));
    for (const button of formatButtons) {
      disableFor(button, showingPreview && "Close Preview to format the text.");
    }
    if (showingPreview) {
      renderPreview();
    } else {
      request?.abort();
      previewPane.removeAttribute("aria-busy");
      source.focus();
    }
  }

  toggle.addEventListener("click", () => setPreview(previewPane.hidden));
  source.addEventListener("input", () => {
    if (!previewPane.hidden) setPreview(false);
  });
  toolbar.hidden = false;
}
