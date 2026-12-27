import { watchFields } from "./field-errors.js";
import { clearSubmission, initialErrors, showFailure, submissionFailure } from "./form-errors.js";
import { beginModal } from "./modal-progress.js";
import { trackNavigation } from "./request-progress.js";

// Run after validation, attachment handling and editor-specific submit handlers.
export function guardForms(mutate, refresh) {
  watchFields();
  // Radios and checkboxes can submit a decision even with a disabled default button.
  // Leave Enter on the decision buttons and newlines in textareas untouched.
  document.addEventListener("keydown", event => {
    if (event.key !== "Enter"
        || !event.target.matches('input[type="radio"], input[type="checkbox"]')) return;
    const first = event.target.form?.querySelector('button[type="submit"]');
    if (first?.hidden && first.disabled) event.preventDefault();
  });
  if (document.readyState === "complete") initialErrors();
  else document.addEventListener("DOMContentLoaded", initialErrors);
  let submitting = false;
  window.addEventListener("click", event => {
    if (!event.defaultPrevented && !event.button && !event.metaKey && !event.ctrlKey
        && !event.shiftKey && !event.altKey && event.target.closest("a[data-refresh]")) {
      trackNavigation();
    }
  });
  window.addEventListener("submit", async event => {
    const form = event.target;
    if (!event.defaultPrevented && form.method === "get") return trackNavigation();
    if (event.defaultPrevented || form.method !== "post") return;
    const download = form.hasAttribute("data-download");
    // Preserve native submissions targeting another browsing context.
    if (download && (event.submitter?.formTarget || form.target)) return;
    event.preventDefault();
    if (submitting) return;
    submitting = true;
    const button = event.submitter;
    // Controls named "action" shadow the form's action property.
    const action = button?.hasAttribute("formaction")
      ? button.formAction : form.getAttribute("action") || location.href;
    const data = new FormData(form, button);
    const body = form.enctype === "multipart/form-data" ? data : new URLSearchParams(data);
    const trigger = button ?? document.activeElement;
    const { finish } = beginModal(submissionMessage(form, button, download), trigger);
    form.inert = true;
    let failure;
    try {
      const response = await mutate(action, {
        method: "POST", body, headers: { "X-Canai-Form": "1", Accept: "text/html" }
      }, form.id === "category-discovery");
      if (download && response.ok && response.headers.has("Content-Disposition")) {
        await saveAttachment(response);
        clearSubmission(form);
        return;
      }
      const next = response.headers.get("X-Canai-Location");
      if (response.ok && next) {
        await response.text();
        if (form.hasAttribute("data-save-in-place")) {
          clearSubmission(form);
          form.dispatchEvent(new CustomEvent("canai-saved", { detail: data }));
          return;
        }
        if (form.hasAttribute("data-refresh-status")) {
          clearSubmission(form);
          await refresh();
          return;
        }
        const url = new URL(next, location.href);
        if (url.origin !== location.origin) throw new Error();
        form.dispatchEvent(new CustomEvent("canai-saved", { detail: data }));
        finish();
        if (url.pathname === location.pathname && url.search === location.search) {
          history.replaceState(null, "", url);
          location.reload();
        } else {
          location.assign(url);
        }
        return;
      }
      failure = await submissionFailure(response, form);
    } catch {
      failure = {};
    } finally {
      form.inert = false;
      submitting = false;
      finish();
      if (failure) showFailure(form, failure);
    }
  });
}

function submissionMessage(form, button, download) {
  if (download) return "Preparing report…";
  if (form.dataset.submitProgress) return form.dataset.submitProgress;
  const label = button?.ariaLabel || button?.textContent.trim().replace(/\s+/g, " ");
  return label ? "Submitting · " + label : "Submitting changes…";
}

// Native attachment submissions have no completion event. Track preparation until the
// report arrives, then hand the original bytes and server filename to the browser.
export async function saveAttachment(response) {
  const disposition = response.headers.get("Content-Disposition");
  const match = /^attachment;\s*filename=(?:"([^"]+)"|([\w.-]+))$/i.exec(disposition);
  const blob = await response.blob();
  if (!response.ok || !match) throw new Error("Expected a report attachment");
  const link = document.createElement("a");
  link.download = match[1] ?? match[2];
  link.href = URL.createObjectURL(blob);
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
}
