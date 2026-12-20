const provider = document.querySelector("#provider");
const form = provider.form;
const access = form.querySelectorAll("[data-for] input");
const matrix = [...form.querySelectorAll('[data-for="Matrix"] input')];
const session = form.querySelector("#matrix-session");

function hasSavedAccess() {
  return provider.value !== "" && provider.value === provider.dataset.saved &&
    (provider.value !== "Matrix" || !session || session.value === (session.dataset.saved || ""));
}

function updateMatrixRequirements() {
  const required = provider.value === "Matrix" &&
    (!hasSavedAccess() || matrix.some(input => !input.disabled && input.value.trim()));
  for (const input of matrix) {
    input.required = !input.disabled && required;
    if (!input.required) input.removeAttribute("aria-invalid");
  }
}

function showProvider() {
  const saved = hasSavedAccess();
  const type = ["", "Matrix", "Discord", "Slack", "Simulation"].includes(provider.value)
    ? provider.value : "other";
  for (const item of form.querySelectorAll("[data-for], [data-saved-only]")) {
    item.hidden = (item.hasAttribute("data-for") && !item.dataset.for.split(" ").includes(type))
      || (item.hasAttribute("data-saved-only") && !saved);
  }
  if (session) {
    session.disabled = type !== "Matrix";
    for (const row of form.querySelectorAll("[data-manual]")) row.hidden = !!session.value;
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

function resetAccess(inputs) {
  for (const input of inputs) {
    if (input.type === "checkbox") input.checked = false;
    else input.value = "";
    input.removeAttribute("aria-invalid");
  }
  form.querySelector("[data-submit-error]")?.remove();
  showProvider();
}

provider.addEventListener("change", () => {
  if (session) session.value = session.dataset.saved || "";
  resetAccess(access);
});
session?.addEventListener("change", () => resetAccess(matrix));
for (const input of matrix) input.addEventListener("input", updateMatrixRequirements);
form.addEventListener("invalid", event => event.target.setAttribute("aria-invalid", "true"), true);
form.addEventListener("input", event => event.target.removeAttribute("aria-invalid"));
showProvider();
