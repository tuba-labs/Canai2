import { clearSubmission } from "./form-errors.js";

const dialog = document.querySelector(".rc dialog");
const form = dialog.querySelector("form");
const fields = form.elements;
const cancel = form.querySelector("button[type=button]");
const confirm = form.querySelector(".primary-action");
for (const button of document.querySelectorAll(".rc button[data-command]")) {
  button.addEventListener("click", () => {
    form.reset();
    clearSubmission(form);
    const card = button.closest(".rc-card");
    const check = button.closest(".rc-check");
    const command = button.dataset.command;
    const decision = command === "APPROVE" || command === "REJECT";
    fields.command.value = command;
    fields.member.value = card?.dataset.member || "";
    fields.goal.value = check?.dataset.goal || "";
    fields.mode.value = button.dataset.mode || "";
    form.dataset.submitProgress = command === "AI" ? "Testing the captured commit…" : "";
    dialog.querySelector("#rc-action").textContent = button.textContent;
    dialog.querySelector("#rc-target").textContent = check?.querySelector("strong").textContent
      || card?.querySelector("strong").textContent
      || document.querySelector(".rc h1").textContent;
    dialog.querySelector("#rc-scope").hidden = command !== "AI";
    dialog.querySelector("#rc-comment").hidden = command === "AI";
    dialog.querySelector("#rc-reject").hidden = command !== "REJECT";
    dialog.querySelector("#rc-approve").hidden = command !== "APPROVE";
    dialog.querySelector("#rc-warnings").hidden = !decision;
    confirm.textContent = button.textContent;
    confirm.classList.toggle("ticket-delete-submit", command === "REJECT" || command === "FAIL");
    cancel.autofocus = decision || command === "ACCEPT_AI" || command === "FAIL";
    dialog.showModal();
  });
}
cancel.addEventListener("click", () => dialog.close());
const target = document.getElementById(location.hash.slice(1));
if (target?.matches(".rc-card")) target.querySelector("details").open = true;
