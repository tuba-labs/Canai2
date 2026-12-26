import { disableFor } from "./button-state.js";
import { setupEngines } from "./engine-choices.js";
import { clearFieldError, showFieldError } from "./field-errors.js";
import { mutate } from "./restart.js";
import { withProgress } from "./request-progress.js";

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

setupEngines();
document.querySelectorAll("[data-parallelism-slider]").forEach(enhanceParallelism);

function enhanceHealthChecks(group) {
  const actions = group.querySelector("[data-check-actions]");
  const error = group.querySelector("#health-checks-error");
  const checks = [...group.querySelectorAll('input[name="checks"]:enabled')];
  if (!checks.length) return;

  function validate() {
    const selected = checks.some(check => check.checked);
    checks[0].setCustomValidity(selected ? "" : error.textContent.trim());
    if (selected) clearFieldError(checks[0]);
    else showFieldError(checks[0], error.textContent.trim(), error);
  }

  for (const button of actions.querySelectorAll("[data-select-checks]")) {
    button.addEventListener("click", () => {
      for (const check of checks) check.checked = button.dataset.selectChecks === "all";
      validate();
    });
  }
  group.addEventListener("change", validate);
  checks[0].form.addEventListener("reset", () => queueMicrotask(validate));
  actions.hidden = false;
  validate();
}

document.querySelectorAll("[data-health-checks]").forEach(enhanceHealthChecks);

function enhanceWorkSettings(form) {
  const toggle = document.getElementById("work-toggle");
  const update = document.getElementById("work-update");
  const { reason, enableOnStart } = form.elements;
  // Enter while changing a pause reason must never resume the queue.
  reason.addEventListener("keydown", event => {
    if (event.key === "Enter" && !event.isComposing && !update.hidden) {
      event.preventDefault();
      form.requestSubmit(update);
    }
  });
  window.addEventListener("canai-status", ({ detail: status }) => {
    if (toggle.value === String(!status.paused)) return;
    toggle.value = String(!status.paused);
    toggle.textContent = status.paused ? "Resume work" : "Do not accept work";
    update.hidden = !status.paused;
    if (status.paused) {
      reason.value = status.reason;
      enableOnStart.checked = status.resumesOnStart;
    }
  });
}

const workForm = document.getElementById("work-settings");
if (workForm) enhanceWorkSettings(workForm);

function enhanceMcp(form) {
  const testing = document.getElementById("testingBranch");
  const install = document.getElementById("mcp-install");
  const check = document.getElementById("mcp-check");
  const state = document.getElementById("mcp-state");
  const commit = document.getElementById("mcp-commit");
  const revision = document.getElementById("mcp-revision");
  const missing = document.getElementById("mcp-missing");
  const message = document.getElementById("mcp-result");
  const unsaved = document.getElementById("mcp-unsaved");
  const labels = {
    MISSING: "Repository MCP configuration is missing",
    CURRENT: "Current",
    ATTENTION: "Requires attention"
  };
  let busy = false;
  let saved;

  function showDetails(result) {
    revision.textContent = result?.revision?.slice(0, 10) ?? "";
    commit.hidden = !result?.revision;
    missing.hidden = result?.state !== "MISSING";
  }

  function update() {
    const edited = saved && (testing.value !== saved.testing);
    unsaved.hidden = !edited;
    const pending = busy && "Wait for the current MCP operation to finish.";
    disableFor(check, pending);
    disableFor(install, pending || (edited && "Save the testing branch change first.")
      || (!saved?.result.revision && "Check status to get the testing branch revision.")
      || (!["MISSING", "CURRENT"].includes(saved.result.state) && "Resolve the MCP status issue first."));
  }

  async function request(publish, cached = false) {
    busy = true;
    update();
    state.textContent = publish
        ? (saved.result.state === "CURRENT" ? "Refreshing…" : "Publishing…") : "Checking…";
    state.dataset.state = "";
    message.hidden = true;
    showDetails();
    try {
      const response = publish
          ? await mutate(form.action, { method: "POST", body: new URLSearchParams(new FormData(form)),
              progress: "Updating repository configuration…", trigger: install })
          : await fetch(form.dataset.inspect + (cached ? "?cached=true" : ""), {cache: "no-store"});
      if (!response.ok) throw new Error();
      saved = await response.json();
      const result = saved.result;
      form.elements.testing.value = saved.testing;
      form.elements.revision.value = result.revision;
      document.getElementById("mcp-branch").textContent = saved.testing || "(unset)";
      state.textContent = labels[result.state];
      state.dataset.state = result.state;
      showDetails(result);
      message.textContent = result.message;
      install.textContent = result.state === "CURRENT"
          ? "Refresh source checkout" : "Install MCP configuration";
    } catch {
      saved = undefined;
      state.textContent = labels.ATTENTION;
      state.dataset.state = "ATTENTION";
      message.textContent = "Reload Board settings and check status before retrying.";
    } finally {
      busy = false;
      message.hidden = !message.textContent;
      update();
    }
  }

  testing.addEventListener("input", update);
  check.addEventListener("click", () => withProgress(request(false)));
  form.addEventListener("submit", event => {
    event.preventDefault();
    update();
    if (!install.disabled) request(true);
  });
  request(false, true);
}

