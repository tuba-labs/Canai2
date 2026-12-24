import { clearFieldError } from "./field-errors.js";

const mode = document.getElementById("deploymentMode");
if (mode) {
  const interval = document.getElementById("deploymentInterval");
  const duration = document.getElementById("deploymentDuration");
  const command = document.getElementById("deploymentCommand");
  const manual = document.getElementById("manual-hook-schedule");

  function formatInterval() {
    const hours = Math.floor(interval.valueAsNumber / 60);
    const minutes = interval.valueAsNumber % 60;
    const parts = [];
    if (hours) parts.push(hours + (hours === 1 ? " hour" : " hours"));
    if (minutes) parts.push(minutes + (minutes === 1 ? " minute" : " minutes"));
    duration.value = parts.join(" ");
    interval.setAttribute("aria-valuetext", duration.value);
  }

  function render() {
    const selected = mode.querySelector("input:checked")?.value ?? "OFF";
    const enabled = selected !== "OFF";
    for (const row of document.querySelectorAll("[data-deployment-mode]")) {
      row.hidden = row.dataset.deploymentMode === "enabled" ? !enabled
          : row.dataset.deploymentMode !== selected;
      for (const field of row.querySelectorAll("input")) {
        field.disabled = row.hidden;
        if (field.disabled) clearFieldError(field);
      }
    }
    command.required = enabled;
    manual.hidden = !enabled;
    formatInterval();
  }

  mode.addEventListener("change", render);
  mode.form.addEventListener("reset", () => queueMicrotask(render));
  interval.addEventListener("input", formatInterval);
  window.addEventListener("pageshow", render);
  render();
}
