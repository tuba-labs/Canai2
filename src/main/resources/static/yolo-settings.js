const enabled = document.getElementById("yolo-enabled");
const planning = document.getElementById("yolo-planning");
const save = document.getElementById("save-yolo");

function update() {
  planning.disabled = !enabled.checked;
  save.disabled = enabled.checked === enabled.defaultChecked
      && (planning.disabled || planning.checked === planning.defaultChecked);
}

enabled.addEventListener("change", update);
planning.addEventListener("change", update);
update();
