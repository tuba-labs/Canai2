import { clearFieldError } from "./field-errors.js";
import { choiceValue, renderAdaptiveChoice } from "./single-choice.js";

const provider = renderAdaptiveChoice(document.querySelector("#bot-provider"));
const token = document.querySelector("#token");

function showSetup() {
  const current = choiceValue(provider);
  for (const radio of provider.elements) {
    const help = document.getElementById(radio.value.toLowerCase() + "-setup");
    help.hidden = radio.value !== current;
    radio.setAttribute("aria-describedby", help.id);
  }
  token.value = "";
  clearFieldError(token);
}

provider.addEventListener("change", showSetup);
token.form.addEventListener("reset", () => queueMicrotask(showSetup));
showSetup();
