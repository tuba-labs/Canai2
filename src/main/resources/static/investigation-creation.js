import { element, button } from "./investigation-review.js";

export function setupOrder(dialog, suggest) {
  const { automatic, maximum, ready, interview } = dialog.querySelector("form").elements;
  const engines = dialog.querySelector("details");
  if (engines.querySelector("select:invalid")) engines.open = true;
  engines.addEventListener("invalid", () => { engines.open = true; }, true);
  function update() {
    const auto = automatic.checked;
    const single = interview.value === "SINGLE";
    maximum.disabled = !auto || single;
    document.getElementById("ticket-maximum").hidden = maximum.disabled;
    document.getElementById("registration-hint").textContent = auto
      ? "Approve one plan, then create tickets in the background. You can pause or stop between batches."
      : "Review and edit suggestions before registration.";
    dialog.querySelector("[value=suggest]").textContent =
      auto ? "Prepare plan" : single ? "Prepare draft" : "Prepare drafts";
  }
  const form = dialog.querySelector("form");
  const selector = form.elements.template;
  const selectedTemplate = () => selector?.selectedOptions[0]?.dataset || {};
  const warning = dialog.querySelector("#order-yolo-warning");
  function updateWarning() {
    if (!warning || !selector) return;
    warning.hidden = selectedTemplate().type !== "YOLO";
    if (warning.hidden) selector.removeAttribute("aria-describedby");
    else selector.setAttribute("aria-describedby", warning.id);
  }
  suggest.onclick = () => {
    updateWarning();
    dialog.showModal();
  };
  const previous = new Map();
  function applyTemplate() {
    updateWarning();
    const preset = selectedTemplate();
    const note = document.getElementById("order-template-note");
    note.hidden = !selector?.value;
    note.textContent = (preset.type?.replaceAll("_", " ") || "Type suggested per ticket")
      + " · Template fields apply to every draft. Expertise stays unchanged.";
    function set(input, value) {
      if (value != null) {
        if (!previous.has(input)) previous.set(input, input.type === "checkbox" ? input.checked : input.value);
      } else {
        if (!previous.has(input)) return;
        value = previous.get(input);
        previous.delete(input);
      }
      if (input.type === "checkbox") input.checked = String(value) === "true";
      else {
        if (value && !Array.from(input.options).some(o => o.value === value)) {
          input.add(new Option(value, value));
        }
        input.value = value;
        input.dispatchEvent(new Event("change"));
      }
      input.disabled = previous.has(input);
    }
    for (const key of ["ready", "skipDesign", "aiTests"]) {
      set(form.elements[key], key === "ready" && preset.type === "YOLO" ? "false" : preset[key]);
    }
    for (const key of ["design", "implementation"]) {
      const engine = part => form.elements[key + "Engine." + part];
      const harness = engine("harness");
      const model = engine("model");
      if (preset[key] && !previous.has(model)) previous.set(model, model.value);
      set(harness, preset[key]);
      set(model, preset[key] ? preset[key + "Model"] || "" : null);
      set(engine("effort"), preset[key] ? preset[key + "Effort"] || "" : null);
    }
  }
  if (selector) selector.onchange = applyTemplate;
  automatic.onchange = () => {
    if (previous.has(ready)) previous.set(ready, !automatic.checked && ready.defaultChecked);
    else ready.checked = !automatic.checked && ready.defaultChecked;
    update();
  };
  for (const radio of interview) radio.onchange = update;
  update();
}

const labels = {
  PLAN: "Review plan", RUNNING: "Creating tickets", PAUSED: "Paused",
  STOPPED: "Stopped", COMPLETE: "Complete", LIMIT: "Maximum reached"
};

