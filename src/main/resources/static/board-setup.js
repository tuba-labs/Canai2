import { clearFieldError } from "./field-errors.js";
import { choiceInput, choiceValue, renderAdaptiveChoice } from "./single-choice.js";

const source = document.querySelector("[data-source]");
if (source) {
  const branch = renderAdaptiveChoice(document.getElementById("testing"));
  const startingPoint = renderAdaptiveChoice(document.getElementById("source"));
  const name = document.querySelector("[name=newTesting]");
  function updateBranches() {
    const creating = choiceValue(branch) === "";
    name.hidden = name.disabled = !creating;
    name.required = creating;
    source.hidden = startingPoint.disabled = !creating;
    if (!creating) {
      clearFieldError(name);
      for (const field of startingPoint.querySelectorAll("input")) clearFieldError(field);
      clearFieldError(startingPoint);
    }
    const selected = startingPoint.matches("select")
      ? startingPoint.selectedOptions[0] : choiceInput(startingPoint);
    source.querySelector("[data-commit-display]").textContent = selected?.dataset.commit ?? "";
  }
  source.closest("form").addEventListener("change", updateBranches);
  source.closest("form").addEventListener("reset", () => queueMicrotask(updateBranches));
  window.addEventListener("pageshow", updateBranches);
  updateBranches();
}

const empty = document.querySelector('form[data-empty="true"]');
if (empty) {
  const categories = empty.querySelector("#CATEGORY");
  const others = empty.querySelectorAll('input[name="choices"]:not(#CATEGORY)');
  empty.addEventListener("change", event => {
    if (event.target === categories && !categories.checked) {
      others.forEach(input => input.checked = false);
    } else if ([...others].some(input => input.checked)) {
      categories.checked = true;
      clearFieldError(categories);
    }
  });
}
