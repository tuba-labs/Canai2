for (const input of document.querySelectorAll("[data-board-field]")) {
  const help = document.getElementById(`${input.id}-help`);
  const error = document.getElementById(`${input.id}-error`);

  function showValidity() {
    const message = input.validity.patternMismatch ? input.title : input.validationMessage;
    const invalid = message !== "";
    if (error.textContent !== message) {
      error.textContent = message;
    }
    error.hidden = !invalid;
    help.hidden = invalid;
    input.setAttribute("aria-invalid", String(invalid));
    input.setAttribute("aria-describedby", invalid ? error.id : help.id);
  }

  input.addEventListener("input", showValidity);
  input.addEventListener("invalid", showValidity);
}
