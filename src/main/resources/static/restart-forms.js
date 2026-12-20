// Run after validation, attachment handling and editor-specific submit handlers.
export function guardForms(mutate, refresh) {
  let submitting = false;
  window.addEventListener("submit", async event => {
    const form = event.target;
    if (event.defaultPrevented || form.method !== "post") return;
    event.preventDefault();
    if (submitting) return;
    submitting = true;
    const button = event.submitter;
    const action = button?.hasAttribute("formaction") ? button.formAction : form.action;
    const data = new FormData(form, button);
    const body = form.enctype === "multipart/form-data" ? data : new URLSearchParams(data);
    form.inert = true;
    try {
      const response = await mutate(action, {
        method: "POST", body, headers: { "X-Canai-Form": "1", Accept: "text/html" }
      });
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
        if (url.pathname === location.pathname && url.search === location.search) {
          history.replaceState(null, "", url);
          location.reload();
        } else {
          location.assign(url);
        }
        return;
      }
      const code = response.headers.get("X-Canai-Error");
      const message = await failure(response);
      if (code && !form.dispatchEvent(new CustomEvent("canai-submit-error", {
        cancelable: true, detail: { code, message }
      }))) return;
      showError(form, message);
    } catch {
      showError(form, "Could not confirm the change. Check the saved result before retrying.");
    } finally {
      submitting = false;
      form.inert = false;
    }
  });
}

async function failure(response) {
  if (response.headers.has("X-Canai-Restart")) return response.text();
  if (response.status === 403) return "Session changed. Check your entries and submit again.";
  const page = new DOMParser().parseFromString(await response.text(), "text/html");
  const messages = Array.from(page.querySelectorAll(".field-error, .board-form-error, [role=alert]"))
    .filter(item => !item.hidden).map(item => item.textContent.trim()).filter(Boolean);
  return [...new Set(messages)].join(" ") || "Check your entries and try again.";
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
  error.textContent = message;
  error.scrollIntoView({ block: "nearest" });
}
