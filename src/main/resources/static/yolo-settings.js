import { disableFor } from "./button-state.js";
const enabled = document.getElementById("yolo-enabled");
const planning = document.getElementById("yolo-planning");
const saves = enabled.form.querySelectorAll(".save-yolo");

function update() {
  planning.disabled = !enabled.checked;
  const unchanged = enabled.checked === enabled.defaultChecked
      && (planning.disabled || planning.checked === planning.defaultChecked);
  for (const save of saves) disableFor(save, unchanged && "No changes to save.");
}

for (const field of [enabled, planning]) {
  if (field.hasAttribute("data-draft")) field.checked = field.dataset.draft === "true";
}
enabled.form.addEventListener("reset", () => queueMicrotask(update));
enabled.addEventListener("change", update);
planning.addEventListener("change", update);
update();
