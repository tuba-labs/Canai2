const type = document.getElementById("ticket-type");
const scope = document.getElementById("maintenance-scope");
const file = document.getElementById("maintenance-file");

function updateScope() {
  const maintenance = type.value === "MAINTENANCE";
  const yolo = type.value === "YOLO";
  document.querySelector("[data-yolo-only]").hidden = !yolo;
  const ready = document.querySelector("[data-ticket-ready]");
  ready.hidden = yolo;
  ready.querySelector("input").disabled = yolo;
  const needsFile = maintenance && ["REPOSITORY", "LOCAL_FILESYSTEM"].includes(scope.value);
  document.querySelector("[data-maintenance-only]").hidden = !maintenance;
  document.querySelector("[data-maintenance-file]").hidden = !needsFile;
  file.disabled = !needsFile;
  file.required = needsFile;
  scope.disabled = !maintenance;
  for (const row of document.querySelectorAll("[data-implementation-only]")) {
    row.hidden = maintenance || yolo;
    row.querySelector("input").disabled = maintenance || yolo;
  }
}

type.addEventListener("change", updateScope);
scope.addEventListener("change", updateScope);
updateScope();
