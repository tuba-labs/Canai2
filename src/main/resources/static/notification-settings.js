import { clearFieldError } from "./field-errors.js";
import { choiceValue, renderAdaptiveChoice } from "./single-choice.js";

const source = document.querySelector("#provider");
const form = source.form;
// Capture the access fields before replacing choice lists with radios.
const access = form.querySelectorAll("[data-for] input");
const matrix = [...form.querySelectorAll('[data-for="Matrix"] input')]
  .filter(input => input.name !== "trustAllDevices");
const provider = source.matches("select") ? renderAdaptiveChoice(source) : source;
const session = choice("#matrix-session");
const bot = choice("#bot-connection");
const connect = form.querySelector("#matrix-connect");
const saves = form.querySelectorAll('button[value="SAVE"]');
const initial = value(session);

if (connect) {
  // Leave Connect first in the submit order so Enter still connects when available.
  const [top, bottom] = saves;
  top.type = "button";
  top.addEventListener("click", () => form.requestSubmit(bottom));
}

function choice(selector) {
  const list = form.querySelector(selector);
  return list && renderAdaptiveChoice(list);
}

function value(control) {
  return control?.matches(".segments") ? choiceValue(control) ?? "" : control?.value;
}

function select(control, selected) {
  if (!control) return;
  if (control.matches("select")) {
    control.value = selected;
    clearFieldError(control);
  } else {
    for (const input of control.elements) input.checked = input.value === selected;
    clearFieldError(control.elements[0]);
  }
}

function hasSavedAccess() {
  const current = value(provider);
  return current !== "" && current === provider.dataset.saved &&
    (current !== "Matrix" || !session || value(session) === (session.dataset.saved || ""));
}

function updateMatrixRequirements() {
  const changed = matrix.some(input => !input.disabled &&
    (input.type === "checkbox" ? input.checked : input.value.trim()));
  const required = value(provider) === "Matrix" && (!hasSavedAccess() || changed);
  for (const input of matrix) {
    input.required = input.type !== "checkbox" && !input.disabled && required;
    if (!input.required && !input.value) clearFieldError(input);
  }
  if (connect) {
    connect.hidden = !required || !value(session);
    // Keep Enter mapped to Save when the connection action is hidden.
    const button = connect.querySelector('[value="CONNECT"]');
    button.type = connect.hidden ? "button" : "submit";
    button.disabled = connect.hidden;
    for (const save of saves) {
      save.classList.toggle("primary-action", connect.hidden);
      save.classList.toggle("secondary-action", !connect.hidden);
    }
  }
}

function showProvider() {
  const saved = hasSavedAccess();
  const current = value(provider);
  const type = ["", "Matrix", "Discord", "Slack", "Simulation"].includes(current)
    ? current : "other";
  for (const item of form.querySelectorAll("[data-for], [data-saved-only]")) {
    item.hidden = (item.hasAttribute("data-for") && !item.dataset.for.split(" ").includes(type))
      || (item.hasAttribute("data-saved-only") && !saved);
  }
  if (session) {
    session.disabled = type !== "Matrix";
    const sender = value(session);
    const mode = !sender ? "manual" : ["password", "token"].includes(sender) ? sender : "saved";
    for (const row of form.querySelectorAll("[data-mode]")) {
      row.hidden = !row.dataset.mode.split(" ").includes(mode);
    }
  }
  const channel = type === "Discord" || type === "Slack";
  if (bot) {
    bot.disabled = !channel;
    for (const option of bot.options ?? bot.elements) {
      const hidden = !!option.value && option.dataset.provider !== type;
      (option.labels?.[0] ?? option).hidden = hidden;
      option.disabled = hidden;
    }
    form.querySelector("#credential-row").hidden = channel && !!value(bot);
  }
  for (const input of access) {
    input.disabled = !!input.closest("[hidden]");
  }
  const address = form.querySelector("#address");
  address.inputMode = type === "Discord" ? "numeric" : "text";
  address.required = channel && !saved;
  const credential = form.querySelector("#credential");
  credential.required = channel && !value(bot) &&
    (!saved || !!bot?.dataset.saved && !form.querySelector("[name=clear]")?.checked);
  if (!credential.required && !credential.value) clearFieldError(credential);
  updateMatrixRequirements();
}

function resetAccess(inputs) {
  for (const input of inputs) {
    if (input.type === "checkbox") input.checked = false;
    else input.value = "";
    clearFieldError(input);
  }
  form.querySelector("[data-submit-error]")?.remove();
  showProvider();
}

provider.addEventListener("change", () => {
  select(session, initial);
  if (bot) select(bot, hasSavedAccess() ? bot.dataset.saved || "" : "");
  resetAccess(access);
});
bot?.addEventListener("change", () => {
  resetAccess([...form.querySelectorAll("#credential-row input")]);
});
form.querySelector("[name=clear]")?.addEventListener("change", showProvider);
session?.addEventListener("change", () => {
  const keepServer = ["password", "token"].includes(value(session));
  resetAccess(matrix.filter(field =>
    !keepServer || !["homeserver", "sender", "room"].includes(field.name)));
});
form.querySelector("#reconnect")?.addEventListener("click", () => {
  select(session, "password");
  resetAccess(matrix);
  form.querySelector("#homeserver").focus();
});
if (session) {
  form.querySelector("#room").addEventListener("input", () => {
    form.querySelector("[name=allowPlain]").checked = false;
  });
}
form.addEventListener("reset", () => queueMicrotask(showProvider));
for (const input of matrix) input.addEventListener("input", updateMatrixRequirements);
showProvider();
