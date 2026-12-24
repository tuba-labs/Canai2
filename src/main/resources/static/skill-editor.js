import { revealError, showFieldError } from "./field-errors.js";
import { clearSubmission } from "./form-errors.js";
import { openDialog } from "./dialogs.js";
import { mutate } from "./restart.js";

const form = document.querySelector("#skill-editor");
const dialog = document.querySelector("#skill-review");

if (form) {
  document.querySelector("#skill-refresh").addEventListener("submit", event => {
    const changed = [...form.querySelectorAll("[name=skillName], [name=description], [name=instructions]")]
      .some(field => field.value !== field.defaultValue);
    if (changed && !window.confirm("Discard your unsaved changes and refresh skills?")) {
      event.preventDefault();
    }
  });
  form.addEventListener("submit", review);
  dialog.querySelector("button[type=button]").addEventListener("click", () => dialog.close());
  dialog.addEventListener("cancel", event => {
    if (dialog.querySelector("form").inert) event.preventDefault();
  });
  dialog.addEventListener("close", () => {
    dialog.querySelector("[name=confirmation]").value = "";
    dialog.querySelector("[data-submit-error]")?.remove();
  });
}

async function review(event) {
  event.preventDefault();
  if (form.inert) return;
  clearSubmission(form);
  let invalid;
  const error = form.querySelector(":scope > .board-form-error");
  error.hidden = true;
  const button = form.querySelector("button[type=submit]");
  const body = new URLSearchParams(new FormData(form));
  form.inert = true;
  button.textContent = "Reviewing…";
  try {
    const response = await mutate(form.action, {
      method: "POST", body, progress: "Reviewing skill…", trigger: button
    });
    if (!response.ok) {
      const page = new DOMParser().parseFromString(await response.text(), "text/html");
      const failure = page.querySelector(".board-form-error");
      if (failure?.dataset.errorFor) invalid = form.elements.namedItem(failure.dataset.errorFor);
      error.textContent = failure?.textContent
        || "Could not review this draft. Check your session and try again.";
      error.hidden = !!invalid;
      return;
    }
    const preview = await response.json();
    dialog.querySelector("[name=confirmation]").value = preview.key;
    dialog.querySelector("[data-path]").textContent = preview.path;
    dialog.querySelector("[data-branch]").textContent = preview.branch;
    const current = dialog.querySelector("[data-before]");
    current.parentElement.hidden = !preview.before;
    current.textContent = preview.before;
    dialog.querySelector("[data-after]").textContent = preview.after;
    openDialog(dialog, { focus: "heading", opener: button });
  } catch {
    error.textContent = "Could not review this draft. Check the connection and try again.";
    error.hidden = false;
  } finally {
    form.inert = false;
    button.textContent = "Review changes";
    if (invalid) {
      showFieldError(invalid, error.textContent);
      revealError(invalid);
    } else if (!dialog.open) button.focus();
  }
}
