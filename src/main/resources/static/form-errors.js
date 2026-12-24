import { clearFieldError, revealError, showFieldError } from "./field-errors.js";

const uncertain = "Could not confirm the change. Check the saved result before retrying.";
const fields = "input:not([type=hidden]), textarea, select";
const formError = ".board-form-error, [data-submit-error]:not(.field-error)";

function matchingForm(page, form) {
  const forms = [...page.forms];
  const id = form.getAttribute("id");
  if (id) return forms.find(item => item.getAttribute("id") === id);
  const matches = forms.filter(item => item.getAttribute("action") === form.getAttribute("action")
    && item.method === form.method);
  return matches.length === 1 ? matches[0] : null;
}

function fieldFor(error, source) {
  const candidates = [...source.elements].filter(item => item.matches(fields));
  const key = error.dataset.errorFor;
  if (key) return candidates.find(item => item.id === key || item.name === key);
  if (error.id) {
    const described = candidates.find(item =>
      item.getAttribute("aria-describedby")?.split(/\s+/).includes(error.id));
    if (described) return described;
  }
  const row = error.parentElement;
  if (!row.matches(".settings-control")) return;
  const local = candidates.filter(item => row.contains(item));
  if (local.length === 1) return local[0];
  if (local.length && local.every(item => item.type === "radio" && item.name === local[0].name)) {
    return local[0];
  }
}

// IDs disambiguate repeated names. Never guess between two rows of the same editor.
function liveControl(field, form) {
  if (!field) return;
  const controls = [...form.elements].filter(item =>
    item.matches(fields) && !item.matches(":disabled"));
  const byId = field.id && controls.find(item => item.id === field.id);
  if (byId && byId.matches("#subtasks[hidden]")) {
    return byId.closest("[data-sequential]")?.querySelector("[data-add-subtask]");
  }
  if (byId && byId.matches('input[type="file"][hidden]')) {
    return byId.closest("[data-attachment-drop]")?.querySelector("[data-attachment-browse]") ?? byId;
  }
  if (byId) return byId;
  if (!field.name) return;
  const named = controls.filter(item => item.name === field.name);
  if (named[0]?.type === "radio") return named.find(item => item.checked) ?? named[0];
  if (named.length === 1 || named[0]?.closest("[data-checkbox-group]")) return named[0];
}

function collect(source, form) {
  const issues = new Map();
  const messages = new Set(source.querySelectorAll(
    ".field-error:not([role=status]), [data-error-for]"));
  if (source.id) {
    for (const error of source.ownerDocument.querySelectorAll("[data-form-error-for][data-error-for]")) {
      if (error.dataset.formErrorFor === source.id) messages.add(error);
    }
  }
  for (const field of source.querySelectorAll('[aria-invalid="true"][aria-describedby]')) {
    for (const id of field.getAttribute("aria-describedby").split(/\s+/)) {
      const error = field.ownerDocument.getElementById(id);
      if (error?.matches(".board-form-error")) messages.add(error);
    }
  }
  for (const error of messages) {
    const text = error.textContent.trim();
    if (error.hidden || !text) continue;
    const field = liveControl(fieldFor(error, source), form);
    if (!field) continue;
    const prior = issues.get(field);
    if (prior) prior.text += " " + text;
    else issues.set(field, { text, error });
  }
  return issues;
}

function display(form, issues) {
  let first;
  for (const field of form.elements) {
    const issue = issues.get(field);
    if (!issue) continue;
    const existing = issue.error.ownerDocument === document;
    if (existing && (issue.error.parentElement === form || !form.contains(issue.error))
        && issue.error.hasAttribute("data-error-for")) {
      issue.error.remove();
      showFieldError(field, issue.text);
      first ??= field;
      continue;
    }
    if (existing && !form.contains(issue.error)) field.after(issue.error);
    showFieldError(field, issue.text, existing ? issue.error : null);
    first ??= field;
  }
  if (first) revealError(first);
}

export function initialErrors() {
  for (const form of document.forms) {
    const issues = collect(form, form);
    if (issues.size) {
      display(form, issues);
      break;
    }
  }
}

export function clearSubmission(form) {
  form.querySelector("[data-submit-error]:not(.field-error)")?.remove();
  for (const control of form.elements) clearFieldError(control);
}

// Read only error text. Keep the live editor, its safe drafts and its own controls.
export async function submissionFailure(response, form) {
  const body = await response.text();
  if (response.headers.has("X-Canai-Restart")) return { message: body || uncertain };
  if (response.status === 403) {
    return { message: response.headers.get("X-Canai-Forbidden")
      || "Session changed. Check your entries and submit again." };
  }
  if (response.ok) return { message: uncertain };
  const page = new DOMParser().parseFromString(body, "text/html");
  const source = matchingForm(page, form);
  const issues = source ? collect(source, form) : new Map();
  // Some endpoints return just the error fragment, without an editor.
  const messages = source ? [...source.querySelectorAll(formError)] : [];
  const fragment = page.body.firstElementChild;
  if (page.body.childElementCount === 1 && fragment.matches('.board-form-error, [role="alert"]')) {
    if (fragment.dataset.errorFor && !fragment.hidden && fragment.textContent.trim()) {
      const field = liveControl(fieldFor(fragment, form), form);
      if (field) issues.set(field, { text: fragment.textContent.trim(), error: fragment });
    }
    messages.push(fragment);
  }
  for (const error of page.querySelectorAll("[data-form-error-for]")) {
    if (error.dataset.formErrorFor === form.getAttribute("id")) messages.push(error);
  }
  const linked = new Set([...issues.values()].map(issue => issue.error));
  const detail = messages.filter(item => !item.hidden && !linked.has(item))
    .map(item => item.textContent.trim()).filter(Boolean);
  if (issues.size || detail.length) return { issues, message: [...new Set(detail)].join(" ") };
  return { message: response.status >= 500 ? uncertain : "Check your entries and try again." };
}

export function showFailure(form, { issues, message = uncertain }) {
  clearSubmission(form);
  if (message) {
    const error = document.createElement("p");
    error.className = "board-form-error";
    error.dataset.submitError = "";
    error.setAttribute("role", "alert");
    error.textContent = message;
    form.prepend(error);
    if (!issues?.size) error.scrollIntoView({ block: "nearest" });
  }
  if (issues?.size) display(form, issues);
}
