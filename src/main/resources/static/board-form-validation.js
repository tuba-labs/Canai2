import { clearFieldError, showFieldError } from "./field-errors.js";

for (const input of document.querySelectorAll("[data-board-field]")) {
  const error = document.getElementById(`${input.id}-error`);

  function showValidity() {
    const message = input.validity.patternMismatch ? input.title : input.validationMessage;
    if (message) showFieldError(input, message, error);
    else clearFieldError(input);
  }

  input.addEventListener("input", showValidity);
  input.addEventListener("invalid", showValidity);
}
