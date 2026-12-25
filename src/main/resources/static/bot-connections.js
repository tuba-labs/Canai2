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

// The read-only provider precedes the first editable field. Linked destinations
// can extend the distance from that field to Save by several screens.
if (provider.disabled) {
  const name = token.form.elements.namedItem("name");
  const save = token.form.querySelector('button[value="SAVE"]');
  const actions = document.createElement("div");
  actions.className = "settings-actions settings-actions-top";
  actions.append(save.cloneNode(true));

  function placeSave() {
    const height = save.getBoundingClientRect().bottom - name.getBoundingClientRect().top;
    if (height > document.documentElement.clientHeight) {
      if (!actions.isConnected) name.closest(".settings-row").before(actions);
    } else {
      actions.remove();
    }
  }

  new ResizeObserver(placeSave).observe(token.form);
  window.addEventListener("resize", placeSave);
}