export function creationProgress(panel, page, turn, archived, submit, signal) {
  const path = "creation/" + turn.id;
  const order = turn.order;
  const title = element("strong", "Checking ticket creation…");
  title.setAttribute("role", "status");
  const bar = element("progress");
  bar.setAttribute("aria-label", "Tickets registered");
  bar.hidden = true;
  const settings = [
    "Maximum " + order.maximum, order.ready ? "Mark ready" : "Leave unready",
    order.skipDesign ? "Skip design" : "Design stage", order.aiTests ? "AI tests" : "No AI tests"
  ];
  if (turn.preset) settings.unshift(turn.preset.name);
  if (page.dataset.enabled === "true") settings.push("YOLO always stays unready");
  const detail = element("div", settings.join(" · "), "settings-note");
  const assignments = turn.assignments || [];
  const heading = element("div");
  heading.append(element("strong", "Existing prerequisites" + (assignments.length ? "" : " · None")));
  detail.append(heading);
  for (const assignment of assignments) {
    const row = element("div", assignment.number + ". " + assignment.title + " waits for ");
    for (const id of assignment.dependsOnTicketIds) {
      const link = element("a", id);
      link.href = "/r/" + page.dataset.board + "/tickets/" + id;
      link.target = "_blank";
      link.rel = "noopener";
      row.append(" ", link);
    }
    detail.append(row);
  }
  const engines = [order.design, order.implementation].filter(Boolean).map(engine =>
    [engine.harness, engine.mode?.modelName, engine.effort].filter(Boolean).join(" / "));
  if (engines.length) detail.append(element("div", "Design · " + engines[0]
    + "   ·   Implementation · " + engines[1]));
  const remaining = element("div");
  const problem = element("div", "", "board-form-error");
  const controls = element("div", "", "chat-actions");
  const view = element("a", "View generated tickets");
  view.href = "/r/" + page.dataset.board + "/?creation=" + turn.id;
  const error = element("div", "", "board-form-error");
  error.setAttribute("role", "alert");
  panel.append(title, detail, bar, remaining, problem, controls, error);
  let timer;
  let sequence = 0;
  let version;
  let sending = false;

  function action(name, command, primary = false) {
    const control = button(name, async () => {
      if (sending) return;
      sequence++;
      clearTimeout(timer);
      sending = controls.inert = true;
      try {
        const accepted = await submit(path, { command, version }, text => error.textContent = text);
        if (accepted) {
          version = null;
          bar.hidden = command === "STOP" || command === "PAUSE";
          title.textContent = command === "PAUSE" || command === "STOP"
            ? "Finishing the current batch…" : "Starting ticket creation…";
        }
      } finally {
        sending = false;
        controls.inert = !version;
        refresh();
      }
    });
    control.className = primary ? "primary-action" : "secondary-action";
    controls.append(control);
  }

  function render(state) {
    if (version === state.revision) return;
    version = state.revision;
    const total = state.estimate ? " of about " + state.estimate : "";
    title.textContent = labels[state.status] + " · " + state.registered + total + " registered";
    bar.hidden = state.status !== "RUNNING" && state.status !== "PAUSED";
    if (state.estimate) {
      bar.max = Math.max(state.registered, state.estimate);
      bar.value = state.registered;
    } else {
      bar.removeAttribute("value");
    }
    remaining.textContent = state.remaining ? "Remaining work · " + state.remaining : "";
    remaining.hidden = !state.remaining;
    problem.textContent = state.error;
    problem.hidden = !state.error;
    controls.replaceChildren();
    if (!archived) {
      if (state.status === "PLAN") action("Approve plan and create", "APPROVE", true);
      if (state.status === "RUNNING") action("Pause", "PAUSE");
      if (state.status === "PAUSED") action("Resume", "RESUME", true);
      if (["PLAN", "RUNNING", "PAUSED"].includes(state.status)) action("Stop", "STOP");
    }
    if (state.registered) controls.append(view);
  }

  async function refresh() {
    if (signal.aborted || sending) return;
    const current = ++sequence;
    let delay = 3000;
    try {
      const response = await fetch(location.pathname + "/" + path, {
        signal: AbortSignal.any([signal, AbortSignal.timeout(10000)]),
        cache: "no-store", redirect: "error"
      });
      if (!response.ok) throw new Error();
      const state = await response.json();
      if (signal.aborted || current !== sequence) return;
      controls.inert = false;
      render(state);
      if (["COMPLETE", "STOPPED", "LIMIT"].includes(state.status)) return;
      if (state.status === "RUNNING") delay = 1500;
    } catch {
      if (signal.aborted || current !== sequence) return;
      controls.inert = true;
      version = null;
      title.textContent = "Could not refresh ticket creation. Retrying…";
    }
    timer = setTimeout(refresh, delay);
  }
  signal.addEventListener("abort", () => clearTimeout(timer), { once: true });
  refresh();
}
