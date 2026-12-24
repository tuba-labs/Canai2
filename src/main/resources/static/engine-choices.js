import { choiceValue, renderAdaptiveChoice } from "./single-choice.js";

const engines = new WeakMap();

export function engineChoices(form, name) {
  const field = form.querySelector('[name="' + name + '.harness"]');
  return engines.get(field.closest(".engine-inputs"));
}

export function setupEngines() {
  const chat = document.querySelector("#investigation-engine select[name=model]");
  if (chat) renderAdaptiveChoice(chat);
  const catalog = document.getElementById("harness-model-options");
  if (!catalog) return;
  const models = new Map(Array.from(catalog.content.querySelectorAll("select"), group => [
    group.dataset.harness, Array.from(group.options, option => option.value)
  ]));
  for (const group of document.querySelectorAll(".engine-inputs")) {
    engines.set(group, setupEngine(group, models));
  }
}

function setupEngine(group, models) {
  const source = group.querySelector("select[name$='.harness']");
  const field = group.querySelector("[data-engine-model]");
  const effort = group.querySelector("select[name$='.effort']");
  let harness = renderAdaptiveChoice(source);
  const help = group.querySelector("[data-search-description]");
  let model;

  function showModels(value, keepSaved) {
    const available = models.get(choiceValue(harness) || harness.dataset.defaultHarness) ?? [];
    const list = document.createElement("select");
    list.id = field.id;
    list.name = field.name;
    list.disabled = (model ?? field).disabled;
    if (help) list.setAttribute("aria-describedby", help.id);
    if (!model && field.hasAttribute("aria-invalid")) {
      list.setAttribute("aria-invalid", "true");
      list.setAttribute("aria-describedby", field.getAttribute("aria-describedby"));
    }
    list.add(new Option("Tool default", ""));
    for (const name of available) list.add(new Option(name, name));
    if (value && keepSaved && !available.includes(value)) list.add(new Option(value, value));
    list.value = value || "";
    if (list.selectedIndex < 0) list.selectedIndex = 0;
    list.selectedOptions[0].defaultSelected = true;
    model = renderAdaptiveChoice(list, model ?? field, undefined, list.value);
  }

  showModels(field.value, true);
  group.addEventListener("change", event => {
    if (harness.contains(event.target)) showModels(choiceValue(model), false);
  });
  effort.form.addEventListener("reset", event => queueMicrotask(() => {
    if (!event.defaultPrevented) showModels(field.value, true);
  }));

  return {
    read: () => ({ harness: choiceValue(harness), model: choiceValue(model), effort: effort.value }),
    harnessName: id => [...source.options].find(option => option.value === id)?.label ?? id,
    effortName: id => [...effort.options].find(option => option.value === (id || ""))?.label ?? id,
    set disabled(locked) {
      harness.disabled = model.disabled = effort.disabled = locked;
    },
    apply(value) {
      const list = source.cloneNode(true);
      if (value.harness && ![...list.options].some(option => option.value === value.harness)) {
        list.add(new Option(value.harness, value.harness));
      }
      list.disabled = harness.disabled;
      list.removeAttribute("aria-invalid");
      if (help) list.setAttribute("aria-describedby", help.id);
      else list.removeAttribute("aria-describedby");
      list.value = value.harness ?? "";
      harness = renderAdaptiveChoice(list, harness, undefined, choiceValue(list));
      showModels(value.model, true);
      effort.value = value.effort ?? "";
      group.dispatchEvent(new Event("change", { bubbles: true }));
    }
  };
}
