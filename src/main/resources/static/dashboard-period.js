import { clearFieldError, revealError, showFieldError, watchFields } from "./field-errors.js";

const byId = id => document.getElementById(id);
const form = byId("selection");
const {from, to} = form.elements;

function clearPeriod() {
  clearFieldError(from);
  clearFieldError(to);
}

function invalid(field, message) {
  showFieldError(field, message);
  revealError(field);
  return null;
}

export function rejectedPeriod(params) {
  byId("status").textContent = "";
  if (params.get("range") !== "custom") {
    byId("status").textContent = "Select a valid UTC range of up to one year.";
    return;
  }
  if (from.valueAsNumber !== +params.get("from") || to.valueAsNumber !== +params.get("to")) return;
  invalid(to, "Check the UTC dates. Choose an end after the start and at most 366 days later.");
}

export function selectionParams() {
  const custom = form.elements.range.value === "custom";
  clearPeriod();
  byId("custom").hidden = !custom;
  from.disabled = to.disabled = !custom;
  const params = new URLSearchParams(new FormData(form));
  if (custom) {
    if (!form.checkValidity()) return null;
    const start = from.valueAsNumber;
    const end = to.valueAsNumber;
    // DashboardPeriod caps future end times at the time of the snapshot.
    const now = Date.now();
    if (start < 0 || start > now) {
      return invalid(from, "Choose a UTC start between 1 January 1970 and now.");
    }
    if (end <= start) return invalid(to, "Choose a UTC end after the start.");
    if (Math.min(now + 1, end) - start > 366 * 86_400_000) {
      return invalid(to, "Choose a UTC range of at most 366 days.");
    }
    params.set("from", start);
    params.set("to", end);
  }
  return params;
}

export function bindPeriod(refresh) {
  watchFields();
  from.defaultValue = new Date(Date.now() - 86_400_000).toISOString().slice(0, 16);
  to.defaultValue = new Date(Date.now() + 60000).toISOString().slice(0, 16);
  byId("custom").addEventListener("input", clearPeriod);
  form.addEventListener("reset", () => queueMicrotask(refresh));
  form.onchange = refresh;
  form.onsubmit = event => { event.preventDefault(); refresh(); };
  byId("refresh").onclick = refresh;
  refresh();
}
