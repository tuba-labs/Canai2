import { mutate } from "./restart.js";
import { readOperation } from "./operation-stream.js";

function setupPricing(form) {
  const { harness, model, input, cached, output } = form.elements;
  const options = Array.from(model.options);
  const suggest = form.querySelector("button[type=button]");
  const status = form.querySelector('[role="status"]');
  const progress = form.querySelector("progress");
  const source = form.querySelector("a");

  function showRates(rates) {
    input.value = rates.input;
    cached.value = rates.cached;
    output.value = rates.output;
  }

  function selectModel() {
    showRates(model.selectedOptions[0].dataset);
    source.hidden = true;
    status.textContent = "";
  }

  function selectHarness() {
    model.replaceChildren(...options.filter(option => option.dataset.harness === harness.value));
    model.selectedIndex = 0;
    selectModel();
  }

  function update(percent, message) {
    if (percent === null) progress.removeAttribute("value");
    else progress.value = percent;
    status.textContent = message;
  }

  async function request(preview) {
    const body = new FormData(form);
    const controls = form.querySelectorAll("button, input, select");
    for (const control of controls) control.disabled = true;
    source.hidden = true;
    progress.hidden = !preview;
    status.classList.remove("field-error");
    update(null, preview ? "Checking subscription and rates…" : "Saving…");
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
        const response = await mutate(form.action, { method: "POST", body });
        if (!response.headers.get("Content-Type")?.startsWith("text/plain")) {
          throw new Error("Could not save rates. Reopen App settings.");
        }
        const message = await response.text();
        if (!response.ok) throw new Error(message);
        for (const field of [input, cached, output]) {
          model.selectedOptions[0].dataset[field.name] = field.value;
        }
        status.textContent = message;
      }
    } catch (error) {
      status.classList.add("field-error");
      status.textContent = error.message;
    } finally {
      progress.hidden = true;
      for (const control of controls) control.disabled = false;
    }
  }

  harness.addEventListener("change", selectHarness);
  model.addEventListener("change", selectModel);
  suggest.addEventListener("click", () => request(true));
  form.addEventListener("submit", event => {
    event.preventDefault();
    request(false);
  });
  selectHarness();
}

const pricing = document.getElementById("model-pricing");
if (pricing) setupPricing(pricing);
