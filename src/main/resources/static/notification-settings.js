const provider = document.querySelector("#provider");
const form = provider.form;
const address = form.querySelector("#address");
const credential = form.querySelector("#credential");

function showProvider() {
  const discord = provider.value === "Discord";
  const simulation = provider.value === "Simulation";
  for (const element of form.querySelectorAll("[data-discord]")) element.hidden = !discord;
  for (const element of form.querySelectorAll("[data-generic]")) element.hidden = discord;
  form.querySelector("[data-simulation]").hidden = !simulation;
  for (const row of form.querySelectorAll("[data-access]")) {
    row.hidden = simulation;
    for (const input of row.querySelectorAll("input")) input.disabled = simulation;
  }
  address.inputMode = discord ? "numeric" : "text";
  address.required = credential.required = discord && provider.dataset.saved !== "Discord";
}

provider.addEventListener("change", () => {
  address.value = "";
  credential.value = "";
  showProvider();
});
showProvider();
