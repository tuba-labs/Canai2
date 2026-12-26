import { disableFor } from "./button-state.js";
import { clearFieldError, revealError, showFieldError } from "./field-errors.js";
import { lessonPicker } from "./instruction-lessons.js";
import { mutate, MutationBlocked } from "./restart.js";

const panel = document.querySelector("#instruction-assistant");
if (panel) bind(panel);

function bind(panel) {
  const form = panel.closest("form");
  const fields = form.elements;
  const draft = fields.instructions;
  const request = panel.querySelector("#instruction-request");
  const lessons = lessonPicker(panel);
  const ask = panel.querySelector("[data-ask]");
  const feedback = panel.querySelector("[data-feedback]");
  const comparison = panel.querySelector("[data-comparison]");
  const before = comparison.querySelector("[data-before]");
  const after = comparison.querySelector("[data-after]");
  let current;

  function context() {
    const editor = fields.category
      ? { editor: "CATEGORY", name: fields.category.value }
      : { editor: "SKILL", name: fields.skillName.value, description: fields.description.value };
    return { ...editor, markdown: draft.value, request: request.value, lessons: lessons.selection() };
  }

  function message(text, error = false) {
    feedback.classList.toggle("field-error", error);
    feedback.textContent = text;
  }

  function clear(text, error = false) {
    current = null;
    comparison.hidden = true;
    before.textContent = "";
    after.textContent = "";
    disableFor(ask);
    ask.textContent = "Get suggestion";
    message(text, error);
  }

  function matches(snapshot) {
    if (snapshot !== current || !current) return false;
    if (snapshot.url !== location.href || snapshot.directory !== fields.directory?.value ||
        snapshot.body !== JSON.stringify(context())) {
      clear("The draft or request changed. Ask again for a new suggestion.");
      return false;
    }
    return true;
  }

  async function suggest() {
    const input = context();
    if (!input.request.trim() && !input.markdown.trim() && !input.description?.trim()) {
      clear("");
      showFieldError(request, "Describe what to write or enter a draft first.");
      revealError(request);
      return;
    }
    clear("Preparing a suggestion…");
    const snapshot = { url: location.href, directory: fields.directory?.value,
      body: JSON.stringify(input) };
    current = snapshot;
    disableFor(ask, "Preparing a suggestion…");
    try {
      const response = await mutate(panel.dataset.url, {
        method: "POST", progress: "Preparing a suggestion…", trigger: ask,
        headers: { "Content-Type": "application/json", "X-Canai-Token": fields.token.value },
        body: snapshot.body
      }, true);
      const result = await response.json().catch(() => null);
      if (!matches(snapshot)) return;
      if (!response.ok || typeof result?.markdown !== "string" || !result.markdown.trim()) {
        if (response.status === 409) lessons.reset();
        const fallback = "No valid suggestion received. Check your connection and try again.";
        clear(result?.error || fallback, true);
        return;
      }
      before.textContent = input.markdown || "(Empty draft)";
      after.textContent = result.markdown;
      comparison.hidden = false;
      comparison.querySelector(".skill-comparison").scrollTop = 0;
      disableFor(ask);
      ask.textContent = "Ask again";
      message("Suggestion ready for review.");
    } catch (error) {
      if (matches(snapshot)) {
        clear(error instanceof MutationBlocked ? error.message :
          "Could not get a suggestion. Check your connection and try again.", true);
      }
    }
  }

  form.addEventListener("input", event => {
    if ([request, draft, fields.description].includes(event.target)) clearFieldError(request);
    if (event.target.type !== "search") matches(current);
  });
  window.addEventListener("pagehide", () => clear(""));
  ask.addEventListener("click", suggest);
  panel.querySelector("[data-discard]").addEventListener("click", () => {
    clear("Suggestion discarded.");
    request.focus();
  });
  panel.querySelector("[data-accept]").addEventListener("click", () => {
    if (comparison.hidden || !matches(current)) return;
    draft.value = after.textContent;
    clear("Draft updated. Save when ready.");
    draft.dispatchEvent(new Event("input", { bubbles: true }));
    draft.focus();
  });
  panel.hidden = false;
}
