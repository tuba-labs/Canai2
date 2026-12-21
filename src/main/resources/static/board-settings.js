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
  const deployment = document.getElementById("deploymentBranch");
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
    const edited = saved && (testing.value !== saved.testing || deployment.value !== saved.deployment);
    unsaved.hidden = !edited;
    check.disabled = busy;
    install.disabled = busy || edited || !saved?.result.revision
        || !["MISSING", "CURRENT"].includes(saved.result.state);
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
          ? await fetch(form.action, {method: "POST", body: new URLSearchParams(new FormData(form))})
          : await fetch(form.dataset.inspect + (cached ? "?cached=true" : ""), {cache: "no-store"});
      if (!response.ok) throw new Error();
      saved = await response.json();
      const result = saved.result;
      form.elements.testing.value = saved.testing;
      form.elements.deployment.value = saved.deployment;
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
  deployment.addEventListener("input", update);
  check.addEventListener("click", () => request(false));
  form.addEventListener("submit", event => {
    event.preventDefault();
    update();
    if (!install.disabled) request(true);
  });
  request(false, true);
}

const mcpForm = document.getElementById("mcp-form");
if (mcpForm) enhanceMcp(mcpForm);

function enhanceAppearance(form) {
  const {background, themeBackground, tabImage, removeImage} = form.elements;
  const preview = form.querySelector("#tab-preview");
  const saved = preview.src;
  let upload;
  background.addEventListener("input", () => { themeBackground.checked = false; });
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

const yoloEnabled = document.getElementById("yolo-enabled");
if (yoloEnabled) {
  const planning = document.getElementById("yolo-planning");
  const changed = () => {
    planning.disabled = !yoloEnabled.checked;
    document.getElementById("yolo-change").disabled = false;
  };
  yoloEnabled.addEventListener("change", changed);
  planning.addEventListener("change", changed);
}
