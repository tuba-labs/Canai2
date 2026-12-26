import { disableFor } from "./button-state.js";
import { confirmRemoval } from "./dialogs.js";
import { choiceValue, renderAdaptiveChoice } from "./single-choice.js";

const starter = document.getElementById("starter");
if (starter) renderAdaptiveChoice(starter);
const form = document.getElementById("template-editor");
const type = renderAdaptiveChoice(form.elements.ticketType);
for (const name of ["priority", "scope", "ready", "skipDesign", "aiTests"]) {
  renderAdaptiveChoice(form.elements[name]);
}

function inclusion(toggle) {
  const fields = toggle.closest(".settings-row").querySelector("fieldset");
  fields.disabled = !toggle.checked;
  if (fields.disabled) fields.title = "Include this field in the template to edit it.";
  else fields.removeAttribute("title");
}
for (const toggle of form.querySelectorAll("[name=included]")) {
  inclusion(toggle);
  toggle.onchange = () => inclusion(toggle);
}
function warning() {
  form.querySelector("[data-yolo-note]").hidden = choiceValue(type) !== "YOLO"
    || type.matches(":disabled");
}
form.addEventListener("change", warning);
form.addEventListener("reset", () => queueMicrotask(() => {
  form.querySelectorAll("[name=included]").forEach(inclusion);
  warning();
}));
warning();
const add = document.getElementById("add-goal");
add.onclick = () => {
  const goal = add.previousElementSibling.cloneNode();
  goal.removeAttribute("id");
  goal.value = "";
  add.before(goal);
  goal.focus();
};
form.addEventListener("submit", () => {
  let index = 0;
  for (const goal of form.querySelectorAll('textarea[name="goals"]')) {
    if (goal.value.trim()) goal.id = "goals-" + index++;
    else goal.removeAttribute("id");
  }
});
const remove = form.querySelector("[data-delete-template]");
if (remove) {
  const savedName = document.querySelector('.template-list a[aria-current="page"]')?.textContent;
  disableFor(remove, !savedName && "Choose a saved template to delete.");
  let confirmed = false;
  form.addEventListener("submit", async event => {
    if (event.submitter !== remove || confirmed) return;
    event.preventDefault();
    if (!await confirmRemoval({
      title: "Delete template “" + savedName + "”?",
      message: "This permanently removes the template from this board. Existing tickets are unchanged.",
      keep: "Keep template", action: "Delete template", opener: remove
    })) return;
    confirmed = true;
    try {
      form.requestSubmit(remove);
    } finally {
      confirmed = false;
    }
  });
}
