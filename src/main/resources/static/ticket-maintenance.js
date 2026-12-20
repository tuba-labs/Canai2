const type = document.getElementById("ticket-type");
const scope = document.getElementById("maintenance-scope");
const file = document.getElementById("maintenance-file");

function updateScope() {
  const maintenance = type.value === "MAINTENANCE";
  const needsFile = maintenance && ["REPOSITORY", "LOCAL_FILESYSTEM"].includes(scope.value);
  document.querySelector("[data-maintenance-only]").hidden = !maintenance;
  document.querySelector("[data-maintenance-file]").hidden = !needsFile;
  file.disabled = !needsFile;
  file.required = needsFile;
  scope.disabled = !maintenance;
  for (const row of document.querySelectorAll("[data-implementation-only]")) {
    row.hidden = maintenance;
    row.querySelector("input").disabled = maintenance;
  }
}

type.addEventListener("change", updateScope);
scope.addEventListener("change", updateScope);
updateScope();
