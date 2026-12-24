const type = document.getElementById("ticket-type");
const scope = document.getElementById("maintenance-scope");
const file = document.getElementById("maintenance-file");

function updateScope() {
  const list = document.querySelector("[data-sequential]");
  if (list) {
    list.hidden = type.value !== "SEQUENTIAL";
    list.querySelector("textarea").disabled = list.hidden;
    list.querySelector("textarea").required = !list.hidden;
  }
  const maintenance = type.value === "MAINTENANCE";
  const micro = type.value === "MICRO_IMPLEMENTATION";
  const feature = type.value === "TEST_FEATURE";
  document.querySelector("[data-feature-only]").hidden = !feature;
  document.querySelector("[data-micro-only]").hidden = !micro;
  const yolo = type.value === "YOLO";
  const warning = document.querySelector("[data-yolo-only]");
  if (warning) {
    warning.hidden = !yolo;
    if (yolo) type.setAttribute("aria-describedby", warning.id);
    else type.removeAttribute("aria-describedby");
  }
  const ready = document.querySelector("[data-ticket-ready]");
  const dreaming = type.value === "DREAMING";
  if (ready) {
    ready.hidden = yolo || dreaming;
    ready.querySelector("input").disabled = ready.hidden;
  }
  const needsFile = maintenance && ["REPOSITORY", "LOCAL_FILESYSTEM"].includes(scope.value);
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

type.addEventListener("change", updateScope);
scope.addEventListener("change", updateScope);
updateScope();
