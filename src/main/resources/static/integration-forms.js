import { confirmRemoval } from "./dialogs.js";
import { renderAdaptiveChoice } from "./single-choice.js";

for (const list of document.querySelectorAll("select[data-choice]")) renderAdaptiveChoice(list);

// An implicit submit from the title must never enable automatic publication.
for (const form of document.querySelectorAll("[data-explicit-submit]")) {
  form.addEventListener("keydown", event => {
    if (event.key === "Enter" && event.target.matches("input")) event.preventDefault();
  });
}

for (const field of document.querySelectorAll("input[data-private]")) {
  const help = document.getElementById(field.getAttribute("aria-describedby"));
  const note = document.createElement("span");
  note.textContent = " Cleared for privacy. Enter this value again before resubmitting.";
  field.form.addEventListener("formdata", () => {
    if (field.disabled || !field.value) return;
    field.value = "";
    if (help) help.append(note);
    else field.after(note);
  });
  field.addEventListener("input", () => note.remove());
  field.form.addEventListener("reset", () => note.remove());
  field.form.addEventListener("change", event => {
    if (event.target.matches("select, input[type=radio]")) note.remove();
  });
}

for (const button of document.querySelectorAll("button[data-removal]")) {
  let confirmed = false;
  button.form.addEventListener("submit", async event => {
    if (event.submitter !== button || confirmed) return;
    event.preventDefault();
    const action = button.textContent.trim();
    if (!await confirmRemoval({
      title: action + " — " + button.dataset.removal + "?",
      message: button.dataset.effect, keep: button.dataset.keep, action, opener: button
    })) return;
    confirmed = true;
    try {
      button.form.requestSubmit(button);
    } finally {
      confirmed = false;
    }
  });
  button.disabled = false;
}
