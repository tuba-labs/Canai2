const dialog = document.querySelector(".rc dialog");
const form = dialog.querySelector("form");
const fields = form.elements;
for (const button of document.querySelectorAll(".rc button[data-command]")) {
  button.addEventListener("click", () => {
    form.reset();
    const card = button.closest(".rc-card");
    const check = button.closest(".rc-check");
    const command = button.dataset.command;
    const decision = command === "APPROVE" || command === "REJECT";
    fields.command.value = command;
    fields.member.value = card?.dataset.member || "";
    fields.goal.value = check?.dataset.goal || "";
    fields.mode.value = button.dataset.mode || "";
    dialog.querySelector("#rc-action").textContent = button.textContent;
    dialog.querySelector("#rc-target").textContent = check?.querySelector("strong").textContent
      || card?.querySelector("strong").textContent
      || document.querySelector(".rc h1").textContent;
    dialog.querySelector("#rc-scope").hidden = command !== "AI";
    dialog.querySelector("#rc-comment").hidden = command === "AI";
    dialog.querySelector("#rc-warnings").hidden = !decision;
    dialog.querySelector("button[type=submit]").textContent = button.textContent;
    dialog.showModal();
  });
}
dialog.querySelector("button[type=button]").addEventListener("click", () => dialog.close());
form.addEventListener("submit", () => {
  if (fields.command.value === "AI") dialog.querySelector("#rc-target").textContent = "Testing the captured commit…";
});
const target = document.getElementById(location.hash.slice(1));
if (target?.matches(".rc-card")) target.querySelector("details").open = true;
