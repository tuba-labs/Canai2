const provider = document.querySelector("#provider");
const form = provider.form;
const access = form.querySelectorAll("[data-for] input");
const matrix = [...form.querySelectorAll('[data-for="Matrix"] input')]
  .filter(input => input.name !== "trustAllDevices");
const session = form.querySelector("#matrix-session");
const bot = form.querySelector("#bot-connection");

const connect = form.querySelector("#matrix-connect");
const initial = provider.dataset.saved === "Matrix" ? session?.dataset.saved || "" : "password";
if (session) session.value = initial;

function hasSavedAccess() {
  return provider.value !== "" && provider.value === provider.dataset.saved &&
    (provider.value !== "Matrix" || !session || session.value === (session.dataset.saved || ""));
}

function updateMatrixRequirements() {
  const changed = matrix.some(input => !input.disabled &&
    (input.type === "checkbox" ? input.checked : input.value.trim()));
  const required = provider.value === "Matrix" && (!hasSavedAccess() || changed);
  for (const input of matrix) {
    input.required = input.type !== "checkbox" && !input.disabled && required;
    if (!input.required) input.removeAttribute("aria-invalid");
  }
  if (connect) {
    connect.hidden = !required || !session.value;
    // Keep Enter mapped to Save when the connection action is hidden.
    const button = connect.querySelector('[value="CONNECT"]');
    button.type = connect.hidden ? "button" : "submit";
    button.disabled = connect.hidden;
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
    const mode = !session.value ? "manual" :
      ["password", "token"].includes(session.value) ? session.value : "saved";
    for (const row of form.querySelectorAll("[data-mode]")) {
      row.hidden = !row.dataset.mode.split(" ").includes(mode);
    }
  }
  const channel = type === "Discord" || type === "Slack";
  if (bot) {
    bot.disabled = !channel;
    for (const option of bot.options) {
      option.hidden = !!option.value && option.dataset.provider !== type;
      option.disabled = option.hidden;
    }
    form.querySelector("#credential-row").hidden = channel && !!bot.value;
  }
  for (const input of access) {
    input.disabled = !!input.closest("[hidden]");
  }
  const address = form.querySelector("#address");
  address.inputMode = type === "Discord" ? "numeric" : "text";
  address.required = channel && !saved;
  form.querySelector("#credential").required = channel && !bot?.value &&
    (!saved || !!bot?.dataset.saved && !form.querySelector("[name=clear]")?.checked);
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
  if (session) session.value = initial;
  if (bot) bot.value = hasSavedAccess() ? bot.dataset.saved || "" : "";
  resetAccess(access);
});
bot?.addEventListener("change", () => {
  resetAccess([...form.querySelectorAll("#credential-row input")]);
});
form.querySelector("[name=clear]")?.addEventListener("change", showProvider);
session?.addEventListener("change", () => {
  const keepServer = ["password", "token"].includes(session.value);
  resetAccess(matrix.filter(field =>
    !keepServer || !["homeserver", "sender", "room"].includes(field.name)));
});
form.querySelector("#reconnect")?.addEventListener("click", () => {
  session.value = "password";
  resetAccess(matrix);
  form.querySelector("#homeserver").focus();
});
if (session) {
  form.querySelector("#room").addEventListener("input", () => {
    form.querySelector("[name=allowPlain]").checked = false;
  });
}
form.addEventListener("formdata", () => {
  form.querySelector("#credential").value = "";
  for (const field of matrix) {
    if (field.type === "password") field.value = "";
  }
});
for (const input of matrix) input.addEventListener("input", updateMatrixRequirements);
form.addEventListener("invalid", event => event.target.setAttribute("aria-invalid", "true"), true);
form.addEventListener("input", event => event.target.removeAttribute("aria-invalid"));
showProvider();
