import { disableFor } from "./button-state.js";
import { clearFieldError, revealError, showFieldError } from "./field-errors.js";
import { beginModal } from "./modal-progress.js";
import { mutate } from "./restart.js";
import { readOperation } from "./operation-stream.js";
import { choiceValue, renderAdaptiveChoice } from "./single-choice.js";

function setupPricing(form) {
  const { model: sourceList, input, cached, output } = form.elements;
  const harness = renderAdaptiveChoice(form.elements.harness);
  const options = Array.from(sourceList.options);
  let model = sourceList;
  let selected;
  const suggest = form.querySelector("button[type=button]");
  const status = form.querySelector('[role="status"]');
  const source = form.querySelector("a");

  function showRates(rates) {
    for (const field of [input, cached, output]) clearFieldError(field);
    input.value = rates.input;
    cached.value = rates.cached;
    output.value = rates.output;
  }

  function selectModel() {
    selected = options.find(option => option.dataset.harness === choiceValue(harness)
      && option.value === choiceValue(model));
    showRates(selected.dataset);
    source.hidden = true;
    status.textContent = "";
  }

  function selectHarness() {
    const list = sourceList.cloneNode(false);
    list.append(...options.filter(option => option.dataset.harness === choiceValue(harness)));
    list.selectedIndex = 0;
    model = renderAdaptiveChoice(list, model, undefined, list.value);
    model.addEventListener("change", selectModel);
    selectModel();
  }

  async function request(preview) {
    if (suggest.disabled) return;
    let issue;
    const body = new FormData(form);
    const { finish, update } = beginModal(preview ? "Checking subscription and rates…" : "Saving pricing…");
    const controls = form.querySelectorAll("button:enabled, input:enabled, select:enabled");
    for (const control of controls) {
      if (control.matches("button")) disableFor(control, "Wait for the pricing request to finish.");
      else control.disabled = true;
    }
    source.hidden = true;
    status.classList.remove("field-error");
    status.textContent = "";
    try {
      if (preview) {
        for (const field of [input, cached, output]) body.delete(field.name);
        const response = await mutate(form.dataset.suggest,
          { method: "POST", body, localProgress: true }, true);
        const result = await readOperation(response, update);
        showRates(result.rates);
        source.href = result.source;
        source.textContent = result.source;
        source.hidden = false;
        status.textContent = "Preview only. Edit rates or save to apply them.";
      } else {
        const response = await mutate(form.action, { method: "POST", body, localProgress: true });
        const message = await response.text();
        if (!response.headers.get("Content-Type")?.startsWith("text/plain")) {
          throw new Error("Could not confirm the save. Check pricing before retrying.");
        }
        if (!response.ok) {
          const name = response.headers.get("X-Canai-Field");
          const field = name && [...controls].find(control => control.name === name);
          if (field) {
            issue = { field, message };
            return;
          }
          throw new Error(message);
        }
        for (const field of [input, cached, output]) {
          selected.dataset[field.name] = field.value;
        }
        status.textContent = message;
      }
    } catch (error) {
      status.classList.add("field-error");
      status.textContent = !preview && error instanceof TypeError
        ? "Could not confirm the save. Check pricing before retrying." : error.message;
    } finally {
      for (const control of controls) {
        if (control.matches("button")) disableFor(control);
        else control.disabled = false;
      }
      finish();
      if (issue) {
        showFieldError(issue.field, issue.message);
        revealError(issue.field);
      }
    }
  }

  harness.addEventListener("change", selectHarness);
  form.addEventListener("reset", () => queueMicrotask(selectHarness));
  suggest.addEventListener("click", () => request(true));
  form.addEventListener("submit", event => {
    event.preventDefault();
    request(false);
  });
  selectHarness();
}

const pricing = document.getElementById("model-pricing");
if (pricing) setupPricing(pricing);
