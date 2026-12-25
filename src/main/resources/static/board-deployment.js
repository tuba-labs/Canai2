import { clearFieldError } from "./field-errors.js";

const triggers = document.getElementById("deploymentMode");
if (triggers) {
  const merge = document.getElementById("deploymentOnMerge");
  const cron = document.getElementById("deploymentOnCron");
  const manualFilter = document.getElementById("manualOnlyNew");
  const command = document.getElementById("deploymentCommand");
  const pause = document.getElementById("manual-hook-schedule");

  function render() {
    for (const toggle of triggers.querySelectorAll("[aria-controls]")) {
      const options = document.getElementById(toggle.getAttribute("aria-controls"));
      options.hidden = !toggle.checked;
      for (const field of options.querySelectorAll("input")) {
        field.disabled = options.hidden;
        if (field.disabled) clearFieldError(field);
      }
    }
    document.getElementById("deploymentCron").required = cron.checked;
    const automatic = merge.checked || cron.checked;
    command.required = automatic || (!manualFilter.disabled && manualFilter.checked);
    if (!command.required && !command.value) clearFieldError(command);
    pause.hidden = !automatic;
  }

  triggers.addEventListener("change", render);
  command.form.addEventListener("reset", () => queueMicrotask(render));
  window.addEventListener("pageshow", render);
  render();
}
