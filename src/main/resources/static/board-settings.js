function enhanceModelPickers() {
  const catalog = document.getElementById("harness-model-options");
  if (!catalog) {
    return;
  }

  const models = new Map(Array.from(catalog.content.querySelectorAll("select"), group => [
    group.dataset.harness,
    Array.from(group.options, option => option.value)
  ]));

  for (const field of document.querySelectorAll("[data-engine-model]")) {
    const harness = field.closest(".engine-settings").querySelector("select[name$='.harness']");
    const picker = document.createElement("select");
    picker.id = field.id;
    picker.name = field.name;
    for (const attribute of ["aria-describedby", "aria-invalid"]) {
      if (field.hasAttribute(attribute)) {
        picker.setAttribute(attribute, field.getAttribute(attribute));
      }
    }

    function showModels(selected, keepSaved) {
      const available = models.get(harness.value || harness.dataset.defaultHarness) ?? [];
      picker.replaceChildren(new Option("Tool default", ""),
          ...available.map(model => new Option(model, model)));
      if (selected && keepSaved && !available.includes(selected)) {
        picker.add(new Option(selected, selected));
      }
      picker.value = Array.from(picker.options).some(option => option.value === selected)
        ? selected : "";
    }

    showModels(field.value, true);
    field.replaceWith(picker);
    harness.addEventListener("change", () => showModels(picker.value, false));
  }
}

function enhanceParallelism(group) {
  const slider = group.querySelector("input[type=range]");
  const output = group.querySelector("output");
  slider.value = slider.getAttribute("aria-invalid") === "true"
    ? output.value : slider.getAttribute("value") || output.value;
  output.value = slider.value;
  slider.addEventListener("input", () => {
    output.value = slider.value;
  });
}

enhanceModelPickers();
document.querySelectorAll("[data-parallelism-slider]").forEach(enhanceParallelism);
