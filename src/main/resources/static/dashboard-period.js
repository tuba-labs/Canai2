const byId = id => document.getElementById(id);
const form = byId("selection");

export function selectionParams() {
  const custom = form.elements.range.value === "custom";
  byId("custom").hidden = !custom;
  for (const input of byId("custom").querySelectorAll("input")) input.disabled = !custom;
  const params = new URLSearchParams(new FormData(form));
  if (custom) {
    for (const key of ["from", "to"]) params.set(key, form.elements[key].valueAsNumber);
  }
  return params;
}

export function bindPeriod(refresh) {
  form.elements.from.value = new Date(Date.now() - 86_400_000).toISOString().slice(0, 16);
  form.elements.to.value = new Date(Date.now() + 60000).toISOString().slice(0, 16);
  form.onchange = refresh;
  form.onsubmit = event => { event.preventDefault(); refresh(); };
  byId("refresh").onclick = refresh;
  refresh();
}
