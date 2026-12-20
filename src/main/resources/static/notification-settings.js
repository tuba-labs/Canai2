const provider = document.querySelector("#provider");
const form = provider.form;
const access = form.querySelectorAll("[data-for] input");
const matrix = [...form.querySelectorAll('[data-for="Matrix"] input')];

function updateMatrixRequirements() {
  const required = provider.value === "Matrix" &&
    (provider.dataset.saved !== "Matrix" || matrix.some(input => input.value.trim()));
  for (const input of matrix) {
    input.required = required;
    if (!required) input.removeAttribute("aria-invalid");
  }
}

function showProvider() {
  const saved = provider.value !== "" && provider.value === provider.dataset.saved;
  const type = ["", "Matrix", "Discord", "Slack", "Simulation"].includes(provider.value)
    ? provider.value : "other";
  for (const item of form.querySelectorAll("[data-for], [data-saved-only]")) {
    item.hidden = (item.hasAttribute("data-for") && !item.dataset.for.split(" ").includes(type))
      || (item.hasAttribute("data-saved-only") && !saved);
  }
  for (const input of access) {
    input.disabled = !!input.closest("[hidden]");
  }
  const address = form.querySelector("#address");
  address.inputMode = type === "Discord" ? "numeric" : "text";
  const requireBot = !saved && (type === "Discord" || type === "Slack");
  address.required = requireBot;
  form.querySelector("#credential").required = requireBot;
  updateMatrixRequirements();
}

provider.addEventListener("change", () => {
  for (const input of access) {
    if (input.type === "checkbox") input.checked = false;
    else input.value = "";
    input.removeAttribute("aria-invalid");
  }
  form.querySelector("[data-submit-error]")?.remove();
  showProvider();
});
for (const input of matrix) input.addEventListener("input", updateMatrixRequirements);
form.addEventListener("invalid", event => event.target.setAttribute("aria-invalid", "true"), true);
form.addEventListener("input", event => event.target.removeAttribute("aria-invalid"));
showProvider();
