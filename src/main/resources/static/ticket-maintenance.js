import { choiceValue, renderChoice } from "./single-choice.js";
import { setupSubtasks } from "./ticket-subtasks.js";

const type = renderChoice(document.getElementById("ticket-type"));
const scope = renderChoice(document.getElementById("maintenance-scope"));
renderChoice(document.getElementById("ticket-priority"));
document.getElementById("card-color")?.setAttribute("aria-describedby", "ticket-color-help");
const file = document.getElementById("maintenance-file");
const list = document.querySelector("[data-sequential]");
if (list) setupSubtasks(list);

function updateScope() {
  const selected = choiceValue(type);
  if (list) {
    list.hidden = selected !== "SEQUENTIAL";
    list.querySelector("#subtasks").disabled = list.hidden;
  }
  const maintenance = selected === "MAINTENANCE";
  const micro = selected === "MICRO_IMPLEMENTATION";
  const feature = selected === "TEST_FEATURE";
  document.querySelector("[data-feature-only]").hidden = !feature;
  document.querySelector("[data-micro-only]").hidden = !micro;
  const yolo = selected === "YOLO";
  const warning = document.querySelector("[data-yolo-only]");
  if (warning) {
    warning.hidden = !yolo;
    const field = type.querySelector('input[value="YOLO"]') ?? type;
    if (yolo) field.setAttribute("aria-describedby", warning.id);
    else field.removeAttribute("aria-describedby");
  }
  const ready = document.querySelector("[data-ticket-ready]");
  const dreaming = selected === "DREAMING";
  if (ready) {
    ready.hidden = yolo || dreaming;
    ready.querySelector("input").disabled = ready.hidden;
  }
  const needsFile = maintenance && ["REPOSITORY", "LOCAL_FILESYSTEM"].includes(choiceValue(scope));
  document.querySelector("[data-maintenance-only]").hidden = !maintenance;
  document.querySelector("[data-maintenance-file]").hidden = !needsFile;
  file.disabled = !needsFile;
  file.required = needsFile;
  scope.disabled = !maintenance;
  for (const row of document.querySelectorAll("[data-implementation-only]")) {
    const design = row.hasAttribute("data-skip-design");
    row.hidden = maintenance || dreaming || yolo || (micro && design) || (feature && !design);
    row.querySelector("input").disabled = row.hidden;
  }
  for (const field of document.querySelectorAll('[name^="designEngine."]')) {
    (field.closest(".segments") ?? field).disabled = micro;
  }
}

const form = document.getElementById("ticket-editor");
if (!form.classList.contains("ticket-editor-readonly")) {
  type.addEventListener("change", updateScope);
  scope.addEventListener("change", updateScope);
  form.addEventListener("reset", () => queueMicrotask(updateScope));
  updateScope();
}