const mcpForm = document.getElementById("mcp-form");
if (mcpForm) enhanceMcp(mcpForm);

for (const button of document.querySelectorAll("[data-empty-cache]")) {
  const message = button.parentElement.querySelector('[role="status"]');
  button.addEventListener("click", async () => {
    const cache = button.dataset.emptyCache;
    const settingsToken = button.form.elements.settingsToken.value;
    message.textContent = "";
    try {
      const response = await mutate(button.form.action + "/empty", {
        method: "POST", body: new URLSearchParams({ cache, settingsToken }),
        progress: "Emptying cache…", trigger: button
      });
      if (response.status !== 204) throw new Error();
      message.classList.remove("field-error");
      message.textContent = cache === "tickets" ? "Reload queued." : "Cache emptied.";
    } catch {
      message.classList.add("field-error");
      message.textContent = "Could not confirm. Reopen the affected view to check for updates.";
    }
  });
}

function enhanceAppearance(form) {
  const {tabImage, removeImage} = form.elements;
  const preview = form.querySelector("#tab-preview");
  const saved = preview.src;
  let upload;
  tabImage.addEventListener("change", () => {
    if (upload) URL.revokeObjectURL(upload);
    const file = tabImage.files[0];
    if (removeImage && file) removeImage.checked = false;
    upload = file && file.size <= 2 * 1024 * 1024 && ["image/png", "image/jpeg"].includes(file.type)
      ? URL.createObjectURL(file) : null;
    preview.src = upload || (removeImage?.checked ? preview.dataset.default : saved);
  });
  removeImage?.addEventListener("change", () => {
    if (removeImage.checked) tabImage.value = "";
    preview.src = removeImage.checked ? preview.dataset.default : saved;
  });
}

const appearance = document.querySelector("#appearance form");
if (appearance) enhanceAppearance(appearance);

function requireGroup(form, name, enabled, message) {
  const choices = [...form.querySelectorAll('input[name="' + name + '"]')];
  const first = choices[0];
  if (!first) return;
  const validate = () => {
    const valid = !enabled() || choices.some(input => input.checked);
    first.setCustomValidity(valid ? "" : message);
    if (valid) clearFieldError(first);
  };
  form.addEventListener("change", validate);
  validate();
}

const run = document.getElementById("dream-run");
if (run) {
  const {range, since, allCategories} = run.elements;
  const categories = [...run.querySelectorAll('[name="categories"]')];
  const update = () => {
    since.disabled = range.value !== "DATE";
    since.required = !since.disabled;
    if (since.disabled) clearFieldError(since);
    document.getElementById("dream-since").hidden = since.disabled;
    if (!categories.length) allCategories.checked = true;
    allCategories.setCustomValidity(allCategories.checked || categories.some(box => box.checked)
      ? "" : "Choose at least one category.");
    if (allCategories.validity.valid) clearFieldError(allCategories);
  };
  run.addEventListener("change", event => {
    if (event.target === allCategories && allCategories.checked) {
      categories.forEach(box => box.checked = false);
    } else if (categories.includes(event.target) && event.target.checked) {
      allCategories.checked = false;
    }
    update();
  });
  update();
  requireGroup(run, "jobs", () => true, "Choose at least one job.");
}
const schedule = document.getElementById("dream-enabled");
if (schedule) requireGroup(schedule.form, "scheduledJobs", () => schedule.checked,
  "Choose at least one scheduled job.");
