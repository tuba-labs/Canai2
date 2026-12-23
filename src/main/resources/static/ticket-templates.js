const form = document.querySelector(".template-page .settings-editor");
for (const toggle of form.querySelectorAll("[name=included]")) {
  const fields = toggle.closest(".settings-row").querySelector("fieldset");
  toggle.onchange = () => fields.disabled = !toggle.checked;
}
function warning() {
  form.querySelector("[data-yolo-note]").hidden = form.elements.ticketType.value !== "YOLO"
    || form.elements.ticketType.matches(":disabled");
}
form.addEventListener("change", warning);
warning();
const add = document.getElementById("add-goal");
add.onclick = () => {
  const goal = add.previousElementSibling.cloneNode();
  goal.value = "";
  add.before(goal);
  goal.focus();
};
form.addEventListener("submit", event => {
  if (event.submitter?.hasAttribute("formaction") && !confirm("Delete this ticket template?")) {
    event.preventDefault();
    event.stopPropagation();
  }
});
