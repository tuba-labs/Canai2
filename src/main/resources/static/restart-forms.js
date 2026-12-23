import { beginModal } from "./modal-progress.js";

// Run after validation, attachment handling and editor-specific submit handlers.
export function guardForms(mutate, refresh) {
  let submitting = false;
  window.addEventListener("submit", async event => {
    const form = event.target;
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
    const { finish } = beginModal(submissionMessage(form, button, download), button);
    form.inert = true;
    try {
      const response = await mutate(action, {
        method: "POST", body, headers: { "X-Canai-Form": "1", Accept: "text/html" }
      }, form.id === "category-discovery");
      if (download && response.ok && response.headers.has("Content-Disposition")) {
        await saveAttachment(response);
        form.querySelector("[data-submit-error]")?.remove();
        return;
      }
      const next = response.headers.get("X-Canai-Location");
      if (response.ok && next) {
        if (form.hasAttribute("data-save-in-place")) {
          form.querySelector("[data-submit-error]")?.remove();
          form.dispatchEvent(new CustomEvent("canai-saved", { detail: data }));
          return;
        }
        if (form.hasAttribute("data-refresh-status")) {
          form.querySelector("[data-submit-error]")?.remove();
          await refresh();
          return;
        }
        const url = new URL(next, location.href);
        if (url.origin !== location.origin) throw new Error();
        finish();
        if (url.pathname === location.pathname && url.search === location.search) {
          history.replaceState(null, "", url);
          location.reload();
        } else {
          location.assign(url);
        }
        return;
      }
      showError(form, await failure(response));
    } catch {
      showError(form, "Could not confirm the change. Check the saved result before retrying.");
    } finally {
      form.inert = false;
      submitting = false;
      finish();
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
async function saveAttachment(response) {
  const disposition = response.headers.get("Content-Disposition");
  const match = /^attachment;\s*filename="([^"]+)"$/i.exec(disposition);
  if (!match) throw new Error("Expected a report attachment");
  const link = document.createElement("a");
  link.download = match[1];
  link.href = URL.createObjectURL(await response.blob());
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
}

async function failure(response) {
  if (response.headers.has("X-Canai-Restart")) return response.text();
  if (response.status === 403) return response.headers.get("X-Canai-Forbidden")
    || "Session changed. Check your entries and submit again.";
  const page = new DOMParser().parseFromString(await response.text(), "text/html");
  const messages = Array.from(page.querySelectorAll(".field-error, .board-form-error, [role=alert]"))
    .filter(item => !item.hidden && !item.hasAttribute("data-yolo-only"))
    .map(item => item.textContent.trim()).filter(Boolean);
  const detail = [...new Set(messages)].join(" ");
  if (response.ok || (response.status >= 500 && !detail)) {
    return "Could not confirm the change. Check the saved result before retrying.";
  }
  return detail || "Check your entries and try again.";
}

function showError(form, message) {
  let error = form.querySelector("[data-submit-error]");
  if (!error) {
    error = document.createElement("p");
    error.className = "board-form-error";
    error.dataset.submitError = "";
    error.setAttribute("role", "alert");
    form.prepend(error);
  }
  error.hidden = false;
  error.textContent = message;
  error.scrollIntoView({ block: "nearest" });
}
